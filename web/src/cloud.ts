import { initializeApp } from "firebase/app";
import {
  getAuth, getRedirectResult, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signInWithRedirect, signOut as leave,
  type User as FirebaseUser,
} from "firebase/auth";
import {
  collection, deleteDoc, doc, type DocumentSnapshot, FirestoreError, getDocsFromServer, initializeFirestore, memoryLocalCache,
  onSnapshot, orderBy, type Query, query, runTransaction, serverTimestamp, setDoc, Timestamp, where,
} from "firebase/firestore";
import { account, type Account, type Batch, type Cloud, connect, firebase, welcomeBack } from "./sync.ts";
import type { SharedRecord } from "./types.ts";

/**
 * Google sign-in, and each record at `groups/{code}/records/{id}` in Cloud Firestore: the same place the
 * Android app uses. Who may do what is decided by `firestore.rules`.
 */

const authDomain = `${firebase!.projectId}.firebaseapp.com`;
const app = initializeApp({ ...firebase!, authDomain });
const auth = getAuth(app);
// The engine already keeps everything, so Firestore's own disk cache is off.
const db = initializeFirestore(app, { localCache: memoryLocalCache() });

const PARALLEL_WRITES = 10;
const OVERLAP_MS = 60_000;
const TIMEOUT_MS = 30_000;
const RECONNECT_TRIES = 12;
const RECONNECT_MS = 1_000;
const NO_CONNECTION = "No connection. Check your internet and try again.";

const toAccount = (user: FirebaseUser): Account => ({ id: user.uid, name: user.displayName, email: user.email });

/** Resumes an earlier sign-in. Returns how many groups came back if the page was just sent back by Google. */
export async function resume(): Promise<number | null> {
  // Waits for the redirect too, so that the account is known before anything asks for it.
  const returned = await getRedirectResult(auth);
  onAuthStateChanged(auth, (user) => {
    if (user?.uid === account.peek()?.id) return;
    account.value = user && toAccount(user);
    connect(user && cloudOf(user.uid));
  });
  return returned ? begin(returned.user) : null;
}

/** Returns how many groups came back, or null when the user changed their mind. */
export async function signIn(): Promise<number | null> {
  const google = new GoogleAuthProvider();
  google.setCustomParameters({ prompt: "select_account" });
  // On its own address the page can go to Google and come back, which also works from an iPhone's Home
  // Screen. Anywhere else, browsers only allow a separate window.
  if (location.hostname === authDomain) {
    await signInWithRedirect(auth, google);
    return null;
  }
  try {
    return await begin((await signInWithPopup(auth, google)).user);
  } catch (error) {
    if (["auth/popup-closed-by-user", "auth/cancelled-popup-request"].includes((error as { code?: string }).code ?? "")) return null;
    throw error;
  }
}

async function begin(user: FirebaseUser): Promise<number> {
  account.value = toAccount(user);
  connect(cloudOf(user.uid));
  return welcomeBack(account.value);
}

export const signOut = () => leave(auth);

const cloudOf = (uid: string): Cloud => {
  const records = (code: string) => collection(db, "groups", code, "records");
  const mine = collection(db, "users", uid, "groups");
  return {
    push: async (code, changes) => {
      const stored: SharedRecord[] = [];
      for (let at = 0; at < changes.length; at += PARALLEL_WRITES) {
        const some = changes.slice(at, at + PARALLEL_WRITES);
        const kept = await online(Promise.all(some.map((record) => put(code, record))));
        stored.push(...some.filter((_, index) => kept[index]));
      }
      return stored;
    },
    fetch: async (code) => toBatch(await online(fromServer(records(code))), 0),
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
    remember: (code, member) => online(setDoc(doc(mine, code), { member })),
    forget: (code) => online(deleteDoc(doc(mine, code))),
    remembered: async () =>
      (await online(fromServer(mine))).map((entry) => ({ code: entry.id, member: String(entry.get("member")) })),
  };
};

/**
 * Phones cut the connection of a page in the background. Until Firestore has reconnected it turns every
 * request down at once, so keep asking for a moment.
 */
async function fromServer(source: Query): Promise<DocumentSnapshot[]> {
  for (let tries = 1; ; tries++) {
    try {
      return (await getDocsFromServer(source)).docs;
    } catch (error) {
      if (codeOf(error) !== "unavailable" || tries === RECONNECT_TRIES) throw error;
    }
    await new Promise((resolve) => setTimeout(resolve, RECONNECT_MS));
  }
}

const codeOf = (error: unknown) => (error as { code?: string }).code;

function put(code: string, record: SharedRecord): Promise<boolean> {
  return runTransaction(db, async (transaction) => {
    const target = doc(db, "groups", code, "records", record.id);
    const current = (await transaction.get(target)).get("version");
    if (typeof current === "number" && record.version <= current) return false;
    const { kind, version, by, body } = record;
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

async function online<T>(work: Promise<T>): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const late = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(NO_CONNECTION)), TIMEOUT_MS);
  });
  try {
    return await Promise.race([work, late]);
  } catch (error) {
    if (codeOf(error) === "unavailable") throw new Error(NO_CONNECTION);
    // Its own messages are written for programmers.
    if (error instanceof FirestoreError) throw new Error("That did not work. Try again in a moment.");
    throw error;
  } finally {
    clearTimeout(timer);
  }
}
