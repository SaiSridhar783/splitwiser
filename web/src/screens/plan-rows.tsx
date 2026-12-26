import type { ComponentChildren } from "preact";
import { dueIn, joined, money } from "../format.ts";
import { categories } from "../icons.tsx";
import type { BudgetStatus, Category, Frequency, RecurringRule } from "../types.ts";
import { Meter, Row, Tile } from "../ui.tsx";
import { tileOf } from "./expense-row.tsx";

export const frequencies: Record<Frequency, string> = {
  daily: "Daily",
  weekly: "Weekly",
  biweekly: "Every 2 weeks",
  monthly: "Monthly",
  yearly: "Yearly",
};

export const budgetName = (category: Category | null) => (category ? categories[category].label : "All spending");

const NEARLY_USED_BP = 8_000;
const FULLY_USED_BP = 10_000;

/** How much of a budget is gone. The wording carries the state; the colour only reinforces it. */
export function BudgetRow({ status, subtitle, onClick }: { status: BudgetStatus; subtitle?: string; onClick: () => void }) {
  const { budget, used_bp: used } = status;
  const over = used > FULLY_USED_BP;
  const left = money(status.remaining_minor, budget.currency, { absolute: true });
  return (
    <button type="button" class="row budget" onClick={onClick}>
      {budget.category ? <Tile {...tileOf(budget.category)} /> : <Tile icon="pie_chart" />}
      <span class="row-text">
        <span class="row-title">{budgetName(budget.category)}</span>
        <span class="row-subtitle">{subtitle ?? `${Math.floor(used / 100)}% used`}</span>
      </span>
      <span class="balance">
        <span class={over ? "amount owe" : "amount"}>{over ? `${left} over` : `${left} left`}</span>
        <span class="balance-label">of {money(budget.amount_minor, budget.currency)}</span>
      </span>
      <Meter fraction={used / FULLY_USED_BP} tone={over ? "owe" : used >= NEARLY_USED_BP ? "warning" : "ink"} />
    </button>
  );
}

/** A repeating bill and when it comes round next. */
export function RecurringRow({ rule, context, showFrequency, onClick, menu }: {
  rule: RecurringRule;
  context?: string | null;
  showFrequency?: boolean;
  onClick?: () => void;
  menu?: ComponentChildren;
}) {
  return (
    <Row
      title={rule.description}
      subtitle={joined(rule.active ? dueIn(rule.next_due_date) : "Paused", showFrequency && frequencies[rule.frequency], context)}
      onClick={onClick}
      leading={<Tile {...tileOf(rule.category)} />}
      trailing={<><span class="row-amount">{money(rule.total_minor, rule.currency)}</span>{menu}</>}
    />
  );
}
