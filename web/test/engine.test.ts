import { beforeEach, expect, test } from "bun:test";
import { EngineError, run, savedState, version } from "../src/engine.ts";
import type { Bootstrap, Expense, User } from "../src/types.ts";
import { freshEngine } from "./browser.ts";

beforeEach(freshEngine);

const dinner = (friend: string) => ({
  description: "Dinner", total_minor: 10001, currency: "INR", category: "dining", date: "2026-12-26",
  payers: [{ user_id: "u_self", paid_minor: 10001 }],
  split_input: { mode: "equal", participant_ids: ["u_self", friend] },
});

test("a new browser starts empty, in rupees", () => {
  const start = run<Bootstrap>("get_bootstrap");
  expect(start.settings.default_currency).toBe("INR");
  expect(start.friends).toEqual([]);
});

test("changes are saved, and reading saves nothing", () => {
  const before = version.value;
  run("get_bootstrap");
  expect(version.value).toBe(before);

  const asha = run<User>("add_friend", { name: "Asha" });
  const expense = run<Expense>("add_expense", dinner(asha.id));
  expect(expense.shares.map((share) => share.owed_minor).sort()).toEqual([5000, 5001]);
  expect(version.value).toBe(before + 2);
  expect(savedState()).toContain("Dinner");
});

test("another tab's changes are picked up before this one writes", () => {
  run("add_friend", { name: "Asha" });
  const state = JSON.parse(savedState()!);
  state.users[1].name = "Asha Rao";
  localStorage.setItem("splitwiser.state", JSON.stringify(state));
  localStorage.setItem("splitwiser.stamp", "other tab");

  run("add_friend", { name: "Rohan" });
  expect(run<Bootstrap>("get_bootstrap").friends.map((friend) => friend.user.name).sort()).toEqual(["Asha Rao", "Rohan"]);
});

test("a full browser changes nothing and says so", () => {
  run("add_friend", { name: "Asha" });
  const setItem = localStorage.setItem;
  localStorage.setItem = () => {
    throw new Error("QuotaExceededError");
  };
  expect(() => run("add_friend", { name: "Rohan" })).toThrow("no room left");
  localStorage.setItem = setItem;
  expect(run<Bootstrap>("get_bootstrap").friends).toHaveLength(1);
});

test("mistakes come back as messages for the user", () => {
  try {
    run("add_friend", { name: "  " });
    expect.unreachable();
  } catch (error) {
    expect(error).toBeInstanceOf(EngineError);
    expect((error as EngineError).code).toBe("invalid_input");
  }
});
