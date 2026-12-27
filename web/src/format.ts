import type { CurrencyAmount, CurrencyInfo, User } from "./types.ts";

// Money

const ZERO_DECIMALS = "JPY KRW VND CLP ISK UGX RWF PYG XAF XOF XPF GNF KMF".split(" ");
const THREE_DECIMALS = "BHD IQD JOD KWD LYD OMR TND".split(" ");
const SYMBOLS: Record<string, string> = {
  USD: "$", EUR: "€", GBP: "£", INR: "₹", JPY: "¥", CNY: "¥", CAD: "CA$", AUD: "A$", NZD: "NZ$", CHF: "CHF ",
  SGD: "S$", HKD: "HK$", KRW: "₩", BRL: "R$", MXN: "MX$", ZAR: "R", AED: "AED ", SAR: "SAR ", THB: "฿", PHP: "₱",
  IDR: "Rp ", MYR: "RM ", VND: "₫", PLN: "zł ", SEK: "kr ", NOK: "kr ", DKK: "kr ", TRY: "₺", RUB: "₽", BHD: "BD ",
  KWD: "KD ", OMR: "OMR ",
};

export const digitsOf = (currency: string) =>
  ZERO_DECIMALS.includes(currency) ? 0 : THREE_DECIMALS.includes(currency) ? 3 : 2;

export const symbolOf = (currency: string) => SYMBOLS[currency] ?? `${currency} `;

/** 1250 USD is "12.50". */
export function plainAmount(minor: number, currency: string): string {
  const digits = digitsOf(currency);
  const text = Math.abs(minor).toString().padStart(digits + 1, "0");
  const number = digits === 0 ? text : `${text.slice(0, -digits)}.${text.slice(-digits)}`;
  return minor < 0 ? `-${number}` : number;
}

/** 125000 USD is "$1,250.00". */
export function money(minor: number, currency: string, { absolute = false } = {}): string {
  const [whole = "", fraction] = plainAmount(Math.abs(minor), currency).split(".");
  const grouped = whole.replace(/\B(?=(\d{3})+$)/g, ",");
  const sign = minor < 0 && !absolute ? "-" : "";
  return sign + symbolOf(currency) + grouped + (fraction ? `.${fraction}` : "");
}

/** Without a sign, and with ≈ when exchange rates come into it. */
export const shown = ({ currency, amount_minor, approximate }: CurrencyAmount) =>
  (approximate ? "≈ " : "") + money(amount_minor, currency, { absolute: true });

/** Reads what someone typed as minor units. Null when it is not a number. */
export function parseAmount(text: string, currency: string): number | null {
  return parseDecimal(text, digitsOf(currency));
}

/** "12.5" is 1250 basis points. */
export const parsePercent = (text: string) => parseDecimal(text.replace("%", ""), 2);

function parseDecimal(text: string, digits: number): number | null {
  const match = /^([+-]?)(\d*)\.?(\d*)$/.exec(text.trim().replaceAll(",", ""));
  if (!match || !(match[2] || match[3])) return null;
  const fraction = match[3]!.padEnd(digits + 1, "0");
  // Built from the digits themselves: 1.005 * 100 is not 100.5 in floating point.
  const minor = Number(match[2]! + fraction.slice(0, digits)) + (fraction[digits]! >= "5" ? 1 : 0);
  if (!Number.isSafeInteger(minor)) return null;
  return match[1] === "-" && minor !== 0 ? -minor : minor;
}

export function currencyLabel(code: string): string {
  const symbol = symbolOf(code).trim();
  return symbol === code ? code : `${symbol} ${code}`;
}

/** The engine's currencies, with `first` moved to the front. */
export const currencyCodes = (currencies: CurrencyInfo[], first: string) => [
  ...new Set([first, ...currencies.map((currency) => currency.code)]),
];

// Dates. "2026-12-26" everywhere, in the user's own time zone.

const MONTHS = "January February March April May June July August September October November December".split(" ");

const iso = (date: Date) =>
  [date.getFullYear(), date.getMonth() + 1, date.getDate()].map((part) => String(part).padStart(2, "0")).join("-");

export const today = () => iso(new Date());

export function addDays(day: string, days: number): string {
  const [year, month, date] = parts(day);
  return iso(new Date(year, month - 1, date + days));
}

/** The same day some months on, or the last day of a shorter month. */
export function addMonths(day: string, months: number): string {
  const [year, month, date] = parts(day);
  const lastDay = new Date(year, month - 1 + months + 1, 0).getDate();
  return iso(new Date(year, month - 1 + months, Math.min(date, lastDay)));
}

function parts(day: string): [number, number, number] {
  const [year = 0, month = 1, date = 1] = day.split("-").map(Number);
  return [year, month, date];
}

/** "Today", "Yesterday", "24 Dec", or "24 Dec 2025" for another year. */
export function friendlyDate(day: string, now = today()): string {
  if (day === now) return "Today";
  if (day === addDays(now, -1)) return "Yesterday";
  if (day === addDays(now, 1)) return "Tomorrow";
  const [year, month, date] = parts(day);
  const short = `${date} ${MONTHS[month - 1]!.slice(0, 3)}`;
  return year === parts(now)[0] ? short : `${short} ${year}`;
}

/** "Due today", "In 5 days", "3 days overdue". */
export function dueIn(day: string, now = today()): string {
  const at = (value: string) => {
    const [year, month, date] = parts(value);
    return Date.UTC(year, month - 1, date) / 86_400_000;
  };
  const days = at(day) - at(now);
  if (days === 0) return "Due today";
  if (days === 1) return "Tomorrow";
  if (days === -1) return "1 day overdue";
  if (days < 0) return `${-days} days overdue`;
  return days <= 14 ? `In ${days} days` : friendlyDate(day, now);
}

/** "December 2026", from any date or "2026-12". */
export const monthTitle = (day: string) => `${MONTHS[parts(day)[1] - 1]} ${parts(day)[0]}`;
export const shortMonth = (month: string) => MONTHS[parts(month)[1] - 1]!.slice(0, 3);

/** The local day a UTC timestamp falls on. */
export const dayOf = (timestamp: string) => iso(new Date(timestamp));

// People

export type People = Map<string, User>;

export const nameOf = (id: string, me: string, people: People) => (id === me ? "You" : people.get(id)?.name ?? "Someone");
export const firstName = (name: string) => name.split(" ")[0]!;

export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  return (words.length === 1 ? words[0]![0]! : words[0]![0]! + words.at(-1)![0]!).toUpperCase();
}

/** Keeps the order the items came in. */
export function groupBy<T>(items: T[], keyOf: (item: T) => string): [string, T[]][] {
  const groups = new Map<string, T[]>();
  for (const item of items) groups.set(keyOf(item), [...(groups.get(keyOf(item)) ?? []), item]);
  return [...groups];
}

export const peopleCount = (count: number) => (count === 1 ? "Just you" : `${count} people`);
export const joined = (...parts: (string | null | undefined | false)[]) => parts.filter(Boolean).join(" · ");
