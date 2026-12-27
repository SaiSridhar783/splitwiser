import { computed, signal } from "@preact/signals";
import { EngineError, run, version } from "./engine.ts";
import type { Group, GroupSummary, SharedGroupInfo, SharedGroupPreview, SharedRecord, User } from "./types.ts";

/** Records that arrived from the server, and the server time of the newest one. */
export interface Batch { records: SharedRecord[]; cursor: number }
export interface Account { id: string; name: string | null; email: string | null }

/** The code under which an account keeps what is in no group. */
export const PERSONAL = "personal";

/** The server refused: you are not in this group, or not any more. */
export class NotAllowed extends Error {
  constructor() {
    super("You are not in this group any more.");
  }
}

/** Where one account keeps everything. Only people who are in a group can use what is under its code. */
export interface Cloud {
  /** Stores each record unless the server already has a newer version. Returns the ones it stored. */
  push(code: string, records: SharedRecord[]): Promise<SharedRecord[]>;
  fetch(code: string): Promise<Batch>;
  /** Reports changes after `cursor`, then further ones as they happen, until stopped or something fails. */
  listen(code: string, cursor: number, onBatch: (batch: Batch) => void, onLost: () => void): () => void;
  /** Tells which groups this account is in, and as which member, now and whenever that changes. */
  watchGroups(onGroups: (groups: Map<string, string>) => void, onLost: () => void): () => void;
  /** Puts you in the group as this member. The group is made if it is new, or `old`: from before groups had people. */
  open(code: string, member: string, old: boolean): Promise<void>;
  /** Notes that this member is you, so that nobody else can become them while you are in the group. */
  claim(code: string, member: string): Promise<void>;
  isIn(code: string): Promise<boolean>;
  /** Takes the group out of the account, and deletes it if nobody else is in it. */
  leave(code: string): Promise<void>;
  /** Deletes everything the account has. Groups with others in them stay, without you. */
  erase(): Promise<void>;
  /** Ends a member's access. If they had joined, the current link stops working too, as they may still have it. */
  shutOut(code: string, member: string): Promise<void>;
  invite(code: string): Promise<string | null>;
  /** Replaces the group's invite. The one before stops working, also for whoever opened it but has not joined. */
  setInvite(code: string, invite: string | null): Promise<void>;
  /** Uses an invite. Returns the group's code, or null if the invite does not work. */
  enter(invite: string): Promise<string | null>;
}

declare const __FIREBASE__: { apiKey: string; projectId: string } | null | undefined;
export const firebase = typeof __FIREBASE__ === "undefined" ? null : __FIREBASE__;

/** False when the site was built without a server. */
export const sharingAvailable = firebase !== null;

/** The Google account in use, or null. */
export const account = signal<Account | null>(null);

/** True from signing in until what the account has is on this device. */
export const arriving = signal(false);

/** The name of a group somebody just took you out of. */
export const removedFrom = signal<string | null>(null);

const everything = () => run<SharedGroupInfo[]>("list_shared_groups");

/** Groups kept online, by group id. */
export const sharedGroups = computed(() => {
  void version.value;
  return new Map(everything().filter((info) => info.code !== PERSONAL).map((info) => [info.group_id, info]));
});

export type SyncStatus = "saving" | "saved" | "offline";
export const syncStatus = signal<Record<string, SyncStatus>>({});
/** All of it together. */
export const overallStatus = computed((): SyncStatus => {
  const all = Object.values(syncStatus.value);
  return all.includes("offline") ? "offline" : all.includes("saving") || all.length === 0 ? "saving" : "saved";
});
const setStatus = (group: string, status: SyncStatus) => {
  if (syncStatus.value[group] !== status) syncStatus.value = { ...syncStatus.value, [group]: status };
};

const RETRY_MS = 15_000;
/** Among the listeners, the one for the list of groups. */
const GROUPS = "groups";

let cloud: Cloud | null = null;
/** The account's groups as the server last told us, or null when it has not yet. */
let known: Map<string, string> | null = null;
const listeners = new Map<string, () => void>();
/** Groups that stopped sending changes. That happens to people who are taken out. */
const cut = new Set<string>();
/** Groups that cannot be opened here, so as not to try again and again. */
const unusable = new Set<string>();
/** Groups where the server knows which member this account is. */
const claimed = new Set<string>();
let syncing: Promise<void> | null = null;
let again = false;
let retry: ReturnType<typeof setTimeout> | undefined;

/** Makes everything on this device belong to the account, and keeps the two in step. Null stops that. */
export function connect(next: Cloud | null, user: Account | null) {
  listeners.forEach((stop) => stop());
  listeners.clear();
  cut.clear();
  unusable.clear();
  claimed.clear();
  clearTimeout(retry);
  cloud = next;
  known = null;
  syncStatus.value = {};
  account.value = user;
  arriving.value = false;
  if (!next || !user) return;
  run("use_account", { account_id: user.id, name: user.name, email: user.email });
  arriving.value = personal()?.cursor_ms === 0;
  void syncNow();
}

const personal = () => everything().find((info) => info.code === PERSONAL);

/** Resolves once what the account has is here. Returns how many groups there are. */
export async function arrived(): Promise<number> {
  if (arriving.peek()) await new Promise<void>((resolve) => {
    const stop = arriving.subscribe((busy) => {
      if (!busy) resolve(), queueMicrotask(() => stop());
    });
  });
  return sharedGroups.peek().size;
}

/** Sends whatever changed. Call it after any edit; calls that overlap become one more round. */
export function syncNow(): Promise<void> {
  again = true;
  syncing ??= (async () => {
    try {
      while (again) {
        again = false;
        await round();
      }
    } finally {
      syncing = null;
    }
  })();
  return syncing;
}

function retryLater() {
  arriving.value = false;
  clearTimeout(retry);
  retry = setTimeout(() => void syncNow(), RETRY_MS);
}

/** True once somebody signed out, here or in another tab. Ask after every wait, before touching what is on the device. */
const isOver = (server: Cloud) => server !== cloud || !personal();

async function round() {
  const server = cloud;
  if (!server || isOver(server)) return;
  let complete = true;
  const attempt = async (work: () => Promise<unknown>) => {
    try {
      await work();
    } catch {
      complete = false;
    }
  };

  if (!listeners.has(GROUPS)) {
    listeners.set(GROUPS, server.watchGroups((groups) => {
      known = groups;
      void syncNow();
    }, lost(GROUPS)));
  }
  for (const code of toLeave()) {
    await attempt(async () => {
      await server.leave(code);
      if (isOver(server)) return;
      known?.delete(code);
      run("mark_group_left", { code });
    });
    if (isOver(server)) return;
  }
  const groupsAreHere = known !== null;
  await attempt(() => followAccount(server));
  if (isOver(server)) return;
  // What the account already has comes first, or a new device would overwrite it with nothing.
  if (personal()!.cursor_ms === 0) {
    await attempt(async () => {
      const batch = await server.fetch(PERSONAL);
      if (!isOver(server)) merge(PERSONAL, batch);
    });
    if (isOver(server)) return;
    if (personal()!.cursor_ms === 0) return retryLater();
  }
  for (const { group } of run<GroupSummary[]>("list_groups", { include_archived: true })) {
    if (!sharedGroups.peek().has(group.id)) run("share_group", { group_id: group.id });
  }

  const all = everything();
  for (const [group, stop] of listeners) {
    if (group === GROUPS || all.some((info) => info.group_id === group)) continue;
    stop();
    listeners.delete(group);
  }
  for (const info of all) {
    complete = (await exchange(server, info)) && complete;
    if (isOver(server)) return;
  }
  if (!complete) retryLater();
  else if (groupsAreHere) arriving.value = false;
}

/** Another device may have added or deleted groups. */
async function followAccount(server: Cloud) {
  if (!known) return;
  const groups = known;
  const here = new Set<string>();
  for (const info of everything()) {
    here.add(info.code);
    if (info.code !== PERSONAL && info.online && !groups.has(info.code)) run("drop_shared_group", { group_id: info.group_id });
  }
  for (const [code, member] of groups) {
    if (here.has(code) || unusable.has(code)) continue;
    await bringBack(server, code, member);
    if (isOver(server)) return;
  }
}

async function bringBack(server: Cloud, code: string, member: string) {
  let batch: Batch;
  try {
    batch = await server.fetch(code);
  } catch (problem) {
    if (!(problem instanceof NotAllowed)) throw problem;
    try {
      await server.open(code, member, true);
      batch = await server.fetch(code);
    } catch (refused) {
      if (!(refused instanceof NotAllowed)) throw refused;
      return server.leave(code);
    }
  }
  if (isOver(server)) return;
  try {
    const { id } = run<Group>("join_shared_group", { code, records: batch.records, member_id: member, cursor_ms: batch.cursor });
    run("mark_group_online", { group_id: id });
  } catch (problem) {
    if (!(problem instanceof EngineError)) throw problem;
    unusable.add(code);
  }
}

const lost = (listener: string) => () => {
  listeners.delete(listener);
  cut.add(listener);
  retryLater();
};

function merge(group_id: string, { records, cursor }: Batch) {
  // The group may have been deleted here a moment ago.
  if (!everything().some((info) => info.group_id === group_id)) return;
  if (records.length > 0 || group_id === PERSONAL) run("apply_shared_records", { group_id, records, cursor_ms: cursor });
}

/**
 * Nothing waits for this, and a later round tries again. Edits get their place in time when they are first
 * noticed, which has to happen without a connection as well.
 */
function claim(server: Cloud, code: string, member: string) {
  claimed.add(code);
  server.claim(code, member).catch(() => void (server === cloud && claimed.delete(code)));
}

/** True once the server has everything of this group from this browser. */
async function exchange(server: Cloud, { group_id, code, self_member_id, cursor_ms, online }: SharedGroupInfo): Promise<boolean> {
  try {
    if (!online) {
      await server.open(code, self_member_id, cursor_ms > 0);
      if (isOver(server)) return false;
      run("mark_group_online", { group_id });
      known?.set(code, self_member_id);
    }
    if (code !== PERSONAL && !claimed.has(code)) claim(server, code, self_member_id);
    if (cut.has(group_id)) {
      if (code !== PERSONAL && !(await server.isIn(code))) throw new NotAllowed();
      if (isOver(server)) return false;
      cut.delete(group_id);
    }
    if (!listeners.has(group_id)) {
      listeners.set(group_id, server.listen(code, cursor_ms, (batch) => merge(group_id, batch), lost(group_id)));
    }
    if (!everything().some((info) => info.group_id === group_id)) return true;
    const changes = run<SharedRecord[]>("shared_changes", { group_id });
    if (changes.length > 0) {
      setStatus(group_id, "saving");
      for (const change of changes) {
        if (change.kind === "member" && JSON.parse(change.body).removed) await server.shutOut(code, change.id.slice("member:".length));
      }
      const stored = await server.push(code, changes);
      if (isOver(server) || !everything().some((info) => info.group_id === group_id)) return true;
      run("mark_shared_pushed", { group_id, records: stored.map(({ id, version }) => ({ id, version })) });
    }
    setStatus(group_id, "saved");
    return true;
  } catch (problem) {
    const isOut = problem instanceof NotAllowed && code !== PERSONAL && !(await server.isIn(code).catch(() => true));
    if (isOver(server)) return false;
    if (isOut) {
      const name = run<GroupSummary[]>("list_groups", { include_archived: true }).find(({ group }) => group.id === group_id)?.group.name;
      run("drop_shared_group", { group_id });
      removedFrom.value = name ?? null;
      await server.leave(code).catch(() => {});
      return true;
    }
    setStatus(group_id, "offline");
    return false;
  }
}

function online(): Cloud {
  if (!cloud) throw new Error("Sign in with Google first.");
  return cloud;
}

/** New browsers call the owner "You", which means nothing to anyone else. */
export const needsName = (user: User) => ["", "you"].includes(user.name.trim().toLowerCase());

/** The code for a link that lets others in: the current one, or a new one if there is none. */
export async function inviteTo(group_id: string): Promise<string> {
  const server = online();
  await syncNow();
  const info = sharedGroups.peek().get(group_id);
  if (!info?.online) throw new Error("No connection. Check your internet and try again.");
  const current = await server.invite(info.code);
  if (current) return current;
  const { code } = run<{ code: string }>("new_code");
  await server.setInvite(info.code, code);
  return code;
}

/** From now on the link lets nobody in. Whoever is in the group already stays. */
export const cancelInvite = async (group_id: string) => online().setInvite(sharedGroups.peek().get(group_id)!.code, null);

/** A group found through a link, not joined yet. */
export interface Found { code: string; preview: SharedGroupPreview; batch: Batch }

export const codeIn = (text: string) => run<{ code: string | null }>("find_share_code", { text }).code;

export async function findGroup(invite: string): Promise<Found> {
  const server = online();
  const code = await server.enter(invite);
  if (!code) throw new Error("This link does not work any more. Ask for a new one.");
  const batch = await server.fetch(code);
  return { code, batch, preview: run("preview_shared_group", { records: batch.records }) };
}

export function joinGroup(found: Found, member_id: string | null, your_name: string | null): Group {
  const group = run<Group>("join_shared_group", {
    code: found.code, records: found.batch.records, member_id, your_name, cursor_ms: found.batch.cursor,
  });
  void syncNow();
  return group;
}

/** Groups that were deleted here, and that the account still has to leave. */
const toLeave = () => run<string[]>("list_groups_to_leave");

/** True while something on this device is not online yet, and would be lost by signing out. */
export const unsaved = () =>
  toLeave().length > 0 ||
  everything().some((info) => !info.online || run<SharedRecord[]>("shared_changes", { group_id: info.group_id }).length > 0);

/** Deletes everything the account has online, then `deleteUser` the account itself. This device keeps it until {@link forgetDevice}. */
export async function eraseAccount(deleteUser: () => Promise<void>) {
  const server = online();
  const user = account.peek();
  // The others in a group keep the expenses and a name to go with them, and need nothing else.
  run("update_profile", { upi_id: "" });
  await syncNow();
  if (unsaved()) throw new Error("No connection, so nothing was deleted. Check your internet and try again.");
  // Nothing may be sent any more, or it would be back the next moment.
  connect(null, user);
  try {
    await server.erase();
    await deleteUser();
  } catch (problem) {
    connect(server, user);
    throw problem;
  }
}

/** Empties this device. The account keeps what is online. */
export function forgetDevice() {
  connect(null, null);
  run("sign_out");
}
