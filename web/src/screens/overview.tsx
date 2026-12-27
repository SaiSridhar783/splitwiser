import { useState } from "preact/hooks";
import { useQuery } from "../engine.ts";
import { addDays, money, shown, today } from "../format.ts";
import { go, link } from "../router.ts";
import { signIn } from "../sign-in.ts";
import { account, sharingAvailable } from "../sync.ts";
import type { Balances, GroupSummary, RecurringRule } from "../types.ts";
import { Card, Chevron, ErrorBanner, Field, IconButton, Row, Section, Tile, useAttempt } from "../ui.tsx";
import { RecurringRow } from "./plan-rows.tsx";

const BILLS_SHOWN = 3;

export function UpcomingBills({ groups }: { groups: GroupSummary[] }) {
  const upcoming = useQuery<RecurringRule[]>("list_recurring")
    .filter((rule) => rule.active && rule.next_due_date <= addDays(today(), 31))
    .sort((a, b) => a.next_due_date.localeCompare(b.next_due_date));
  if (upcoming.length === 0) return null;
  return (
    <Section title="Upcoming bills" action={{ label: "Manage", href: "/recurring" }}>
      <Card>
        {upcoming.slice(0, BILLS_SHOWN).map((rule) => (
          <RecurringRow
            key={rule.id} rule={rule} context={groups.find(({ group }) => group.id === rule.group_id)?.group.name}
            onClick={() => go("/recurring")}
          />
        ))}
      </Card>
    </Section>
  );
}

/** Where you stand overall. */
export function BalancePanel({ balances }: { balances: Balances }) {
  const { net_converted_minor: net, display_currency: currency } = balances;
  const owed = balances.total_you_are_owed_minor;
  const owe = balances.total_you_owe_minor;
  const open = owed > 0 || owe > 0;
  return (
    <div class="panel">
      <div>
        <div class="lead">
          {net > 0 ? "Overall, you are owed" : net < 0 ? "Overall, you owe" : open ? "Overall, you break even" : "You are all settled up"}
        </div>
        <div class="total">{shown({ currency, amount_minor: net, approximate: balances.by_currency.some((balance) => balance.currency !== currency) })}</div>
      </div>
      {owed > 0 && owe > 0 && (
        <div class="figures">
          <span><i class="dot" style="background:var(--mint)" />Owed to you <b>{money(owed, currency)}</b></span>
          <span><i class="dot" style="background:var(--coral)" />You owe <b>{money(owe, currency)}</b></span>
        </div>
      )}
    </div>
  );
}

/** One line in plain words; the engine turns it into a filled-in expense to check and save. */
export function QuickAdd({ example }: { example: string }) {
  const [text, setText] = useState("");
  return (
    <form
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

export function Welcome({ onCreateGroup, onLoadSample }: { onCreateGroup: () => void; onLoadSample: () => void }) {
  const { error, busy, attempt } = useAttempt();
  return (
    <>
      <ErrorBanner message={error} />
      <div class="welcome">
        <h2>Split your first bill</h2>
        <p>
          Add the people you share costs with, and Splitwiser keeps track of who owes whom.
          {account.value ? " It is all saved to your account." : " Sign in to have it on all your devices."}
        </p>
      </div>
      <Card>
        {sharingAvailable && !account.value && (
          <Row
            title={busy ? "One moment" : "Sign in with Google"} subtitle="Brings your groups to this device"
            onClick={() => attempt(signIn)} leading={<Tile icon="account_circle" />} trailing={<Chevron />}
          />
        )}
        <Row
          title="Add a friend" subtitle="For one-off costs between two people" href="/friends"
          leading={<Tile icon="person_add" />} trailing={<Chevron />}
        />
        <Row
          title="Create a group" subtitle="For a trip, a flat or a regular dinner" onClick={onCreateGroup}
          leading={<Tile icon="groups" />} trailing={<Chevron />}
        />
        {sharingAvailable && (
          <Row
            title="Join with a code" subtitle="For a group someone shared with you" href="/join"
            leading={<Tile icon="group_add" />} trailing={<Chevron />}
          />
        )}
        {!account.value && (
          <Row
            title="Try it with sample data" subtitle="It goes away when you sign in" onClick={onLoadSample}
            leading={<Tile icon="science" />} trailing={<Chevron />}
          />
        )}
      </Card>
    </>
  );
}
