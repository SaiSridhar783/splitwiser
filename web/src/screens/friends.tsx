import { useState } from "preact/hooks";
import { run, useMaybe, useQuery } from "../engine.ts";
import { firstName, friendlyDate, joined, money } from "../format.ts";
import { back, go, link } from "../router.ts";
import { shareText } from "../share-out.ts";
import type { Bootstrap, CurrencyAmount, FriendDetail, FriendSummary, User } from "../types.ts";
import {
  Avatar, Balances, Button, Card, Choices, Confirm, currencyNote, Dialog, Empty, ErrorBanner, Field, IconButton, Menu,
  Page, PALETTE, PersonFields, personForm, Row, RowBalance, say, Section, useAttempt,
} from "../ui.tsx";
import { AddExpenseButton } from "./add-button.tsx";
import { ExpenseRow, ME, SettlementRow, usePeople } from "./expense-row.tsx";
import { Gone } from "./gone.tsx";
import { GroupRow } from "./groups.tsx";
import { OneCurrencyButton } from "./one-currency.tsx";

const filters = {
  all: { label: "All", keep: () => true },
  open: { label: "Unsettled", keep: (friend: FriendSummary) => friend.balances_by_currency.some((b) => b.amount_minor !== 0) },
  owe: { label: "You owe", keep: (friend: FriendSummary) => friend.balances_by_currency.some((b) => b.amount_minor < 0) },
  owed: { label: "Owes you", keep: (friend: FriendSummary) => friend.balances_by_currency.some((b) => b.amount_minor > 0) },
};
type Filter = keyof typeof filters;

/** Below this many friends, a search box only gets in the way. */
const SEARCH_FROM = 8;

export function Friends() {
  const { friends } = useQuery<Bootstrap>("get_bootstrap");
  const [adding, setAdding] = useState(false);
  const [filter, setFilter] = useState<Filter>("all");
  const [query, setQuery] = useState("");
  const words = query.trim().toLowerCase();
  const shown = friends.filter(({ user, ...friend }) =>
    filters[filter].keep({ user, ...friend }) &&
    [user.name, user.email, user.phone, user.upi_id].some((value) => value?.toLowerCase().includes(words) ?? false));

  return (
    <Page title="Friends" tab actions={<IconButton icon="person_add" label="Add a friend" onClick={() => setAdding(true)} />}>
      {friends.length === 0
        ? (
          <Empty
            icon="people" title="No friends yet" subtitle="Add someone you share costs with. They do not need the app."
            action={{ label: "Add a friend", onClick: () => setAdding(true) }}
          />
        )
        : (
          <>
            {friends.length >= SEARCH_FROM && (
              <div class="page-gap">
                <Field label="Name, email, phone or UPI ID" value={query} onInput={setQuery} onPage quiet leading="search" type="search" />
              </div>
            )}
            <div class="page-gap">
              <Choices
                options={(Object.keys(filters) as Filter[]).map((value) => ({ value, label: filters[value].label }))}
                selected={filter} onSelect={setFilter}
              />
            </div>
            {shown.length === 0
              ? (
                <Empty
                  icon="people" title="No one here" subtitle="Nobody matches this filter right now."
                  action={{ label: "Show everyone", onClick: () => { setFilter("all"); setQuery(""); } }}
                />
              )
              : <Card>{shown.map((friend) => <FriendRow key={friend.user.id} friend={friend} />)}</Card>}
          </>
        )}
      {adding && <FriendDialog onClose={() => setAdding(false)} />}
    </Page>
  );
}

function FriendRow({ friend }: { friend: FriendSummary }) {
  const { user, shared_group_count: groups } = friend;
  return (
    <Row
      title={user.name}
      subtitle={joined(
        groups > 0 && (groups === 1 ? "1 group together" : `${groups} groups together`), currencyNote(friend.balances_by_currency),
      )}
      href={`/friends/${user.id}`}
      leading={<Avatar name={user.name} color={user.avatar_color} size={44} />}
      trailing={
        <RowBalance
          balances={friend.shown_balances} converted={friend.converted_net_minor} display={friend.display_currency}
        />
      }
    />
  );
}

function FriendDialog({ existing, onClose }: { existing?: User; onClose: () => void }) {
  // A random starting colour keeps new friends easy to tell apart.
  const [form, setForm] = useState(() => personForm(existing, PALETTE[Math.floor(Math.random() * PALETTE.length)]));
  const { error, attempt } = useAttempt();
  const save = () =>
    attempt(() => {
      const user = run<User>(existing ? "update_friend" : "add_friend", { ...form, name: form.name.trim(), id: existing?.id });
      say(`${existing ? "Updated" : "Added"} ${user.name}`);
      onClose();
    });
  return (
    <Dialog title={existing ? "Edit friend" : "Add a friend"} onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={save} disabled={!form.name.trim()}>{existing ? "Save" : "Add friend"}</Button>
      </>
    }>
      <ErrorBanner message={error} />
      <PersonFields form={form} onChange={setForm} />
    </Dialog>
  );
}

export function FriendPage({ id }: { id: string }) {
  const detail = useMaybe<FriendDetail>("get_friend_detail", { id });
  const me = useQuery<User>("get_profile");
  const people = usePeople();
  const [open, setOpen] = useState<"edit" | "remove" | null>(null);
  const { error, attempt, dismiss } = useAttempt();
  if (!detail) return <Gone title="Friend" what="This friend" />;

  const { user } = detail;
  const owesYou = detail.balances_by_currency.some((balance) => balance.amount_minor > 0);
  const hasBalance = detail.balances_by_currency.some((balance) => balance.amount_minor !== 0);
  const groupNames = new Map(detail.shared_groups.map(({ group }) => [group.id, group.name]));
  // Direct expenses are a subset of shared ones, so list each expense once.
  const expenses = [...new Map([...detail.shared_expenses, ...detail.direct_expenses].map((e) => [e.id, e])).values()]
    .sort((a, b) => b.date.localeCompare(a.date) || b.created_at.localeCompare(a.created_at));
  const payments = detail.settlements.filter((payment) => payment.from_user_id === ME || payment.to_user_id === ME);

  return (
    <Page title={user.name} actions={
      <>
        <IconButton icon="search" label={`Search expenses with ${user.name}`} href={link("/search", { friend: id })} />
        <Menu label="More friend options" items={[
          { label: "Edit details", onClick: () => setOpen("edit") },
          { label: "Remove friend", danger: true, onClick: () => setOpen("remove") },
        ]} />
      </>
    }>
      <ErrorBanner message={error} onDismiss={dismiss} />
      <Card>
        <div class="summary">
          <div class="beside">
            <Balances balances={detail.shown_balances} fallback={detail.display_currency} zero="You are settled up" large />
            <Avatar name={user.name} color={user.avatar_color} size={60} />
          </div>
          <div class="muted small">
            {[user.email, user.phone, user.upi_id].filter(Boolean).map((contact) => <div key={contact}>{contact}</div>)}
          </div>
          <OneCurrencyButton balances={detail.shown_balances} />
          {hasBalance && (
            <div class="buttons">
              <Button icon="payments" onClick={() => go(link("/settle", { friend: id }))}>Settle up</Button>
              {owesYou && (
                <Button icon="notifications_active" secondary onClick={() => shareText(reminderMessage(detail, me))}>Remind</Button>
              )}
            </div>
          )}
        </div>
      </Card>
      {detail.shared_groups.length > 0 && (
        <Section title="Groups together">
          <Card>{detail.shared_groups.map((group) => <GroupRow key={group.group.id} summary={group} />)}</Card>
        </Section>
      )}
      <Section title="Expenses together">
        {expenses.length === 0
          ? <Empty icon="receipt_long" title="Nothing shared yet" subtitle={`Costs you split with ${user.name} appear here.`} />
          : (
            <Card>
              {expenses.map((expense) => (
                <ExpenseRow
                  key={expense.id} expense={expense} people={people}
                  context={joined(friendlyDate(expense.date), expense.group_id && groupNames.get(expense.group_id))}
                />
              ))}
            </Card>
          )}
      </Section>
      {payments.length > 0 && (
        <Section title="Payments">
          <Card>{payments.map((payment) => <SettlementRow key={payment.id} settlement={payment} people={people} />)}</Card>
        </Section>
      )}
      <AddExpenseButton query={{ friend: id }} />

      {open === "edit" && <FriendDialog existing={user} onClose={() => setOpen(null)} />}
      {open === "remove" && (
        <Confirm
          title={`Remove ${user.name}?`} confirm="Remove" onClose={() => setOpen(null)}
          message="You can only remove someone once you are settled up and share no groups or expenses."
          onConfirm={() => {
            setOpen(null);
            attempt(() => {
              run("remove_friend", { id });
              back();
            });
          }}
        />
      )}
    </Page>
  );
}

/** A friendly nudge you send yourself, through whichever app you pick. */
export function reminderMessage(detail: Pick<FriendDetail, "user" | "balances_by_currency">, me: User): string {
  const amounts = (list: CurrencyAmount[]) =>
    list.map((amount) => money(amount.amount_minor, amount.currency, { absolute: true })).join(" and ");
  const theyOwe = detail.balances_by_currency.filter((balance) => balance.amount_minor > 0);
  const youOwe = detail.balances_by_currency.filter((balance) => balance.amount_minor < 0);
  return [
    `Hi ${firstName(detail.user.name)}, a quick reminder that you owe me ${amounts(theyOwe)}`,
    youOwe.length > 0 ? ` (and I owe you ${amounts(youOwe)})` : "",
    ".",
    me.upi_id && theyOwe.some((balance) => balance.currency === "INR") ? ` My UPI ID is ${me.upi_id}.` : "",
    " Thanks!",
  ].join("");
}
