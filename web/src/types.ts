/** The engine's data shapes. They are described in rust-core/CONTRACT.md. Amounts are in minor units. */

export type GroupType = "trip" | "home" | "couple" | "other";
export type SplitMode = "equal" | "exact" | "percent" | "shares" | "adjustment" | "itemized";
export type Category =
  | "general" | "groceries" | "dining" | "rent" | "utilities" | "internet" | "transportation" | "fuel" | "flight"
  | "hotel" | "entertainment" | "movies" | "shopping" | "healthcare" | "insurance" | "gifts" | "subscriptions"
  | "education";
export type PaymentMethod = "cash" | "upi" | "venmo" | "paypal" | "bank_transfer" | "card" | "other";
export type Frequency = "daily" | "weekly" | "biweekly" | "monthly" | "yearly";
export type ThemeMode = "system" | "light" | "dark";

export interface User {
  id: string;
  name: string;
  email: string | null;
  phone: string | null;
  upi_id: string | null;
  avatar_color: string;
  is_current_user: boolean;
}

export interface Settings {
  default_currency: string;
  theme_mode: ThemeMode;
  /** Show balances in several currencies as one amount in the main one. */
  single_currency: boolean;
}

export interface CurrencyInfo { code: string; name: string; symbol: string; minor_units: number }
/** `approximate` when it was worked out with exchange rates. */
export interface CurrencyAmount { currency: string; amount_minor: number; approximate?: boolean }
/** What one unit of a currency is worth in the main one. */
export interface ExchangeRate { currency: string; name: string; worth: number }

export interface Group {
  id: string;
  name: string;
  group_type: GroupType;
  member_ids: string[];
  simplify_debts: boolean;
  default_split_mode: SplitMode;
  default_currency: string;
  is_archived: boolean;
}

export interface Payer { user_id: string; paid_minor: number }
export interface Share {
  user_id: string;
  owed_minor: number;
  percent_bp: number | null;
  weight: number | null;
  adjustment_minor: number | null;
}

export interface ReceiptLine { name: string; amount_minor: number; quantity: number; assigned_user_ids: string[] }
export interface Receipt { items: ReceiptLine[]; tax_minor: number; tip_minor: number; discount_minor: number }

export type SplitInput =
  | { mode: "equal"; participant_ids: string[] }
  | { mode: "exact"; items: { user_id: string; amount_minor: number }[] }
  | { mode: "percent"; items: { user_id: string; percent_bp: number }[] }
  | { mode: "shares"; items: { user_id: string; weight: number }[] }
  | { mode: "adjustment"; items: { user_id: string; adjustment_minor: number }[] }
  | { mode: "itemized"; receipt: Receipt };

export interface Comment { id: string; author_id: string; body: string; created_at: string }

export interface Expense {
  id: string;
  group_id: string | null;
  description: string;
  total_minor: number;
  currency: string;
  category: Category;
  date: string;
  notes: string;
  receipt_uri: string | null;
  payers: Payer[];
  split_mode: SplitMode;
  shares: Share[];
  itemized: Receipt | null;
  comments: Comment[];
  recurring_rule_id: string | null;
  created_at: string;
  is_deleted: boolean;
}

export interface Settlement {
  id: string;
  group_id: string | null;
  from_user_id: string;
  to_user_id: string;
  amount_minor: number;
  currency: string;
  payment_method: PaymentMethod;
  date: string;
  note: string;
  created_at: string;
  is_deleted: boolean;
}

export interface RecurringRule {
  id: string;
  group_id: string | null;
  description: string;
  total_minor: number;
  currency: string;
  category: Category;
  frequency: Frequency;
  next_due_date: string;
  end_date: string | null;
  active: boolean;
}

export interface DebtEdge extends CurrencyAmount { from_user_id: string; to_user_id: string }
export interface MemberBalance {
  user_id: string;
  currency: string;
  net_minor: number;
  paid_minor: number;
  owed_minor: number;
  approximate?: boolean;
}

export interface FriendSummary {
  user: User;
  /** The real amounts, for settling. */
  balances_by_currency: CurrencyAmount[];
  /** The same, or one amount in the main currency if that is what the person wants to see. */
  shown_balances: CurrencyAmount[];
  converted_net_minor: number;
  display_currency: string;
  shared_group_count: number;
}

export interface FriendDetail extends FriendSummary {
  shared_groups: GroupSummary[];
  direct_expenses: Expense[];
  shared_expenses: Expense[];
  settlements: Settlement[];
}

export interface GroupSummary {
  group: Group;
  member_count: number;
  total_spent_by_currency: CurrencyAmount[];
  your_balances_by_currency: CurrencyAmount[];
  your_converted_net_minor: number;
  display_currency: string;
  expense_count: number;
  /** Who owes you and whom you owe here, largest first. */
  your_debts: DebtEdge[];
}

/** One currency of a group, over a month or since the start. */
export interface GroupTotals {
  currency: string;
  approximate: boolean;
  spent_minor: number;
  you_paid_minor: number;
  your_share_minor: number;
  payments_made_minor: number;
  payments_received_minor: number;
  balance_change_minor: number;
  members: { user_id: string; paid_minor: number; share_minor: number }[];
}

export interface GroupDetail {
  group: Group;
  members: User[];
  member_balances: MemberBalance[];
  total_spent_by_currency: CurrencyAmount[];
  converted_total_minor: number;
  display_currency: string;
  raw_debts: DebtEdge[];
  simplified_debts: DebtEdge[];
  active_debts: DebtEdge[];
  /** See {@link FriendSummary.shown_balances}. */
  shown_debts: DebtEdge[];
  expenses: Expense[];
  settlements: Settlement[];
}

export interface Balances {
  display_currency: string;
  total_you_are_owed_minor: number;
  total_you_owe_minor: number;
  net_converted_minor: number;
  by_currency: CurrencyAmount[];
}

export interface Bootstrap {
  current_user: User;
  settings: Settings;
  currencies: CurrencyInfo[];
  friends: FriendSummary[];
  groups: GroupSummary[];
  balances: Balances;
}

export interface Activity {
  id: string;
  activity_type: string;
  timestamp: string;
  group_id: string | null;
  expense_id: string | null;
  settlement_id: string | null;
  summary: string;
  currency: string | null;
  user_net_impact_minor: number | null;
}

export interface Insights {
  currency: string;
  monthly_trend: { month: string; total_spent_minor: number; your_share_minor: number; you_paid_minor: number }[];
  category_breakdown: { category: Category; total_minor: number; your_share_minor: number; expense_count: number }[];
  member_totals: { user_id: string; name: string; paid_minor: number; owed_minor: number; net_minor: number }[];
  group_totals: { group_id: string | null; name: string; total_minor: number; your_share_minor: number; expense_count: number }[];
  total_spent_minor: number;
  your_total_share_minor: number;
  your_total_paid_minor: number;
  expense_count: number;
}

export interface SplitPreview { total_minor: number; shares: Share[] }
export interface ReceiptBreakdown { subtotal_minor: number; total_minor: number }
export interface Budget { id: string; category: Category | null; amount_minor: number; currency: string }
export interface BudgetStatus { budget: Budget; month: string; spent_minor: number; remaining_minor: number; used_bp: number }

export interface QuickAddDraft {
  description: string;
  amount_minor: number | null;
  currency: string;
  category: Category;
  date: string;
  group_id: string | null;
  participant_ids: string[];
  payer_id: string;
  unmatched_names: string[];
}

export interface ExportFile { filename: string; mime_type: string; content: string }

export interface SharedRecord {
  id: string;
  kind: "group" | "member" | "expense" | "settlement" | "person" | "rule" | "budget" | "profile";
  version: number;
  by: string;
  body: string;
}
export interface SharedGroupInfo {
  group_id: string;
  code: string;
  self_member_id: string;
  cursor_ms: number;
  joined_count: number;
  /** The server knows this group, and that you are in it. */
  online: boolean;
  /** How much of the group this version cannot read, so that its balances may be off. */
  unread_count: number;
}
export interface SharedGroupPreview {
  group_id: string;
  name: string;
  members: { id: string; name: string; avatar_color: string; joined: boolean }[];
  already_joined: boolean;
  suggested_member_id: string | null;
}
