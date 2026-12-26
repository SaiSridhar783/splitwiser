import { useState } from "preact/hooks";
import { addDueBills, run, useQuery } from "../engine.ts";
import { addDays, firstName, friendlyDate, joined, money, monthTitle, today } from "../format.ts";
import { go, link } from "../router.ts";
import { sharingAvailable } from "../sync.ts";
import type { Balances, Bootstrap, BudgetStatus, Expense, RecurringRule } from "../types.ts";
import {
  Avatar, Card, Chevron, currencyNote, ErrorBanner, Field, IconButton, Page, Row, RowBalance, Section, SplitBar, Tile,
  useAttempt,
} from "../ui.tsx";
import { ExpenseRow, usePeople } from "./expense-row.tsx";
import { BudgetRow, RecurringRow } from "./plan-rows.tsx";

const BALANCES_SHOWN = 4;
const BILLS_SHOWN = 3;

export function Home() {
  const { balances, friends, groups } = useQuery<Bootstrap>("get_bootstrap");
  const rules = useQuery<RecurringRule[]>("list_recurring");
  const budget = useQuery<BudgetStatus[]>("list_budgets", { month: today().slice(0, 7) })[0];
  const recent = useQuery<Expense[]>("list_expenses", {}).slice(0, 5);
  const people = usePeople();
  const { error, attempt, dismiss } = useAttempt();

  const groupNames = new Map(groups.map(({ group }) => [group.id, group.name]));
  const open = friends
    .filter((friend) => friend.balances_by_currency.some((balance) => balance.amount_minor !== 0))
    .sort((a, b) => Math.abs(b.converted_net_minor) - Math.abs(a.converted_net_minor));
  const upcoming = rules
    .filter((rule) => rule.active && rule.next_due_date <= addDays(today(), 31))
    .sort((a, b) => a.next_due_date.localeCompare(b.next_due_date));

  return (
    <Page title="Home" tab actions={
      <>
        <IconButton icon="search" label="Search expenses" href="/search" />
        <IconButton icon="insights" label="Insights" href="/insights" />
      </>
    }>
      <ErrorBanner message={error} onDismiss={dismiss} />
      {friends.length + groups.length + recent.length === 0
        ? <Welcome onLoadSample={() => attempt(() => { run("load_sample_data"); addDueBills(); })} />
        : (
          <>
            <BalancePanel balances={balances} />
            <QuickAdd example={friends[0] ? firstName(friends[0].user.name) : "a friend"} />
            {open.length > 0 && (
              <Section title="To settle" action={open.length > BALANCES_SHOWN ? { label: "See all", href: "/friends" } : null}>
                <Card>
                  {open.slice(0, BALANCES_SHOWN).map((friend) => (
                    <Row
                      key={friend.user.id}
                      title={friend.user.name}
                      subtitle={currencyNote(friend.balances_by_currency)}
                      href={`/friends/${friend.user.id}`}
                      leading={<Avatar name={friend.user.name} color={friend.user.avatar_color} />}
                      trailing={
                        <RowBalance
                          balances={friend.balances_by_currency}
                          converted={friend.converted_net_minor}
                          display={friend.display_currency}
                        />
                      }
                    />
                  ))}
                </Card>
              </Section>
            )}
            {upcoming.length > 0 && (
              <Section title="Upcoming bills" action={{ label: "Manage", href: "/recurring" }}>
                <Card>
                  {upcoming.slice(0, BILLS_SHOWN).map((rule) => (
                    <RecurringRow
                      key={rule.id} rule={rule} context={rule.group_id && groupNames.get(rule.group_id)}
                      onClick={() => go("/recurring")}
                    />
                  ))}
                </Card>
              </Section>
            )}
            <Section title="Budget" action={budget && { label: "Manage", href: "/budgets" }}>
              <Card>
                {budget
                  ? <BudgetRow status={budget} subtitle={monthTitle(budget.month)} onClick={() => go("/budgets")} />
                  : (
                    <Row
                      title="Set a monthly budget" subtitle="Track your own share of what you spend"
                      href="/budgets" trailing={<Chevron />}
                    />
                  )}
              </Card>
            </Section>
            {recent.length > 0 && (
              <Section title="Recent expenses" action={{ label: "Activity", href: "/activity" }}>
                <Card>
                  {recent.map((expense) => (
                    <ExpenseRow
                      key={expense.id} expense={expense} people={people}
                      context={joined(friendlyDate(expense.date), expense.group_id && groupNames.get(expense.group_id))}
                    />
                  ))}
                </Card>
              </Section>
            )}
          </>
        )}
    </Page>
  );
}

/** Where you stand overall. The bar is what you are owed against what you owe. */
function BalancePanel({ balances }: { balances: Balances }) {
  const { net_converted_minor: net, display_currency: currency } = balances;
  const owed = balances.total_you_are_owed_minor;
  const owe = balances.total_you_owe_minor;
  const open = owed > 0 || owe > 0;
  return (
    <div class="panel">
      <div class="lead">
        {net > 0 ? "Overall, you are owed" : net < 0 ? "Overall, you owe" : open ? "Overall, you break even" : "You are all settled up"}
      </div>
      <div class="total">{money(net, currency, { absolute: true })}</div>
      {open && (
        <>
          <SplitBar
            parts={[{ id: "owed", amount: owed, color: "var(--mint)" }, { id: "owe", amount: owe, color: "var(--coral)" }]}
            label={`Owed to you ${money(owed, currency)}, you owe ${money(owe, currency)}`}
          />
          <div class="figures">
            <div><small><i class="dot" style="background:var(--mint)" />Owed to you</small><b>{money(owed, currency)}</b></div>
            <div><small><i class="dot" style="background:var(--coral)" />You owe</small><b>{money(owe, currency)}</b></div>
          </div>
        </>
      )}
      {balances.by_currency.length > 1 && (
        <div class="note">{balances.by_currency.length} currencies, converted to {currency} at your saved rates</div>
      )}
    </div>
  );
}

/** One line in plain words; the engine turns it into a filled-in expense to check and save. */
function QuickAdd({ example }: { example: string }) {
  const [text, setText] = useState("");
  return (
    <form
      style="margin-top:12px"
      onSubmit={(event) => {
        event.preventDefault();
        if (text.trim()) go(link("/expense/new", { quick: text.trim() }));
      }}
    >
      <Field
        label={`Dinner 40 with ${example} yesterday`} value={text} onInput={setText} onPage quiet enterkeyhint="go"
        trailing={<IconButton icon="arrow_forward" label="Add this expense" type="submit" disabled={!text.trim()} />}
      />
    </form>
  );
}

function Welcome({ onLoadSample }: { onLoadSample: () => void }) {
  return (
    <>
      <div class="welcome">
        <h2>Split your first bill</h2>
        <p>
          Add the people you share costs with, and Splitwiser keeps track of who owes whom. Everything stays in this
          browser unless you share a group.
        </p>
      </div>
      <Card>
        <Row
          title="Add a friend" subtitle="For one-off costs between two people" href="/friends"
          leading={<Tile icon="person_add" />} trailing={<Chevron />}
        />
        <Row
          title="Create a group" subtitle="For a trip, a flat or a regular dinner" href="/groups"
          leading={<Tile icon="groups" />} trailing={<Chevron />}
        />
        {sharingAvailable && (
          <Row
            title="Join with a code" subtitle="For a group someone shared with you" href="/join"
            leading={<Tile icon="group_add" />} trailing={<Chevron />}
          />
        )}
        <Row
          title="Look around with sample data" subtitle="You can erase it later from Account" onClick={onLoadSample}
          leading={<Tile icon="science" />} trailing={<Chevron />}
        />
      </Card>
    </>
  );
}
