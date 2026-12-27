import { afterEach, beforeEach, expect, test } from "bun:test";
import { Engine } from "../engine/splitwise_wasm.js";
import { run, version } from "../src/engine.ts";
import { inviteMessage } from "../src/invite.ts";
import {
  account, arrived, cancelInvite, type Cloud, codeIn, connect, eraseAccount, findGroup, forgetDevice, inviteTo, joinGroup, PERSONAL,
  removedFrom, sharedGroups, syncNow, syncStatus, unsaved,
} from "../src/sync.ts";
import type { Balances, Expense, Group, GroupDetail, GroupSummary, SharedGroupInfo, SharedRecord, User } from "../src/types.ts";
import { freshEngine } from "./browser.ts";
import { PretendServer } from "./pretend-cloud.ts";

/** Another device, with the same engine and the same server. */
class Phone {
  private engine = new Engine();
  private cloud: Cloud;
  constructor(server: PretendServer, who: string, name: string) {
    this.cloud = server.as(who);
    this.run("use_account", { account_id: who, name });
  }
  run<T>(cmd: string, payload?: object): T {
    const reply = JSON.parse(this.engine.execute(JSON.stringify({ cmd, payload })));
    if (!reply.ok) throw new Error(reply.error.message);
    return reply.data;
  }
  async join(invite: string, member_id: string | null) {
    const code = (await this.cloud.enter(invite))!;
    const { records, cursor } = await this.cloud.fetch(code);
    this.run("join_shared_group", { code, records, member_id, cursor_ms: cursor });
    await this.sync();
  }
  async sync() {
    for (const { group } of this.run<GroupSummary[]>("list_groups", {})) this.run("share_group", { group_id: group.id });
    for (const { group_id, code, self_member_id, online } of this.run<SharedGroupInfo[]>("list_shared_groups")) {
      if (!online) {
        await this.cloud.open(code, self_member_id, false);
        this.run("mark_group_online", { group_id });
      }
      const { records, cursor } = await this.cloud.fetch(code);
      this.run("apply_shared_records", { group_id, records, cursor_ms: cursor });
      const stored = await this.cloud.push(code, this.run<SharedRecord[]>("shared_changes", { group_id }));
      this.run("mark_shared_pushed", { group_id, records: stored.map(({ id, version }) => ({ id, version })) });
    }
  }
}

let server: PretendServer;
let trip: Group;
const asha = { id: "asha", name: "Asha", email: "asha@example.com" };
const signIn = (user = asha) => connect(server.as(user.id), user);
const settle = async () => {
  for (let i = 0; i < 4; i++) {
    await syncNow();
    await Bun.sleep(1);
  }
};
const cost = (group: string | null, payer: string, minor: number, people: string[]) => ({
  group_id: group, description: "Dinner", total_minor: minor, currency: "INR", category: "dining", date: "2026-12-26",
  payers: [{ user_id: payer, paid_minor: minor }], split_input: { mode: "equal", participant_ids: people },
});
const owed = () =>
  run<GroupDetail>("get_group_detail", { id: trip.id }).member_balances.find((balance) => balance.user_id === "u_self")?.net_minor;
const groupNames = () => run<GroupSummary[]>("list_groups", {}).map(({ group }) => group.name);
const codeOf = (group: string) => sharedGroups.value.get(group)!.code;

beforeEach(async () => {
  await freshEngine();
  version.value++;
  server = new PretendServer();
  const rohan = run<User>("add_friend", { name: "Rohan" });
  trip = run<Group>("create_group", { name: "Goa", group_type: "trip", member_ids: [rohan.id] });
  signIn();
});
afterEach(() => connect(null, null));
const rohan = () => trip.member_ids.find((id) => id !== "u_self")!;

test("a phone joins a group from the website, and both see each other's changes", async () => {
  const phone = new Phone(server, "rohan", "Rohan Mehta");
  await phone.join(await inviteTo(trip.id), rohan());
  await settle();
  expect(sharedGroups.value.get(trip.id)?.joined_count).toBe(2);
  expect(syncStatus.value[trip.id]).toBe("saved");

  // From the phone to the website.
  const me = sharedGroups.value.get(trip.id)!.self_member_id;
  phone.run("add_expense", cost(trip.id, "u_self", 90_000, ["u_self", me]));
  await phone.sync();
  await settle();
  expect(owed()).toBe(-45_000);

  // And back.
  run("add_expense", cost(trip.id, "u_self", 30_000, ["u_self", rohan()]));
  await settle();
  await phone.sync();
  expect(phone.run<GroupDetail>("get_group_detail", { id: trip.id }).expenses).toHaveLength(2);
  expect(owed()).toBe(-30_000);
});

test("the website joins a group from a phone", async () => {
  const phone = new Phone(server, "rohan", "Rohan");
  const flat = phone.run<Group>("create_group", { name: "Flat", group_type: "home", member_ids: [phone.run<User>("add_friend", { name: "Asha" }).id] });
  await phone.sync();
  const { code } = phone.run<SharedGroupInfo[]>("list_shared_groups").find((info) => info.group_id === flat.id)!;
  await server.as("rohan").setInvite(code, "ABC");

  const found = await findGroup("ABC");
  expect(found.preview.name).toBe("Flat");
  expect(found.preview.members.find((member) => member.id === found.preview.suggested_member_id)?.name).toBe("Asha");
  joinGroup(found, found.preview.suggested_member_id, null);
  await settle();
  expect(server.groupsOf("asha")).toContain(code);
  await phone.sync();
  expect(phone.run<SharedGroupInfo[]>("list_shared_groups").find((info) => info.group_id === flat.id)?.joined_count).toBe(2);
});

test("everything is saved without asking, and signing out and in again changes what is here", async () => {
  run("add_expense", cost(trip.id, "u_self", 10_000, trip.member_ids));
  run("add_expense", cost(null, "u_self", 6_000, ["u_self", rohan()]));
  await settle();
  expect(unsaved()).toBe(false);
  const standing = () => run<Balances>("get_balances_summary").by_currency;
  const before = standing();
  expect(before).toEqual([{ currency: "INR", amount_minor: 8_000 }]);

  forgetDevice();
  expect(account.value).toBeNull();
  expect(groupNames()).toEqual([]);
  expect(localStorage.getItem("splitwiser.state")).not.toContain("Rohan");

  signIn({ id: "zoe", name: "Zoe", email: "zoe@example.com" });
  await settle();
  expect(groupNames()).toEqual([]);
  expect(run<User>("get_profile").name).toBe("Zoe");
  forgetDevice();

  signIn();
  expect(await arrived()).toBe(1);
  expect(groupNames()).toEqual(["Goa"]);
  expect(standing()).toEqual(before);
  expect(run<User>("get_profile")).toMatchObject({ name: "Asha", email: "asha@example.com" });
});

test("signing out in the middle of anything leaves nothing behind", async () => {
  run("add_expense", cost(null, "u_self", 6_000, ["u_self", rohan()]));
  await settle();
  // One more step gets done each time before signing out.
  for (let steps = 0; steps < 60; steps++) {
    forgetDevice();
    signIn();
    const syncing = syncNow();
    for (let i = 0; i < steps; i++) await Promise.resolve();
    forgetDevice();
    if (steps % 2) signIn({ id: "zoe", name: "Zoe", email: "zoe@example.com" });
    await syncing;
    await settle();
    expect(groupNames()).toEqual([]);
    expect(run<unknown[]>("list_friends")).toEqual([]);
    expect(server.recordsOf("account zoe").every((record) => !record.body.includes("Rohan"))).toBe(true);
  }
});

test("deleting the account leaves nothing online but what others share", async () => {
  run("update_profile", { upi_id: "asha@bank" });
  const flat = run<Group>("create_group", { name: "Flat", group_type: "home", member_ids: [] });
  run("add_expense", cost(null, "u_self", 6_000, ["u_self", rohan()]));
  const phone = new Phone(server, "rohan", "Rohan");
  await phone.join(await inviteTo(trip.id), rohan());
  run("add_expense", cost(trip.id, "u_self", 10_000, trip.member_ids));
  await settle();
  const [shared, own] = [codeOf(trip.id), codeOf(flat.id)];
  expect(server.recordsOf(own).length).toBeGreaterThan(0);

  server.goOffline();
  const deleted: string[] = [];
  const deleteUser = async () => void deleted.push("asha");
  expect(eraseAccount(deleteUser)).rejects.toThrow("nothing was deleted");
  await settle();
  server.offline = false;
  await settle();
  expect(server.recordsOf("account asha").length).toBeGreaterThan(0);

  expect(deleted).toEqual([]);
  await eraseAccount(deleteUser);
  expect(deleted).toEqual(["asha"]);
  // Whatever still happens before the device is emptied must not put anything back.
  run("add_expense", cost(trip.id, "u_self", 1_000, trip.member_ids));
  await settle();
  forgetDevice();
  expect(server.recordsOf("account asha")).toEqual([]);
  expect(server.recordsOf(own)).toEqual([]);
  expect(server.groupsOf("asha")).toEqual([]);
  expect(server.peopleIn(shared)).toEqual(["rohan"]);
  expect(JSON.stringify(server.recordsOf(shared))).not.toContain("asha@bank");
  expect(groupNames()).toEqual([]);

  await phone.sync();
  expect(phone.run<GroupDetail>("get_group_detail", { id: trip.id }).expenses).toHaveLength(1);
  signIn();
  expect(await arrived()).toBe(0);
});

test("a name the user chose is kept", async () => {
  run("update_profile", { name: "Ash" });
  await settle();
  forgetDevice();
  signIn();
  await arrived();
  expect(run<User>("get_profile").name).toBe("Ash");
});

test("changes made offline are kept and sent later", async () => {
  await settle();
  const code = codeOf(trip.id);
  const before = server.recordsOf(code).length;
  server.goOffline();
  const expense = run<Expense>("add_expense", cost(trip.id, "u_self", 5_000, trip.member_ids));
  await settle();
  expect(syncStatus.value[trip.id]).toBe("offline");
  expect(server.recordsOf(code)).toHaveLength(before);
  expect(unsaved()).toBe(true);

  server.offline = false;
  await settle();
  expect(syncStatus.value[trip.id]).toBe("saved");
  expect(server.recordsOf(code).map((record) => record.id)).toContain(expense.id);
  expect(unsaved()).toBe(false);
});

test("an edit made after opening without a connection does not beat a later one from another device", async () => {
  await settle();
  const phone = new Phone(server, "rohan", "Rohan");
  await phone.join(await inviteTo(trip.id), trip.member_ids.find((id) => id !== "u_self")!);
  const { id } = run<Expense>("add_expense", cost(trip.id, "u_self", 10_000, ["u_self"]));
  await settle();
  await phone.sync();

  connect(null, asha);
  server.offline = true;
  signIn();
  run("update_expense", { id, ...cost(trip.id, "u_self", 20_000, ["u_self"]) });
  await settle();
  await Bun.sleep(5);
  server.offline = false;
  const theirs = phone.run<Expense>("get_expense", { id });
  phone.run("update_expense", { id, ...cost(trip.id, theirs.payers[0]!.user_id, 30_000, [theirs.payers[0]!.user_id]) });
  await phone.sync();
  await Bun.sleep(5);
  await settle();
  expect(run<Expense>("get_expense", { id }).total_minor).toBe(30_000);
});

test("a device that was never online does not overwrite the account", async () => {
  run("update_profile", { upi_id: "asha@bank" });
  await settle();
  forgetDevice();
  server.goOffline();
  signIn();
  await settle();
  server.offline = false;
  await settle();
  expect(run<User>("get_profile").upi_id).toBe("asha@bank");
});

test("a cancelled link lets nobody in, a new one does, and whoever joined stays", async () => {
  const old = await inviteTo(trip.id);
  expect(await inviteTo(trip.id)).toBe(old);
  const phone = new Phone(server, "rohan", "Rohan");
  await phone.join(old, rohan());

  await cancelInvite(trip.id);
  expect(await server.as("max").enter(old)).toBeNull();
  const next = await inviteTo(trip.id);
  expect(next).not.toBe(old);
  expect(await server.as("max").enter(old)).toBeNull();
  expect(await server.as("max").enter(next)).toBe(codeOf(trip.id));
  expect(server.peopleIn(codeOf(trip.id))).toContain("max");
  await cancelInvite(trip.id);
  expect(server.peopleIn(codeOf(trip.id))).toEqual(["asha", "rohan"]);

  phone.run("add_expense", cost(trip.id, "u_self", 1_000, ["u_self"]));
  await phone.sync();
  await settle();
  expect(run<GroupDetail>("get_group_detail", { id: trip.id }).expenses).toHaveLength(1);
});

test("somebody who is taken out loses access, and so does their link", async () => {
  const link = await inviteTo(trip.id);
  const phone = new Phone(server, "rohan", "Rohan");
  await phone.join(link, rohan());
  await settle();
  run("remove_group_member", { group_id: trip.id, user_id: rohan() });
  await settle();
  expect(server.peopleIn(codeOf(trip.id))).toEqual(["asha"]);
  expect(phone.sync()).rejects.toThrow("not in this group");
  expect(await server.as("rohan").enter(link)).toBeNull();
});

test("taking out someone who never joined leaves the link alone", async () => {
  const link = await inviteTo(trip.id);
  run("remove_group_member", { group_id: trip.id, user_id: rohan() });
  await settle();
  expect(await inviteTo(trip.id)).toBe(link);
});

test("an edit of someone who has just joined gives way to what they say themselves", async () => {
  await settle();
  const link = await inviteTo(trip.id);
  const rohan = trip.member_ids.find((id) => id !== "u_self")!;
  // This browser loses the connection, and hears of nothing until it is back.
  server.goOffline();
  server.offline = false;
  const phone = new Phone(server, "rohan", "Rohan");
  phone.run("update_profile", { upi_id: "rohan@bank" });
  await phone.join(link, rohan);
  await Bun.sleep(2);
  run("update_friend", { id: rohan, upi_id: "old@bank" });
  await settle();
  const stored = server.recordsOf(codeOf(trip.id)).find((record) => record.id === `member:${rohan}`)!;
  expect(JSON.parse(stored.body).upi_id).toBe("rohan@bank");
  expect(syncStatus.value[trip.id]).toBe("saved");
  expect(unsaved()).toBe(false);
});

test("being taken out of a group removes it from this browser", async () => {
  const phone = new Phone(server, "rohan", "Rohan");
  const flat = phone.run<Group>("create_group", { name: "Flat", group_type: "home", member_ids: [phone.run<User>("add_friend", { name: "Asha" }).id] });
  await phone.sync();
  const { code } = phone.run<SharedGroupInfo[]>("list_shared_groups").find((info) => info.group_id === flat.id)!;
  await server.as("rohan").setInvite(code, "ABC");
  const found = await findGroup("ABC");
  const member = found.preview.suggested_member_id!;
  joinGroup(found, member, null);
  await settle();
  expect(groupNames()).toEqual(["Flat", "Goa"]);

  await server.as("rohan").shutOut(code, member);
  await settle();
  expect(groupNames()).toEqual(["Goa"]);
  expect(removedFrom.value).toBe("Flat");
  expect(server.groupsOf("asha")).not.toContain(code);
});

test("a deleted group does not come back, even when deleted offline", async () => {
  await settle();
  expect(server.groupsOf("asha")).toEqual([codeOf(trip.id)]);
  server.goOffline();
  run("delete_group", { id: trip.id });
  await settle();
  expect(unsaved()).toBe(true);
  server.offline = false;
  await settle();
  expect(server.groupsOf("asha")).toEqual([]);
  expect(groupNames()).toEqual([]);
});

test("a group deleted on another device goes away here", async () => {
  await settle();
  await server.as("asha").leave(codeOf(trip.id));
  await settle();
  expect(groupNames()).toEqual([]);
});

test("a group from before links could be cancelled still opens, by its old link too", async () => {
  const old = new Phone(server, "asha", "Asha");
  const group = old.run<Group>("create_group", { name: "Temp", group_type: "trip", member_ids: [] });
  const info = old.run<SharedGroupInfo>("share_group", { group_id: group.id });
  server.addOld("asha", info.code, info.self_member_id, old.run<SharedRecord[]>("shared_changes", { group_id: group.id }));
  forgetDevice();
  signIn();
  await settle();
  expect(groupNames()).toContain("Temp");
  expect(await server.as("rohan").enter(info.code)).toBe(info.code);
  await cancelInvite(group.id);
  expect(await server.as("max").enter(info.code)).toBeNull();
});

test("nothing is written when nothing changed", async () => {
  await settle();
  const before = server.writes;
  version.value++;
  await settle();
  forgetDevice();
  signIn();
  await arrived();
  await settle();
  expect(server.writes).toBe(before);
  expect(server.recordsOf(`account asha`).length).toBeGreaterThan(0);
  expect(run<SharedGroupInfo[]>("list_shared_groups").some((info) => info.code === PERSONAL)).toBe(true);
});

test("both apps find the code in an invitation from the website", async () => {
  const code = await inviteTo(trip.id);
  const message = inviteMessage("Goa 2026 trip", code, "https://splitwiser.example");
  expect(codeIn(message)).toBe(code);
  expect(new Phone(server, "rohan", "Rohan").run<{ code: string }>("find_share_code", { text: message }).code).toBe(code);
  expect(codeIn(message.split("#")[1]!)).toBe(code);
});
