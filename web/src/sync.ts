import { computed, signal } from "@preact/signals";
import { run, version } from "./engine.ts";
import type { Group, SharedGroupInfo, SharedGroupPreview, SharedRecord, User } from "./types.ts";

/** Records that arrived from the server, and the server time of the newest one. */
export interface Batch { records: SharedRecord[]; cursor: number }
export interface Account { id: string; name: string | null; email: string | null }

/** Where shared groups are kept online. A group's code is its address: whoever has it can use it. */
export interface Cloud {
  /** Stores each record unless the server already has a newer version. Returns the ones it stored. */
  push(code: string, records: SharedRecord[]): Promise<SharedRecord[]>;
  /** The whole group. Empty if there is nothing under this code. */
  fetch(code: string): Promise<Batch>;
  /** Reports changes after `cursor`, then further ones as they happen, until stopped or the connection fails. */
  listen(code: string, cursor: number, onBatch: (batch: Batch) => void, onLost: () => void): () => void;
  /** The groups this account is in, with which member it is. They come back when signing in elsewhere. */
  remember(code: string, member: string): Promise<void>;
  forget(code: string): Promise<void>;
  remembered(): Promise<{ code: string; member: string }[]>;
}

declare const __FIREBASE__: { apiKey: string; projectId: string } | null | undefined;
export const firebase = typeof __FIREBASE__ === "undefined" ? null : __FIREBASE__;

/** False when the site was built without a server. */
export const sharingAvailable = firebase !== null;

/** The Google account in use, or null. */
export const account = signal<Account | null>(null);

/** Shared groups in this browser, by group id. */
export const sharedGroups = computed(() => {
  void version.value;
  return new Map(run<SharedGroupInfo[]>("list_shared_groups").map((info) => [info.group_id, info]));
});

export type SyncStatus = "saving" | "saved" | "offline";
export const syncStatus = signal<Record<string, SyncStatus>>({});
const setStatus = (group: string, status: SyncStatus) => {
  if (syncStatus.value[group] !== status) syncStatus.value = { ...syncStatus.value, [group]: status };
};

const RETRY_MS = 15_000;
const FORGET = "splitwiser.forget";

let cloud: Cloud | null = null;
const listeners = new Map<string, () => void>();
let syncing: Promise<void> | null = null;
let again = false;
let retry: ReturnType<typeof setTimeout> | undefined;

/** Starts keeping this browser's shared groups in step. Null stops it, for example after signing out. */
export function connect(next: Cloud | null) {
  listeners.forEach((stop) => stop());
  listeners.clear();
  clearTimeout(retry);
  cloud = next;
  syncStatus.value = {};
  if (cloud) void syncNow();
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
  clearTimeout(retry);
  retry = setTimeout(() => void syncNow(), RETRY_MS);
}

async function round() {
  const server = cloud;
  if (!server) return;
  const shared = sharedGroups.peek();
  for (const [group, stop] of listeners) {
    if (!shared.has(group)) {
      stop();
      listeners.delete(group);
    }
  }
  let complete = true;
  for (const info of shared.values()) {
    if (!listeners.has(info.group_id)) listen(server, info);
    complete = (await send(server, info)) && complete;
  }
  for (const code of toForget()) {
    await server.forget(code).then(
      () => localStorage.setItem(FORGET, JSON.stringify(toForget().filter((other) => other !== code))),
      () => (complete = false),
    );
  }
  if (!complete && server === cloud) retryLater();
}

function listen(server: Cloud, info: SharedGroupInfo) {
  const group = info.group_id;
  const stop = server.listen(info.code, info.cursor_ms, (batch) => merge(group, batch), () => {
    listeners.delete(group);
    setStatus(group, "offline");
    retryLater();
  });
  listeners.set(group, stop);
}

function merge(group: string, batch: Batch) {
  // The group may have been deleted here a moment ago.
  if (batch.records.length === 0 || !sharedGroups.peek().has(group)) return;
  run("apply_shared_records", { group_id: group, records: batch.records, cursor_ms: batch.cursor });
}

/** True once the server has everything from this browser. */
async function send(server: Cloud, { group_id, code }: SharedGroupInfo): Promise<boolean> {
  if (!sharedGroups.peek().has(group_id)) return true;
  const changes = run<SharedRecord[]>("shared_changes", { group_id });
  if (changes.length > 0) {
    setStatus(group_id, "saving");
    try {
      markPushed(group_id, await server.push(code, changes));
    } catch {
      setStatus(group_id, "offline");
      return false;
    }
  }
  setStatus(group_id, "saved");
  return true;
}

function markPushed(group_id: string, records: SharedRecord[]) {
  if (!sharedGroups.peek().has(group_id)) return;
  run("mark_shared_pushed", { group_id, records: records.map((record) => ({ id: record.id, version: record.version })) });
}

function online(): Cloud {
  if (!cloud) throw new Error("Sign in with Google first.");
  return cloud;
}

/** New browsers call the owner "You", which means nothing to anyone else. */
export const needsName = (user: User) => ["", "you"].includes(user.name.trim().toLowerCase());

/** After signing in: fills in the profile and brings back this account's groups. Returns how many came back. */
export async function welcomeBack(user: Account): Promise<number> {
  const server = online();
  const me = run<User>("get_profile");
  // Fill in what is missing, but keep a name the user chose.
  run("update_profile", {
    name: (needsName(me) && user.name?.trim()) || null,
    email: (!me.email && user.email) || null,
  });
  const here = [...sharedGroups.peek().values()];
  await Promise.all(here.map((info) => server.remember(info.code, info.self_member_id)));
  let back = 0;
  for (const { code, member } of await server.remembered()) {
    if (here.some((info) => info.code === code)) continue;
    try {
      const batch = await server.fetch(code);
      run("join_shared_group", { code, records: batch.records, member_id: member, cursor_ms: batch.cursor });
      back += 1;
    } catch {
      // One group that cannot be read must not keep the others away.
    }
  }
  void syncNow();
  return back;
}

/** Puts a group online and returns the code that lets others in. */
export async function shareGroup(group_id: string, your_name: string | null): Promise<string> {
  const server = online();
  const info = run<SharedGroupInfo>("share_group", { group_id, your_name });
  try {
    markPushed(group_id, await server.push(info.code, run("shared_changes", { group_id })));
  } catch (error) {
    // A code that leads nowhere would only confuse people, so do not leave it half shared.
    run("stop_sharing", { group_id });
    throw error;
  }
  server.remember(info.code, info.self_member_id).catch(() => {});
  void syncNow();
  return info.code;
}

/** A group found by its code, not joined yet. */
export interface Found { code: string; preview: SharedGroupPreview; batch: Batch }

export const codeIn = (text: string) => run<{ code: string | null }>("find_share_code", { text }).code;

export async function findGroup(code: string): Promise<Found> {
  const batch = await online().fetch(code);
  return { code, batch, preview: run("preview_shared_group", { records: batch.records }) };
}

export function joinGroup(found: Found, member_id: string | null, your_name: string | null): Group {
  const group = run<Group>("join_shared_group", {
    code: found.code, records: found.batch.records, member_id, your_name, cursor_ms: found.batch.cursor,
  });
  const info = sharedGroups.peek().get(group.id);
  if (info) cloud?.remember(info.code, info.self_member_id).catch(() => {});
  void syncNow();
  return group;
}

const toForget = (): string[] => JSON.parse(localStorage.getItem(FORGET) ?? "[]");

/** Runs something that takes a group off this browser, so that it does not come back at the next sign-in. */
export function groupDeleted(group_id: string, action: () => void) {
  const code = sharedGroups.peek().get(group_id)?.code;
  action();
  if (code) localStorage.setItem(FORGET, JSON.stringify([...toForget(), code]));
  void syncNow();
}

/** Leaves the group as it is here and for everyone else, but no longer connected. */
export const stopSharing = (group_id: string) => groupDeleted(group_id, () => run("stop_sharing", { group_id }));
