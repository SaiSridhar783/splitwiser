import { afterEach, beforeEach, expect, test } from "bun:test";
import { Engine } from "../engine/splitwise_wasm.js";
import { run, version } from "../src/engine.ts";
import { inviteMessage } from "../src/invite.ts";
import {
  account, codeIn, connect, findGroup, groupDeleted, joinGroup, sharedGroups, shareGroup, stopSharing, syncNow, syncStatus, welcomeBack,
} from "../src/sync.ts";
import type { Expense, Group, GroupDetail, SharedGroupInfo, SharedRecord, User } from "../src/types.ts";
import { freshEngine } from "./browser.ts";
import { PretendServer } from "./pretend-cloud.ts";

/** Someone with the Android app: the same engine, talking to the same server. */
class Phone {
  private engine = new Engine();
  constructor(private server: PretendServer, name: string) {
    this.run("update_profile", { name });
  }
  run<T>(cmd: string, payload?: object): T {
    const reply = JSON.parse(this.engine.execute(JSON.stringify({ cmd, payload })));
    if (!reply.ok) throw new Error(reply.error.message);
    return reply.data;
  }
  async join(code: string, member_id: string | null) {
    const { records, cursor } = await this.server.as("friend").fetch(code);
    this.run("join_shared_group", { code, records, member_id, cursor_ms: cursor });
    await this.sync();
  }
  async sync() {
    for (const { group_id, code } of this.run<SharedGroupInfo[]>("list_shared_groups")) {
      const cloud = this.server.as("friend");
      const { records, cursor } = await cloud.fetch(code);
      this.run("apply_shared_records", { group_id, records, cursor_ms: cursor });
      const stored = await cloud.push(code, this.run<SharedRecord[]>("shared_changes", { group_id }));
      this.run("mark_shared_pushed", { group_id, records: stored.map(({ id, version }) => ({ id, version })) });
    }
  }
}

let server: PretendServer;
let trip: Group;
const settle = async () => {
  await syncNow();
  await Bun.sleep(1);
};
const cost = (group: string, payer: string, minor: number, people: string[]) => ({
  group_id: group, description: "Dinner", total_minor: minor, currency: "INR", category: "dining", date: "2026-12-26",
  payers: [{ user_id: payer, paid_minor: minor }], split_input: { mode: "equal", participant_ids: people },
});
const owed = () =>
  run<GroupDetail>("get_group_detail", { id: trip.id }).member_balances.find((balance) => balance.user_id === "u_self")?.net_minor;

beforeEach(async () => {
  await freshEngine();
  version.value++;
  server = new PretendServer();
  run("update_profile", { name: "Asha" });
  const rohan = run<User>("add_friend", { name: "Rohan" });
  trip = run<Group>("create_group", { name: "Goa", group_type: "trip", member_ids: [rohan.id] });
  connect(server.as("asha"));
});
afterEach(() => connect(null));

test("a phone joins a group shared from the website, and both see each other's changes", async () => {
  const code = await shareGroup(trip.id, null);
  const rohan = trip.member_ids.find((id) => id !== "u_self")!;
  const phone = new Phone(server, "Rohan Mehta");
  await phone.join(code, rohan);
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
  run("add_expense", cost(trip.id, "u_self", 30_000, ["u_self", rohan]));
  await settle();
  await phone.sync();
  expect(phone.run<GroupDetail>("get_group_detail", { id: trip.id }).expenses).toHaveLength(2);
  expect(owed()).toBe(-30_000);
});

test("the website joins a group shared from a phone", async () => {
  const phone = new Phone(server, "Rohan");
  const flat = phone.run<Group>("create_group", { name: "Flat", group_type: "home", member_ids: [phone.run<User>("add_friend", { name: "Asha" }).id] });
  const info = phone.run<SharedGroupInfo>("share_group", { group_id: flat.id });
  await phone.sync();

  const found = await findGroup(info.code);
  expect(found.preview.name).toBe("Flat");
  expect(found.preview.members.find((member) => member.id === found.preview.suggested_member_id)?.name).toBe("Asha");
  joinGroup(found, found.preview.suggested_member_id, null);
  await settle();
  expect(server.groupsOf("asha")).toContain(info.code);
  await phone.sync();
  expect(phone.run<SharedGroupInfo[]>("list_shared_groups")[0]?.joined_count).toBe(2);
});

test("changes made offline are kept and sent later", async () => {
  const code = await shareGroup(trip.id, null);
  await settle();
  const before = server.recordsOf(code).length;
  server.goOffline();
  const expense = run<Expense>("add_expense", cost(trip.id, "u_self", 5_000, trip.member_ids));
  await settle();
  expect(syncStatus.value[trip.id]).toBe("offline");
  expect(server.recordsOf(code)).toHaveLength(before);

  server.offline = false;
  await settle();
  expect(syncStatus.value[trip.id]).toBe("saved");
  expect(server.recordsOf(code).map((record) => record.id)).toContain(expense.id);
});

test("sharing without a connection leaves nothing half shared", async () => {
  server.offline = true;
  expect(shareGroup(trip.id, null)).rejects.toThrow("No connection");
  await settle();
  expect(sharedGroups.value.size).toBe(0);
});

test("signing in on a new browser brings the groups back", async () => {
  const code = await shareGroup(trip.id, null);
  run("add_expense", cost(trip.id, "u_self", 10_000, trip.member_ids));
  await settle();

  connect(null);
  run("reset_all_data");
  connect(server.as("asha"));
  account.value = { id: "asha", name: "Asha Rao", email: "asha@example.com" };
  expect(await welcomeBack(account.value)).toBe(1);
  expect(owed()).toBe(5_000);
  expect(run<User>("get_profile")).toMatchObject({ name: "Asha Rao", email: "asha@example.com" });
  expect(await welcomeBack(account.value)).toBe(0);
  expect(sharedGroups.value.get(trip.id)?.code).toBe(code);
});

test("signing in keeps a name the user chose", async () => {
  await welcomeBack({ id: "asha", name: "A. Rao (work)", email: null });
  expect(run<User>("get_profile").name).toBe("Asha");
});

test("a deleted group does not come back, even when deleted offline", async () => {
  const code = await shareGroup(trip.id, null);
  await settle();
  expect(server.groupsOf("asha")).toEqual([code]);
  server.goOffline();
  groupDeleted(trip.id, () => run("delete_group", { id: trip.id }));
  await settle();
  server.offline = false;
  await settle();
  expect(server.groupsOf("asha")).toEqual([]);
  expect(await welcomeBack({ id: "asha", name: null, email: null })).toBe(0);
});

test("after leaving, changes no longer go out", async () => {
  const code = await shareGroup(trip.id, null);
  await settle();
  const before = server.recordsOf(code).length;
  stopSharing(trip.id);
  run("add_expense", cost(trip.id, "u_self", 5_000, trip.member_ids));
  await settle();
  expect(server.recordsOf(code)).toHaveLength(before);
  expect(run<GroupDetail>("get_group_detail", { id: trip.id }).expenses).toHaveLength(1);
});

test("both apps find the code in an invitation from the website", async () => {
  const code = await shareGroup(trip.id, null);
  const message = inviteMessage("Goa 2026 trip", code, "https://splitwiser.example");
  expect(codeIn(message)).toBe(code);
  expect(new Phone(server, "Rohan").run<{ code: string }>("find_share_code", { text: message }).code).toBe(code);
  expect(codeIn(message.split("#")[1]!)).toBe(code);
});
