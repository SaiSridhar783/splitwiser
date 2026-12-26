import { useState } from "preact/hooks";
import { run, useQuery } from "../engine.ts";
import { addMonths, monthTitle, parseAmount, plainAmount, symbolOf, today } from "../format.ts";
import { allCategories, categories } from "../icons.tsx";
import type { Bootstrap, BudgetStatus, Category } from "../types.ts";
import {
  Button, Card, Chip, Chips, CurrencyChips, Dialog, Empty, ErrorBanner, Field, IconButton, Page, useAttempt,
} from "../ui.tsx";
import { BudgetRow, budgetName } from "./plan-rows.tsx";

export function Budgets() {
  const [month, setMonth] = useState(today().slice(0, 7));
  const [editing, setEditing] = useState<BudgetStatus | "new" | null>(null);
  const budgets = useQuery<BudgetStatus[]>("list_budgets", { month });
  const move = (by: number) => setMonth(addMonths(`${month}-01`, by).slice(0, 7));

  return (
    <Page title="Budgets" actions={<IconButton icon="add" label="Add budget" onClick={() => setEditing("new")} />}>
      {budgets.length === 0
        ? (
          <Empty
            icon="pie_chart" title="Plan the month"
            subtitle="Set a limit for everything, or for one category like dining. Only your own share of each bill counts towards it."
            action={{ label: "Add a budget", onClick: () => setEditing("new") }}
          />
        )
        : (
          <>
            <div class="month">
              <IconButton icon="keyboard_arrow_left" label="Previous month" onClick={() => move(-1)} />
              <b>{monthTitle(month)}</b>
              <IconButton icon="keyboard_arrow_right" label="Next month" onClick={() => move(1)} />
            </div>
            <Card>
              {budgets.map((status) => (
                <BudgetRow key={status.budget.id} status={status} onClick={() => setEditing(status)} />
              ))}
            </Card>
            <p class="page-note">Counts your own share of each expense, not the full bill.</p>
          </>
        )}
      {editing && (
        <BudgetDialog
          existing={editing === "new" ? undefined : editing}
          taken={budgets.map((status) => status.budget.category)}
          onClose={() => setEditing(null)}
        />
      )}
    </Page>
  );
}

function BudgetDialog({ existing, taken, onClose }: {
  existing?: BudgetStatus;
  taken: (Category | null)[];
  onClose: () => void;
}) {
  const { settings, currencies } = useQuery<Bootstrap>("get_bootstrap");
  const budget = existing?.budget;
  const choices = [null, ...allCategories].filter((choice) => !taken.includes(choice));
  const [category, setCategory] = useState(budget ? budget.category : choices[0] ?? null);
  const [currency, setCurrency] = useState(budget?.currency ?? settings.default_currency);
  const [amount, setAmount] = useState(budget ? plainAmount(budget.amount_minor, budget.currency) : "");
  const { error, attempt } = useAttempt();

  const save = () =>
    attempt(() => {
      const minor = parseAmount(amount, currency);
      if (!minor || minor < 0) throw new Error("Enter an amount above 0.");
      run("set_budget", { category, amount_minor: minor, currency });
      onClose();
    });

  return (
    <Dialog
      title={budget ? `${budgetName(budget.category)} budget` : "New budget"} onClose={onClose}
      buttons={
        <>
          <button type="button" class="text-button" onClick={onClose}>Cancel</button>
          <Button onClick={save} disabled={!amount.trim()}>Save</Button>
        </>
      }
    >
      <ErrorBanner message={error} />
      <Field label="Limit each month" value={amount} onInput={setAmount} prefix={symbolOf(currency)} inputMode="decimal" />
      <CurrencyChips currencies={currencies} selected={currency} onSelect={setCurrency} />
      {budget
        ? (
          <Button secondary onClick={() => attempt(() => { run("delete_budget", { id: budget.id }); onClose(); })}>
            Remove this budget
          </Button>
        )
        : (
          <>
            <h3>Covers</h3>
            <Chips>
              {choices.map((choice) => (
                <Chip
                  key={choice} icon={choice ? categories[choice].icon : "pie_chart"} selected={category === choice}
                  onClick={() => setCategory(choice)}
                >
                  {budgetName(choice)}
                </Chip>
              ))}
            </Chips>
          </>
        )}
    </Dialog>
  );
}
