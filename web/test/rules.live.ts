/** The real firestore.rules and the real Firestore client, in Google's emulator: `bun run test:rules`. */
import { beforeAll, beforeEach, expect, test } from "bun:test";
import { initializeApp } from "firebase/app";
import { connectAuthEmulator, deleteUser, getAuth, GoogleAuthProvider, signInAnonymously, signInWithCredential } from "firebase/auth";
import {
  collection, connectFirestoreEmulator, deleteDoc, doc, getDoc, getDocs, initializeFirestore, memoryLocalCache, serverTimestamp,
  setDoc, updateDoc, writeBatch,
} from "firebase/firestore";
import { storeOf } from "../src/store.ts";
import { run } from "../src/engine.ts";
import {
  arrived, cancelInvite, type Cloud, connect, eraseAccount, findGroup, forgetDevice, inviteTo, joinGroup, NotAllowed, PERSONAL,
  sharedGroups, syncNow, unsaved,
} from "../src/sync.ts";
import type { Group, GroupDetail, GroupSummary, SharedRecord, User } from "../src/types.ts";
import { freshEngine } from "./browser.ts";

async function person(name: string, { anonymous = false, device = name } = {}) {
  const app = initializeApp({ projectId: "demo-splitwiser", apiKey: "none" }, device);
  const auth = getAuth(app);
  connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });
  const { user } = anonymous
    ? await signInAnonymously(auth)
    : await signInWithCredential(auth, GoogleAuthProvider.credential(JSON.stringify({ sub: name, email: `${name}@example.com`, email_verified: true })));
  const db = initializeFirestore(app, { localCache: memoryLocalCache() });
  connectFirestoreEmulator(db, "127.0.0.1", 8080);
  return { uid: user.uid, user, db, cloud: storeOf(db, user.uid) };
}
type Person = Awaited<ReturnType<typeof person>>;

let asha: Person, rohan: Person, zoe: Person, nobody: Person;
let code: string;
const newCode = () => Array.from({ length: 24 }, () => "BCDFGHJKLMNPQRSTVWXYZ23456789"[Math.floor(Math.random() * 29)]).join("");
const record = (id: string, version = 1): SharedRecord => ({ id, kind: "expense", version, by: "u_1", body: "{}" });
const refused = async (work: Promise<unknown>) => {
  const problem = await work.then(() => null, (error) => error);
  expect(problem instanceof NotAllowed || problem?.code === "permission-denied", String(problem ?? "it was allowed")).toBe(true);
};
const groups = (cloud: Cloud) =>
  new Promise<string[]>((resolve) => {
    const stop = cloud.watchGroups((all) => (resolve([...all.keys()]), queueMicrotask(() => stop())), () => resolve([]));
  });

beforeAll(async () => {
  [asha, rohan, zoe] = await Promise.all([person("asha"), person("rohan"), person("zoe")]);
  nobody = await person("nobody", { anonymous: true });
});
beforeEach(async () => {
  code = newCode();
  await asha.cloud.open(code, "u_asha", false);
  await asha.cloud.push(code, [record("e1")]);
});

test("a link lets someone in, and both can use the group", async () => {
  const link = newCode();
  expect(await asha.cloud.invite(code)).toBeNull();
  await asha.cloud.setInvite(code, link);
  expect(await asha.cloud.invite(code)).toBe(link);
  expect(await rohan.cloud.enter(link)).toBe(code);
  expect((await rohan.cloud.fetch(code)).records).toHaveLength(1);
  await rohan.cloud.open(code, "u_rohan", false);
  expect(await rohan.cloud.push(code, [record("e2")])).toHaveLength(1);
  expect(await rohan.cloud.enter(link)).toBe(code);
  expect((await asha.cloud.fetch(code)).records).toHaveLength(2);
  expect(await groups(rohan.cloud)).toContain(code);
});

test("a cancelled or replaced link does not work, and whoever is in stays in", async () => {
  const [first, second] = [newCode(), newCode()];
  await asha.cloud.setInvite(code, first);
  await rohan.cloud.enter(first);
  await rohan.cloud.open(code, "u_rohan", false);
  await asha.cloud.setInvite(code, second);
  expect(await zoe.cloud.enter(first)).toBeNull();
  await asha.cloud.setInvite(code, null);
  expect(await zoe.cloud.enter(second)).toBeNull();
  await refused(setDoc(doc(zoe.db, "groups", code, "people", zoe.uid), { invite: second }));
  expect((await rohan.cloud.fetch(code)).records).toHaveLength(1);
});

test("whoever opened a link without joining goes when it is cancelled", async () => {
  const link = newCode();
  await asha.cloud.setInvite(code, link);
  await rohan.cloud.enter(link);
  await rohan.cloud.open(code, "u_rohan", false);
  await zoe.cloud.enter(link);
  expect((await zoe.cloud.fetch(code)).records).toHaveLength(1);
  await asha.cloud.shutOut(code, "u_who_never_joined");
  expect(await asha.cloud.invite(code)).toBe(link);
  await asha.cloud.setInvite(code, null);
  await refused(zoe.cloud.fetch(code));
  expect((await rohan.cloud.fetch(code)).records).toHaveLength(1);
});

test("someone who is taken out is out, whatever they kept", async () => {
  const link = newCode();
  await asha.cloud.setInvite(code, link);
  await rohan.cloud.enter(link);
  await rohan.cloud.open(code, "u_rohan", false);
  await asha.cloud.shutOut(code, "u_rohan");
  expect(await rohan.cloud.isIn(code)).toBe(false);
  await refused(rohan.cloud.fetch(code));
  await refused(rohan.cloud.push(code, [record("e1", 5)]));
  expect(await rohan.cloud.enter(link)).toBeNull();
  await refused(rohan.cloud.open(code, "u_rohan", true));
  await refused(setDoc(doc(rohan.db, "groups", code, "people", rohan.uid), { invite: link }));
  await rohan.cloud.leave(code);
  expect(await groups(rohan.cloud)).not.toContain(code);
});

test("whoever made a group can be taken out as well", async () => {
  const link = newCode();
  await asha.cloud.setInvite(code, link);
  await rohan.cloud.enter(link);
  await rohan.cloud.open(code, "u_rohan", false);
  await rohan.cloud.shutOut(code, "u_asha");
  await refused(asha.cloud.fetch(code));
  await refused(setDoc(doc(asha.db, "groups", code, "people", asha.uid), { member: "u_asha" }));
  await refused(asha.cloud.open(code, "u_asha", false));
});

/** Rohan opens a new link, and joins if he gets to be someone. */
const letIn = async (who: Person, member?: string) => {
  const link = newCode();
  await asha.cloud.setInvite(code, link);
  await who.cloud.enter(link);
  if (member) {
    await who.cloud.open(code, member, false);
    await who.cloud.claim(code, member);
  }
};
/** What the engine sends about someone in the group. */
const about = (id: string, version: number, { name = "Asha", upi = "asha@bank", joined = true, removed = false } = {}): SharedRecord => ({
  id: `member:${id}`, kind: "member", version, by: id, body: JSON.stringify({ id, name, upi_id: upi, avatar_color: "#1CC29F", joined, removed }),
});

test("whoever only opened the link can look, and change nothing", async () => {
  await letIn(rohan);
  const at = (...path: string[]) => doc(rohan.db, "groups", code, ...path);
  expect((await rohan.cloud.fetch(code)).records).toHaveLength(1);
  await refused(rohan.cloud.push(code, [record("e1", 2)]));
  await refused(rohan.cloud.push(code, [record("e2")]));
  await refused(rohan.cloud.setInvite(code, null));
  await refused(rohan.cloud.shutOut(code, "u_asha"));
  await refused(deleteDoc(at("records", "e1")));
  await refused(deleteDoc(at("people", asha.uid)));
  await refused(deleteDoc(doc(rohan.db, "invites", (await asha.cloud.invite(code))!)));
  await refused(deleteDoc(at()));
  expect((await asha.cloud.fetch(code)).records).toHaveLength(1);
  // They can go again, though.
  await deleteDoc(at("people", rohan.uid));
  await refused(rohan.cloud.fetch(code));
});

test("whoever has joined decides on their own name and UPI ID", async () => {
  await asha.cloud.claim(code, "u_asha");
  // Someone Asha added, who has not joined: anybody can fill in their details, but not say that they are here.
  await asha.cloud.push(code, [about("u_asha", 1), about("u_max", 1, { name: "Max", joined: false })]);
  await letIn(rohan, "u_rohan");
  expect(await rohan.cloud.push(code, [about("u_max", 2, { name: "Max", upi: "max@bank", joined: false })])).toHaveLength(1);
  await refused(rohan.cloud.push(code, [about("u_max", 3, { name: "Max", upi: "rohan@bank" })]));

  await refused(rohan.cloud.push(code, [about("u_asha", 2, { upi: "rohan@bank" })]));
  await refused(rohan.cloud.push(code, [about("u_asha", 2, { joined: false })]));
  await refused(rohan.cloud.push(code, [about("u_asha", 2, { upi: "rohan@bank", removed: true })]));
  await refused(rohan.cloud.push(code, [{ ...about("u_asha", 2), body: `{"joined":true,"upi_id":"rohan@bank"}` }]));
  await refused(deleteDoc(doc(rohan.db, "groups", code, "records", "member:u_asha")));
  expect(await asha.cloud.push(code, [about("u_asha", 2, { name: 'As"joined":false,ha', upi: "new@bank" })])).toHaveLength(1);
  await refused(rohan.cloud.push(code, [about("u_asha", 3, { name: 'As"joined":false,ha', upi: "rohan@bank" })]));
  // Taking someone out is still possible, and says nothing else about them.
  expect(await rohan.cloud.push(code, [about("u_asha", 3, { name: 'As"joined":false,ha', upi: "new@bank", removed: true })])).toHaveLength(1);
});

test("nobody can become someone who is in the group", async () => {
  await asha.cloud.push(code, [about("u_asha", 1)]);
  await letIn(rohan, "u_rohan");
  // Asha's app has not noted yet that she is u_asha, but her record says that somebody is.
  await refused(rohan.cloud.open(code, "u_asha", false));
  await rohan.cloud.claim(code, "u_asha");
  await asha.cloud.claim(code, "u_asha");
  await refused(rohan.cloud.open(code, "u_asha", false));
  await refused(setDoc(doc(rohan.db, "groups", code, "members", "u_asha"), { uid: rohan.uid }));
  await refused(deleteDoc(doc(rohan.db, "groups", code, "members", "u_asha")));
  await deleteDoc(doc(rohan.db, "groups", code, "people", rohan.uid));
  const link = (await asha.cloud.invite(code))!;
  await refused(setDoc(doc(rohan.db, "groups", code, "people", rohan.uid), { member: "u_asha", invite: link }));
});

test("people who left can come back as themselves, also with another account", async () => {
  await asha.cloud.claim(code, "u_asha");
  await letIn(rohan, "u_rohan");
  await rohan.cloud.push(code, [about("u_rohan", 1, { name: "Rohan" })]);
  await rohan.cloud.leave(code);
  await letIn(rohan, "u_rohan");
  expect(await rohan.cloud.push(code, [about("u_rohan", 2, { name: "Rohan K" })])).toHaveLength(1);
  await rohan.cloud.leave(code);
  await letIn(zoe, "u_rohan");
  expect(await zoe.cloud.push(code, [about("u_rohan", 3, { name: "Rohan Z" })])).toHaveLength(1);
  // The last one out still leaves nothing behind.
  await zoe.cloud.leave(code);
  await asha.cloud.leave(code);
  await zoe.cloud.open(code, "u_zoe", false);
  expect((await zoe.cloud.fetch(code)).records).toHaveLength(0);
});

test("knowing a group's code is not enough", async () => {
  await refused(zoe.cloud.fetch(code));
  await refused(zoe.cloud.push(code, [record("e1", 9)]));
  await refused(zoe.cloud.invite(code));
  await refused(zoe.cloud.setInvite(code, newCode()));
  await refused(zoe.cloud.open(code, "u_zoe", false));
  await refused(zoe.cloud.open(code, "u_zoe", true));
  await refused(getDocs(collection(zoe.db, "groups", code, "people")));
  await refused(getDoc(doc(zoe.db, "groups", code, "people", asha.uid)));
  await refused(setDoc(doc(zoe.db, "groups", code, "people", zoe.uid), {}));
  await refused(setDoc(doc(zoe.db, "groups", code, "people", zoe.uid), { invite: null }));
  await refused(setDoc(doc(zoe.db, "groups", code), { owner: zoe.uid, invite: null }));
  await refused(setDoc(doc(zoe.db, "invites", newCode()), { group: code }));
  await refused(deleteDoc(doc(zoe.db, "groups", code, "people", asha.uid)));
  await refused(deleteDoc(doc(zoe.db, "groups", code, "records", "e1")));
  await refused(deleteDoc(doc(zoe.db, "groups", code)));
});

test("nothing can be listed or searched", async () => {
  await refused(getDocs(collection(asha.db, "groups")));
  await refused(getDocs(collection(asha.db, "invites")));
  await refused(getDocs(collection(asha.db, "users")));
});

test("people in a group cannot put others in it, or change who made it", async () => {
  await refused(setDoc(doc(asha.db, "groups", code, "people", zoe.uid), { member: "u_zoe" }));
  await refused(updateDoc(doc(asha.db, "groups", code), { owner: zoe.uid }));
  // An invite has to be the group's own.
  await refused(setDoc(doc(asha.db, "invites", newCode()), { group: code }));
});

test("only newer versions replace older ones", async () => {
  expect(await asha.cloud.push(code, [record("e1", 1)])).toHaveLength(0);
  expect(await asha.cloud.push(code, [record("e1", 2)])).toHaveLength(1);
  const target = doc(asha.db, "groups", code, "records", "e1");
  const { id: _, ...content } = record("e1", 1);
  await refused(setDoc(target, { ...content, at: serverTimestamp() }));
  await refused(setDoc(target, { ...content, version: 3, at: new Date(0) }));
  await refused(setDoc(target, { ...content, version: 3, at: serverTimestamp(), extra: 1 }));
  await refused(setDoc(target, { ...content, version: Date.now() * 2, at: serverTimestamp() }));
});

test("what is yours alone stays yours alone", async () => {
  const mine: SharedRecord = { id: "profile", kind: "profile", version: 1, by: "u_self", body: "{}" };
  expect(await asha.cloud.push(PERSONAL, [mine])).toHaveLength(1);
  expect((await asha.cloud.fetch(PERSONAL)).records.map((entry) => entry.id)).toContain("profile");
  await refused(getDocs(collection(rohan.db, "users", asha.uid, "records")));
  await refused(getDocs(collection(rohan.db, "users", asha.uid, "groups")));
  await refused(setDoc(doc(rohan.db, "users", asha.uid, "groups", code), { member: "u_x" }));
  await refused(deleteDoc(doc(rohan.db, "users", asha.uid, "records", "profile")));
  await refused(setDoc(doc(rohan.db, "users", asha.uid, "records", "profile"), { ...mine, version: 2, at: serverTimestamp() }));
});

test("the last one out takes the group along, and anyone before leaves it to the others", async () => {
  const link = newCode();
  await asha.cloud.setInvite(code, link);
  await rohan.cloud.enter(link);
  await rohan.cloud.open(code, "u_rohan", false);
  await asha.cloud.push(code, Array.from({ length: 25 }, (_, n) => record(`more${n}`)));
  await asha.cloud.leave(code);
  await refused(asha.cloud.fetch(code));
  expect((await rohan.cloud.fetch(code)).records).toHaveLength(26);
  expect(await rohan.cloud.invite(code)).toBe(link);
  // Someone who only opened the link does not count.
  await zoe.cloud.enter(link);
  await rohan.cloud.leave(code);
  expect(await zoe.cloud.enter(link)).toBeNull();
  await refused(zoe.cloud.fetch(code));
  // The address is free again, so whoever takes it can see that nothing was left.
  await zoe.cloud.open(code, "u_zoe", false);
  expect((await zoe.cloud.fetch(code)).records).toHaveLength(0);
});

test("deleting an account deletes what only it has", async () => {
  const mia = await person("mia");
  const [own, shared, link] = [newCode(), newCode(), newCode()];
  await mia.cloud.open(own, "u_mia", false);
  await mia.cloud.open(shared, "u_mia", false);
  await mia.cloud.push(own, [record("mine")]);
  await mia.cloud.push(shared, [record("ours")]);
  await mia.cloud.push(PERSONAL, [{ ...record("profile"), kind: "profile" }, record("alone")]);
  await mia.cloud.setInvite(shared, link);
  await rohan.cloud.enter(link);
  await rohan.cloud.open(shared, "u_rohan", false);

  await mia.cloud.erase();
  expect((await mia.cloud.fetch(PERSONAL)).records).toHaveLength(0);
  expect(await groups(mia.cloud)).toEqual([]);
  await refused(mia.cloud.fetch(shared));
  expect((await rohan.cloud.fetch(shared)).records).toHaveLength(1);
  await zoe.cloud.open(own, "u_zoe", false);
  expect((await zoe.cloud.fetch(own)).records).toHaveLength(0);
  // Once more does no harm, for when the first time was cut short.
  await mia.cloud.erase();
});

test("without a Google account nothing works", async () => {
  await refused(nobody.cloud.open(newCode(), "u_x", false));
  await refused(nobody.cloud.enter(newCode()));
  await refused(nobody.cloud.fetch(PERSONAL));
});

test("a group from before groups had people opens for those who know its code", async () => {
  const old = newCode();
  await asha.cloud.open(old, "u_asha", true);
  await asha.cloud.push(old, [record("e1")]);
  // Another phone that was in it, updated later.
  await rohan.cloud.open(old, "u_rohan", true);
  expect((await rohan.cloud.fetch(old)).records).toHaveLength(1);
  await asha.cloud.setInvite(old, null);
  expect(await zoe.cloud.enter(old)).toBeNull();
  await refused(zoe.cloud.open(old, "u_zoe", true));
});

test("nobody can make up a group in someone else's name", async () => {
  const other = newCode();
  const batch = writeBatch(zoe.db);
  batch.set(doc(zoe.db, "groups", other), { owner: asha.uid, invite: null });
  batch.set(doc(zoe.db, "groups", other, "people", zoe.uid), { member: "u_zoe" });
  await refused(batch.commit());
});

test("the website deletes an account for good", async () => {
  await freshEngine();
  const noor = await person("noor");
  connect(noor.cloud, { id: noor.uid, name: "Noor", email: null });
  await arrived();
  run<User>("add_friend", { name: "Max" });
  run<Group>("create_group", { name: "Flat", group_type: "home", member_ids: [] });
  await syncNow();
  expect((await noor.cloud.fetch(PERSONAL)).records.length).toBeGreaterThan(1);
  expect(await groups(noor.cloud)).toHaveLength(1);

  await eraseAccount(() => deleteUser(noor.user));
  forgetDevice();
  await refused(noor.cloud.fetch(PERSONAL));
  // The same Google account can start again, with nothing in it.
  const again = await person("noor", { device: "another" });
  expect(again.uid).not.toBe(noor.uid);
  expect((await again.cloud.fetch(PERSONAL)).records).toHaveLength(0);
});

test("the website goes from account to account, with everything going through the real server", async () => {
  const until = async (what: string, done: () => boolean) => {
    for (let i = 0; !done(); i++) {
      if (i === 100) throw new Error(`never happened: ${what}`);
      await Bun.sleep(50);
    }
  };
  const signIn = async (person: Person, name: string) => {
    connect(person.cloud, { id: person.uid, name, email: null });
    return arrived();
  };
  const leave = async () => {
    // The page does this after every change.
    void syncNow();
    await until("everything saved", () => !unsaved());
    forgetDevice();
    expect(run<GroupSummary[]>("list_groups", {})).toEqual([]);
  };
  const names = () => run<GroupSummary[]>("list_groups", {}).map(({ group }) => group.name);

  await freshEngine();
  await signIn(asha, "Asha");
  const friend = run<User>("add_friend", { name: "Rohan" });
  const spend = (group_id: string | null, minor: number, people: string[]) =>
    run("add_expense", {
      group_id, description: "Dinner", total_minor: minor, currency: "INR", category: "dining", date: "2026-12-26",
      payers: [{ user_id: "u_self", paid_minor: minor }], split_input: { mode: "equal", participant_ids: people },
    });
  const goa = run<Group>("create_group", { name: "Goa", group_type: "trip", member_ids: [friend.id] });
  spend(goa.id, 10_000, ["u_self", friend.id]);
  spend(null, 5_000, ["u_self", friend.id]);
  const link = await inviteTo(goa.id);
  await leave();

  await signIn(rohan, "Rohan");
  expect(names()).not.toContain("Goa");
  const found = await findGroup(link);
  expect(found.preview.suggested_member_id).toBe(friend.id);
  joinGroup(found, friend.id, null);
  spend(goa.id, 4_000, ["u_self", found.preview.members.find((member) => member.id !== friend.id)!.id]);
  await syncNow();
  await leave();

  await signIn(asha, "Asha");
  expect(names()).toContain("Goa");
  const detail = run<GroupDetail>("get_group_detail", { id: goa.id });
  expect(detail.expenses).toHaveLength(2);
  expect(detail.member_balances.find((balance) => balance.user_id === "u_self")?.net_minor).toBe(3_000);
  expect(run<User[]>("list_friends").length).toBeGreaterThan(0);
  await cancelInvite(goa.id);
  expect(await zoe.cloud.enter(link)).toBeNull();
  // Settled, so Rohan can be taken out.
  run("record_settlement", {
    group_id: goa.id, from_user_id: friend.id, to_user_id: "u_self", amount_minor: 3_000, currency: "INR", payment_method: "upi",
    date: "2026-12-26",
  });
  run("remove_group_member", { group_id: goa.id, user_id: friend.id });
  const { code } = sharedGroups.value.get(goa.id)!;
  await leave();

  await signIn(rohan, "Rohan");
  expect(names()).not.toContain("Goa");
  expect(await rohan.cloud.isIn(code)).toBe(false);
  await leave();
  connect(null, null);
}, 30_000);
