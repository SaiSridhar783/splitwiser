import { addDueBills, run } from "./engine.ts";
import { parseAmount, parsePercent, plainAmount, today } from "./format.ts";
import type {
  Bootstrap, Category, Expense, Frequency, GroupDetail, Payer, QuickAddDraft, Receipt, ReceiptBreakdown, Share, SplitInput,
  SplitMode, SplitPreview, User,
} from "./types.ts";

export const ME = "u_self";

export interface Line { key: string; name: string; quantity: string; amount: string; people: string[] }

type Texts = Record<string, string>;

/** An expense while it is being written. Amounts are what was typed, by person where there are several. */
export interface Draft {
  id: string | null;
  group: string | null;
  people: string[];
  description: string;
  amount: string;
  currency: string;
  category: Category;
  /** Once you pick a category yourself, typing no longer changes it. */
  categoryChosen: boolean;
  date: string;
  notes: string;
  receipt: string | null;
  severalPaid: boolean;
  payer: string;
  paid: Texts;
  mode: SplitMode;
  sharing: string[];
  exact: Texts;
  percent: Texts;
  weights: Texts;
  adjustments: Texts;
  lines: Line[];
  tax: string;
  tip: string;
  discount: string;
  repeats: Frequency | null;
  until: string | null;
  notice: string | null;
}

export const newLine = (people: string[]): Line => ({ key: crypto.randomUUID(), name: "", quantity: "1", amount: "", people });

export const membersOf = (group: string): User[] => run<GroupDetail>("get_group_detail", { id: group }).members;

/** Fills in the form from where it was opened: a group, a friend, a quick line, or another expense. */
export function startDraft(query: URLSearchParams, expenseId: string | null): Draft {
  const boot = run<Bootstrap>("get_bootstrap");
  const source = expenseId ?? query.get("again");
  if (source) return fromExpense(run<Expense>("get_expense", { id: source }), expenseId !== null);

  const quick = query.get("quick");
  const parsed = quick ? run<QuickAddDraft>("parse_quick_add", { text: quick, today_date: today() }) : null;
  const group = query.get("group") ?? parsed?.group_id ?? null;
  const details = boot.groups.find((summary) => summary.group.id === group)?.group;
  const friend = query.get("friend");
  const people = group
    ? membersOf(group).map((member) => member.id)
    : [...new Set([ME, ...(friend ? [friend] : parsed?.participant_ids ?? [])])];
  const sharing = parsed?.participant_ids ?? people;
  const everyone = people.every((person) => sharing.includes(person)) && people.length === sharing.length;
  const currency = parsed?.currency ?? details?.default_currency ?? boot.settings.default_currency;
  return {
    id: null,
    group,
    people,
    description: parsed?.description ?? "",
    amount: parsed?.amount_minor ? plainAmount(parsed.amount_minor, currency) : "",
    currency,
    category: parsed?.category ?? "general",
    categoryChosen: false,
    date: parsed?.date ?? today(),
    notes: "",
    receipt: null,
    severalPaid: false,
    payer: parsed?.payer_id ?? ME,
    paid: {},
    // Naming only some of a group means "split between these", which is an equal split.
    mode: everyone ? details?.default_split_mode ?? "equal" : "equal",
    sharing,
    exact: {},
    percent: {},
    weights: Object.fromEntries(people.map((person) => [person, "1"])),
    adjustments: {},
    lines: [newLine(people)],
    tax: "",
    tip: "",
    discount: "",
    repeats: query.has("recurring") ? "monthly" : null,
    until: null,
    notice: parsed?.unmatched_names.length
      ? `${parsed.unmatched_names.join(" and ")} could not be matched to ${group ? "someone in this group" : "a friend"}. Check who is included.`
      : null,
  };
}

/** A copy starts from the same details, but saves as a new expense dated today. */
function fromExpense(expense: Expense, editing: boolean): Draft {
  const { currency, shares, payers, itemized } = expense;
  const plain = (minor: number | null) => plainAmount(minor ?? 0, currency);
  const optional = (minor?: number) => (minor ? plain(minor) : "");
  const texts = (mode: SplitMode, text: (share: Share) => string): Texts =>
    expense.split_mode === mode ? Object.fromEntries(shares.map((share) => [share.user_id, text(share)])) : {};
  const involved = [...payers, ...shares].map((entry) => entry.user_id);
  const people = [...new Set([...(expense.group_id ? membersOf(expense.group_id).map((member) => member.id) : [ME]), ...involved])];
  return {
    id: editing ? expense.id : null,
    group: expense.group_id,
    people,
    description: expense.description,
    amount: plain(expense.total_minor),
    currency,
    category: expense.category,
    categoryChosen: true,
    date: editing ? expense.date : today(),
    notes: expense.notes,
    receipt: editing ? expense.receipt_uri : null,
    severalPaid: payers.length > 1,
    payer: payers[0]?.user_id ?? ME,
    paid: Object.fromEntries(payers.map((payer) => [payer.user_id, plain(payer.paid_minor)])),
    mode: expense.split_mode,
    sharing: expense.split_mode === "equal" ? shares.map((share) => share.user_id) : people,
    exact: texts("exact", (share) => plain(share.owed_minor)),
    percent: texts("percent", (share) => String((share.percent_bp ?? 0) / 100)),
    weights: {
      ...Object.fromEntries(expense.split_mode === "shares" ? [] : people.map((person) => [person, "1"])),
      ...texts("shares", (share) => String(share.weight ?? 1)),
    },
    adjustments: texts("adjustment", (share) => plain(share.adjustment_minor)),
    lines: itemized?.items.map((item) => ({
      key: crypto.randomUUID(), name: item.name, quantity: String(item.quantity), amount: plain(item.amount_minor),
      people: item.assigned_user_ids,
    })) ?? [newLine(people)],
    tax: optional(itemized?.tax_minor),
    tip: optional(itemized?.tip_minor),
    discount: optional(itemized?.discount_minor),
    repeats: null,
    until: null,
    notice: null,
  };
}

export function chooseGroup(draft: Draft, group: string | null): Draft {
  if (group === draft.group) return draft;
  const people = group ? membersOf(group).map((member) => member.id) : [ME];
  const details = run<Bootstrap>("get_bootstrap").groups.find((summary) => summary.group.id === group)?.group;
  return {
    ...draft,
    group,
    people,
    currency: !draft.id && details ? details.default_currency : draft.currency,
    payer: people.includes(draft.payer) ? draft.payer : ME,
    sharing: people,
    weights: Object.fromEntries(people.map((person) => [person, draft.weights[person] ?? "1"])),
    lines: draft.lines.map((line) => {
      const kept = line.people.filter((person) => people.includes(person));
      return { ...line, people: kept.length ? kept : people };
    }),
  };
}

export const toggle = (list: string[], item: string) =>
  list.includes(item) ? list.filter((other) => other !== item) : [...list, item];

/** Brings a friend in, or leaves them out again. Only for expenses outside a group. */
export function togglePerson(draft: Draft, person: string): Draft {
  const leaving = draft.people.includes(person);
  const change = (list: string[]) => (leaving ? list.filter((other) => other !== person) : [...new Set([...list, person])]);
  return {
    ...draft,
    people: change(draft.people),
    payer: leaving && draft.payer === person ? ME : draft.payer,
    sharing: change(draft.sharing),
    weights: { ...draft.weights, [person]: "1" },
    lines: draft.lines.map((line) => ({ ...line, people: change(line.people) })),
  };
}

/** What the engine needs in order to save, or the reason it cannot yet. */
export interface Resolved { total: number; payers: Payer[]; split: SplitInput; shares: Share[] }

export function resolve(draft: Draft): Resolved {
  let total: number;
  let split: SplitInput;
  if (draft.mode === "itemized") {
    const receipt = readReceipt(draft);
    total = run<ReceiptBreakdown>("preview_itemized", receipt).total_minor;
    split = { mode: "itemized", receipt };
  } else {
    total = parseAmount(draft.amount, draft.currency) ?? 0;
    if (total <= 0) throw new Error("Enter an amount above 0.");
    split = readSplit(draft);
  }
  const payers = readPayers(draft, total);
  const { shares } = run<SplitPreview>("preview_split", {
    total_minor: total, currency: draft.currency, payers, split_input: split,
  });
  return { total, payers, split, shares };
}

function readPayers(draft: Draft, total: number): Payer[] {
  if (!draft.severalPaid) return [{ user_id: draft.payer, paid_minor: total }];
  const payers = draft.people
    .map((user_id) => ({ user_id, paid_minor: parseAmount(draft.paid[user_id] ?? "", draft.currency) ?? 0 }))
    .filter((payer) => payer.paid_minor > 0);
  if (payers.length === 0) throw new Error("Enter at least one payer amount.");
  return payers;
}

const INCOMPLETE = "Complete split inputs for at least one participant.";

function readSplit(draft: Draft): SplitInput {
  const { people, currency } = draft;
  /** Each person's number, leaving out blanks and zeros. A text that is not a number stops everything. */
  const read = (texts: Texts, parse: (text: string) => number | null) => {
    const entries = people.flatMap((user_id) => {
      const text = texts[user_id]?.trim();
      if (!text) return [];
      const value = parse(text);
      if (value === null) throw new Error("Please complete valid split details.");
      return value === 0 ? [] : [{ user_id, value }];
    });
    if (entries.length === 0) throw new Error(INCOMPLETE);
    return entries;
  };
  const amount = (text: string) => parseAmount(text, currency);
  switch (draft.mode) {
    case "exact":
      return { mode: "exact", items: read(draft.exact, amount).map(({ user_id, value }) => ({ user_id, amount_minor: value })) };
    case "percent":
      return { mode: "percent", items: read(draft.percent, parsePercent).map(({ user_id, value }) => ({ user_id, percent_bp: value })) };
    case "shares":
      return { mode: "shares", items: read(draft.weights, wholeNumber).map(({ user_id, value }) => ({ user_id, weight: value })) };
    case "adjustment":
      return {
        mode: "adjustment",
        items: people.map((user_id) => {
          const text = draft.adjustments[user_id]?.trim();
          const adjustment_minor = text ? amount(text) : 0;
          if (adjustment_minor === null) throw new Error("Please complete valid split details.");
          return { user_id, adjustment_minor };
        }),
      };
    default: {
      const participant_ids = people.filter((person) => draft.sharing.includes(person));
      if (participant_ids.length === 0) throw new Error(INCOMPLETE);
      return { mode: "equal", participant_ids };
    }
  }
}

const wholeNumber = (text: string) => (/^\d+$/.test(text) ? Number(text) : null);

function readReceipt(draft: Draft): Receipt {
  const items = draft.lines.flatMap((line) => {
    const amount_minor = parseAmount(line.amount, draft.currency) ?? 0;
    const assigned_user_ids = draft.people.filter((person) => line.people.includes(person));
    if (!line.name.trim() || amount_minor <= 0 || assigned_user_ids.length === 0) return [];
    return [{ name: line.name.trim(), amount_minor, quantity: Math.max(1, wholeNumber(line.quantity.trim()) ?? 1), assigned_user_ids }];
  });
  if (items.length === 0) throw new Error("Add at least one line item with an amount and assigned member.");
  const extra = (text: string, name: string) => {
    if (!text.trim()) return 0;
    const minor = parseAmount(text, draft.currency);
    if (minor === null) throw new Error(`The ${name} is not a number.`);
    return minor;
  };
  return {
    items, tax_minor: extra(draft.tax, "tax"), tip_minor: extra(draft.tip, "tip"), discount_minor: extra(draft.discount, "discount"),
  };
}

/** Saves the expense, or sets up the recurring bill. Returns the expense to show, if there is one. */
export function saveDraft(draft: Draft): string | null {
  const description = draft.description.trim();
  if (!description) throw new Error("Say what this was for.");
  const { total, payers, split } = resolve(draft);
  const details = {
    group_id: draft.group, description, total_minor: total, currency: draft.currency, category: draft.category,
    notes: draft.notes.trim(), payers, split_input: split,
  };
  if (draft.id) return run<Expense>("update_expense", { ...details, id: draft.id, date: draft.date, receipt_uri: draft.receipt }).id;
  if (!draft.repeats) return run<Expense>("add_expense", { ...details, date: draft.date, receipt_uri: draft.receipt }).id;
  run("create_recurring", { ...details, frequency: draft.repeats, start_date: draft.date, end_date: draft.until });
  addDueBills();
  return null;
}
