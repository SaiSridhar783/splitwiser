import { expect, test } from "bun:test";
import {
  addMonths, dueIn, friendlyDate, initials, money, monthTitle, parseAmount, parsePercent, plainAmount,
} from "../src/format.ts";

test("amounts read the same as in the Android app", () => {
  expect(money(125000, "USD")).toBe("$1,250.00");
  expect(money(-10000000, "INR")).toBe("-₹100,000.00");
  expect(money(-450, "INR", { absolute: true })).toBe("₹4.50");
  expect(money(4500, "JPY")).toBe("¥4,500");
  expect(money(1250, "KWD")).toBe("KD 1.250");
  expect(money(5, "USD")).toBe("$0.05");
  expect(plainAmount(-5, "INR")).toBe("-0.05");
});

test("typed amounts are exact", () => {
  expect(parseAmount("1,234.5", "USD")).toBe(123450);
  expect(parseAmount("1.005", "USD")).toBe(101);
  expect(parseAmount(".5", "INR")).toBe(50);
  expect(parseAmount("12.", "INR")).toBe(1200);
  expect(parseAmount("99.5", "JPY")).toBe(100);
  expect(parseAmount("-3", "INR")).toBe(-300);
  for (const bad of ["", ".", "-", "abc", "1.2.3", "99999999999999999"]) expect(parseAmount(bad, "INR")).toBeNull();
  expect(parsePercent("33.33%")).toBe(3333);
});

test("dates are described in words", () => {
  expect(friendlyDate("2026-12-25", "2026-12-26")).toBe("Yesterday");
  expect(friendlyDate("2026-12-01", "2026-12-26")).toBe("1 Dec");
  expect(friendlyDate("2027-01-15", "2026-12-26")).toBe("15 Jan 2027");
  expect(dueIn("2027-01-01", "2026-12-26")).toBe("In 6 days");
  expect(dueIn("2026-12-23", "2026-12-26")).toBe("3 days overdue");
  expect(monthTitle("2026-12")).toBe("December 2026");
  expect(addMonths("2026-08-31", 6)).toBe("2027-02-28");
});

test("initials", () => {
  expect(initials("Asha Rao Mehta")).toBe("AM");
  expect(initials("  you ")).toBe("Y");
  expect(initials("")).toBe("?");
});
