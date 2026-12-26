import { beforeEach, expect, test } from "bun:test";
import { chooseGroup, type Draft, resolve, saveDraft, startDraft, togglePerson } from "../src/draft.ts";
import { run } from "../src/engine.ts";
import { addDays, today } from "../src/format.ts";
import type { Expense, Group, RecurringRule, User } from "../src/types.ts";
import { freshEngine } from "./browser.ts";

const ME = "u_self";
let asha: string;
let rohan: string;
beforeEach(async () => {
  await freshEngine();
  asha = run<User>("add_friend", { name: "Asha" }).id;
  rohan = run<User>("add_friend", { name: "Rohan" }).id;
});

const draft = (query = "", changes: Partial<Draft> = {}): Draft => ({ ...startDraft(new URLSearchParams(query), null), ...changes });
const withAsha = (changes: Partial<Draft>) => togglePerson(draft("", { amount: "100", description: "Lunch", ...changes }), asha);
const shares = (value: Draft) => Object.fromEntries(resolve(value).shares.map((share) => [share.user_id, share.owed_minor]));

test("a new expense starts with just you, in rupees, today", () => {
  expect(draft()).toMatchObject({ people: [ME], currency: "INR", date: today(), payer: ME, mode: "equal" });
  expect(draft(`friend=${asha}`).people).toEqual([ME, asha]);
});

test("each way of splitting reaches the engine", () => {
  const half = withAsha({});
  expect(shares(half)).toEqual({ [ME]: 5000, [asha]: 5000 });
  expect(shares({ ...half, sharing: [asha] })).toEqual({ [asha]: 10000 });
  expect(shares({ ...half, mode: "exact", exact: { [ME]: "30", [asha]: "70" } })).toEqual({ [ME]: 3000, [asha]: 7000 });
  expect(shares({ ...half, mode: "percent", percent: { [ME]: "25", [asha]: "75%" } })).toEqual({ [ME]: 2500, [asha]: 7500 });
  expect(shares({ ...half, mode: "shares", weights: { [ME]: "1", [asha]: "3" } })).toEqual({ [ME]: 2500, [asha]: 7500 });
  expect(shares({ ...half, mode: "adjustment", adjustments: { [asha]: "10" } })).toEqual({ [ME]: 4500, [asha]: 5500 });
});

test("items decide the total", () => {
  const value = withAsha({ mode: "itemized", tip: "10" });
  const [line] = value.lines;
  const items = resolve({
    ...value,
    lines: [{ ...line!, name: "Pizza", amount: "60", people: [ME, asha] }, { ...line!, key: "2", name: "Wine", amount: "40", people: [asha] }],
  });
  expect(items.total).toBe(11_000);
  expect(items.shares.find((share) => share.user_id === asha)?.owed_minor).toBe(7_700);
});

test("what is missing is said in words", () => {
  expect(() => resolve(draft("", { amount: "0" }))).toThrow("above 0");
  expect(() => resolve(withAsha({ sharing: [], mode: "exact" }))).toThrow("Say how much each person pays");
  expect(() => resolve({ ...withAsha({}), mode: "percent", percent: { [ME]: "half" } })).toThrow("not a number");
  expect(() => resolve({ ...withAsha({}), severalPaid: true })).toThrow("Enter who paid how much");
  expect(() => saveDraft(draft("", { amount: "5", description: " " }))).toThrow("Say what this was for");
});

test("saving, editing and adding again", () => {
  const id = saveDraft({ ...withAsha({ notes: " window seat " }), date: addDays(today(), -3) })!;
  const editing = startDraft(new URLSearchParams(), id);
  expect(editing).toMatchObject({ id, amount: "100.00", notes: "window seat", people: [ME, asha], date: addDays(today(), -3) });
  expect(saveDraft({ ...editing, amount: "80" })).toBe(id);
  expect(run<Expense>("get_expense", { id }).total_minor).toBe(8_000);
  expect(startDraft(new URLSearchParams(`again=${id}`), null)).toMatchObject({ id: null, description: "Lunch", date: today() });
});

test("choosing a group brings its people, currency and usual split", () => {
  const trip = run<Group>("create_group", {
    name: "Goa", group_type: "trip", member_ids: [asha, rohan], default_currency: "USD", default_split_mode: "shares",
  });
  const chosen = chooseGroup(draft(), trip.id);
  expect(chosen.currency).toBe("USD");
  expect([...chosen.people].sort()).toEqual([ME, asha, rohan].sort());
  expect(draft(`group=${trip.id}`).mode).toBe("shares");
  expect(chooseGroup(chosen, null).people).toEqual([ME]);
});

test("a quick line fills in the form and says who it could not place", () => {
  expect(draft(new URLSearchParams({ quick: "Dinner 1200 with Asha yesterday" }).toString())).toMatchObject({
    description: "Dinner", amount: "1200.00", category: "dining", people: [ME, asha], date: addDays(today(), -1), notice: null,
  });
  expect(draft("quick=Taxi 300 with Zoe").notice).toContain("Zoe could not be matched to a friend");
});

test("a bill that repeats adds its first expense straight away", () => {
  expect(saveDraft(withAsha({ repeats: "monthly" }))).toBeNull();
  expect(run<RecurringRule[]>("list_recurring")).toHaveLength(1);
  expect(run<Expense[]>("list_expenses", {})).toHaveLength(1);
});
