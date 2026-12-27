import {
  collection, type CollectionReference, deleteDoc, doc, type DocumentReference, type DocumentSnapshot, type Firestore, FirestoreError, getDocFromServer,
  getDocsFromServer, onSnapshot, orderBy, type Query, query, runTransaction, serverTimestamp, setDoc, Timestamp, where, writeBatch,
} from "firebase/firestore";
import { type Batch, type Cloud, NotAllowed, PERSONAL } from "./sync.ts";
import type { SharedRecord } from "./types.ts";

const PARALLEL_WRITES = 10;
const OVERLAP_MS = 60_000;
const TIMEOUT_MS = 30_000;
const RECONNECT_TRIES = 12;
const RECONNECT_MS = 1_000;
const NO_CONNECTION = "No connection. Check your internet and try again.";

/**
 * One account's view of Cloud Firestore, the same place the Android app uses. Who may do what is decided
 * by `firestore.rules`.
 */
export function storeOf(db: Firestore, uid: string): Cloud {
  const records = (code: string) =>
    code === PERSONAL ? collection(db, "users", uid, "records") : collection(db, "groups", code, "records");
  const groupAt = (code: string) => doc(db, "groups", code);
  const people = (code: string) => collection(db, "groups", code, "people");
  const me = (code: string) => doc(people(code), uid);
  const inviteAt = (invite: string) => doc(db, "invites", invite);
  const mine = collection(db, "users", uid, "groups");

  const setInvite = async (code: string, invite: string | null) => {
    const old = (await read(groupAt(code))).get("invite");
    const batch = writeBatch(db);
    batch.update(groupAt(code), { invite });
    if (old) batch.delete(inviteAt(old));
    if (invite) batch.set(inviteAt(invite), { group: code });
    // Opening a link already lets someone look. Whoever left it at that goes with the link.
    for (const entry of await readAll(people(code))) if (entry.get("member") == null && entry.id !== uid) batch.delete(entry.ref);
    await batch.commit();
  };

  /** Deletes everything in a collection that is ours to delete, a few at a time. */
  const wipe = async (target: CollectionReference) => {
    const all = await online(() => readAll(target));
    for (let at = 0; at < all.length; at += PARALLEL_WRITES) {
      await Promise.all(all.slice(at, at + PARALLEL_WRITES).map((entry) => online(() => deleteDoc(entry.ref)).catch(unlessNotAllowed)));
    }
  };

  const isAlone = async (code: string) =>
    (await online(() => readAll(people(code)))).every((entry) => entry.id === uid || entry.get("member") == null);

  const leave = async (code: string) => {
    try {
      if (await isAlone(code)) {
        // Without a link nobody else can come in while the group is being deleted.
        if ((await online(() => read(groupAt(code)))).exists()) await online(() => setInvite(code, null));
        if (await isAlone(code)) {
          await wipe(collection(db, "groups", code, "records"));
          await wipe(collection(db, "groups", code, "members"));
          await online(() => deleteDoc(groupAt(code)));
        }
      }
      await online(() => deleteDoc(me(code)));
    } catch (problem) {
      // Taken out already.
      unlessNotAllowed(problem);
    }
    await online(() => deleteDoc(doc(mine, code)));
  };

  return {
    push: async (code, changes) => {
      const stored: SharedRecord[] = [];
      for (let at = 0; at < changes.length; at += PARALLEL_WRITES) {
        const some = changes.slice(at, at + PARALLEL_WRITES);
        const kept = await online(() => Promise.all(some.map((record) => put(db, doc(records(code), record.id), record))));
        stored.push(...some.filter((_, index) => kept[index]));
      }
      return stored;
    },
    fetch: async (code) => toBatch((await online(() => reconnecting(() => getDocsFromServer(records(code))))).docs, 0),
    listen: (code, cursor, onBatch, onLost) => {
      // Two phones can write in the same instant and be seen in either order, so look back a little.
      // Seeing a record twice does no harm.
      const since = Timestamp.fromMillis(Math.max(0, cursor - OVERLAP_MS));
      return onSnapshot(
        query(records(code), where("at", ">", since), orderBy("at")),
        (snapshot) => onBatch(toBatch(snapshot.docChanges().map((change) => change.doc), cursor)),
        onLost,
      );
    },
    watchGroups: (onGroups, onLost) =>
      onSnapshot(mine, { includeMetadataChanges: true }, (snapshot) => {
        // Without a connection the list looks empty, which must not be taken for having no groups.
        if (snapshot.metadata.fromCache || snapshot.metadata.hasPendingWrites) return;
        onGroups(new Map(snapshot.docs.map((entry) => [entry.id, String(entry.get("member"))])));
      }, onLost),
    open: (code, member, old) =>
      online(async () => {
        const batch = writeBatch(db);
        batch.set(doc(mine, code), { member });
        if ((await read(me(code))).exists()) {
          batch.update(me(code), { member });
        } else if (old && (await read(inviteAt(code))).exists()) {
          batch.set(me(code), { member, invite: code });
        } else {
          // Links made before groups had people contain the code itself, so it becomes the first invite.
          batch.set(groupAt(code), { owner: uid, invite: old ? code : null });
          batch.set(me(code), { member });
          if (old) batch.set(inviteAt(code), { group: code });
        }
        await batch.commit();
      }),
    claim: async (code, member) => {
      const entry = doc(db, "groups", code, "members", member);
      await online(async () => {
        if ((await read(entry)).get("uid") !== uid) await setDoc(entry, { uid });
      }).catch(unlessNotAllowed);
    },
    isIn: async (code) => (await online(() => read(me(code)))).exists(),
    leave,
    erase: async () => {
      for (const group of await online(() => readAll(mine))) await leave(group.id);
      await wipe(records(PERSONAL));
    },
    shutOut: (code, member) =>
      online(async () => {
        const others = (await readAll(query(people(code), where("member", "==", member)))).filter((entry) => entry.id !== uid);
        await Promise.all(others.map((entry) => deleteDoc(entry.ref)));
        if (others.length > 0) await setInvite(code, null);
      }),
    invite: async (code) => (await online(() => read(groupAt(code)))).get("invite") ?? null,
    setInvite: (code, invite) => online(() => setInvite(code, invite)),
    enter: async (invite) => {
      const code = (await online(() => read(inviteAt(invite)))).get("group") as string | undefined;
      if (!code) return null;
      if (!(await online(() => read(me(code)))).exists()) await online(() => setDoc(me(code), { invite }));
      return code;
    },
  };
}

const unlessNotAllowed = (problem: unknown) => {
  if (!(problem instanceof NotAllowed)) throw problem;
};

const codeOf = (error: unknown) => (error as { code?: string }).code;

const read = (target: DocumentReference) => reconnecting(() => getDocFromServer(target));
const readAll = async (target: Query) => (await reconnecting(() => getDocsFromServer(target))).docs;

/**
 * Phones cut the connection of a page in the background. Until Firestore has reconnected it turns every
 * request down at once, so keep asking for a moment.
 */
async function reconnecting<T>(ask: () => Promise<T>): Promise<T> {
  for (let tries = 1; ; tries++) {
    try {
      return await ask();
    } catch (error) {
      if (codeOf(error) !== "unavailable" || tries === RECONNECT_TRIES) throw error;
    }
    await new Promise((resolve) => setTimeout(resolve, RECONNECT_MS));
  }
}

function put(db: Firestore, target: DocumentReference, { kind, version, by, body }: SharedRecord): Promise<boolean> {
  return runTransaction(db, async (transaction) => {
    const current = (await transaction.get(target)).get("version");
    if (typeof current === "number" && version <= current) return false;
    transaction.set(target, { kind, version, by, body, at: serverTimestamp() });
    return true;
  });
}

const toBatch = (documents: DocumentSnapshot[], cursor: number): Batch => ({
  records: documents.map((entry) => ({ id: entry.id, ...entry.data() }) as SharedRecord & { at?: unknown })
    .map(({ id, kind, version, by, body }) => ({ id, kind, version, by, body })),
  // Not known yet for something this browser has only just written.
  cursor: Math.max(cursor, ...documents.map((entry) => (entry.get("at") as Timestamp | null)?.toMillis() ?? 0)),
});

async function online<T>(work: () => Promise<T>): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const late = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(NO_CONNECTION)), TIMEOUT_MS);
  });
  try {
    return await Promise.race([work(), late]);
  } catch (error) {
    if (codeOf(error) === "permission-denied") throw new NotAllowed();
    if (codeOf(error) === "unavailable") throw new Error(NO_CONNECTION);
    // Its own messages are written for programmers.
    if (error instanceof FirestoreError) throw new Error("That did not work. Try again in a moment.");
    throw error;
  } finally {
    clearTimeout(timer);
  }
}
