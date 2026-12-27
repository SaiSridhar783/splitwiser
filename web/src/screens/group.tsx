import { useState } from "preact/hooks";
import { run, useMaybe, useQuery } from "../engine.ts";
import { groupBy, money, monthTitle, nameOf, type People, shown } from "../format.ts";
import { back, go, link, route } from "../router.ts";
import { shareText } from "../share-out.ts";
import type { Bootstrap, DebtEdge, GroupDetail, MemberBalance, Settlement, User } from "../types.ts";
import {
  AddPerson, Avatar, Balances, Button, Card, Choices, Confirm, Dialog, Empty, ErrorBanner, IconButton, Menu, Page,
  Row, say, Section, SwitchRow, Tile, useAttempt,
} from "../ui.tsx";
import { AddExpenseButton } from "./add-button.tsx";
import { ExpenseRow, ME, SettlementRow, usePeople } from "./expense-row.tsx";
import { DebtLine, findOrAddPerson, friendsNotIn, GroupDialog, GroupTile } from "./groups.tsx";
import { Gone } from "./gone.tsx";
import { OneCurrencyButton } from "./one-currency.tsx";
import { SharingCard } from "./sharing.tsx";
import { Totals } from "./totals.tsx";

const tabs: { value: "expenses" | "balances" | "totals"; label: string }[] = [
  { value: "expenses", label: "Expenses" }, { value: "balances", label: "Balances" }, { value: "totals", label: "Totals" },
];

type Open = { kind: "edit" | "people" | "delete" } | { kind: "payment"; settlement: Settlement } | null;

const DEBTS_SHOWN = 4;

export function GroupPage({ id }: { id: string }) {
  const detail = useMaybe<GroupDetail>("get_group_detail", { id });
  const people = usePeople(detail?.members);
  const [open, setOpen] = useState<Open>(null);
  const { error, attempt, dismiss } = useAttempt();
  if (!detail) return <Gone title="Group" what="This group" />;

  const { group } = detail;
  const tab = tabs.find((entry) => entry.value === route.value.query.get("tab"))?.value ?? "expenses";
  // Part of the address, so Back from an expense returns to the same part.
  const setTab = (next: string) => {
    history.replaceState(history.state, "", `#${link(`/groups/${id}`, { tab: next === "expenses" ? null : next })}`);
    route.value = { ...route.value, query: new URLSearchParams(next === "expenses" ? {} : { tab: next }) };
  };
  const close = () => setOpen(null);

  return (
    <Page title={group.name} actions={
      <>
        <IconButton icon="search" label="Search this group" href={link("/search", { group: id })} />
        <IconButton icon="insights" label="Insights for this group" href={link("/insights", { group: id })} />
        <Menu label="More group options" items={[
          { label: "Edit group", onClick: () => setOpen({ kind: "edit" }) },
          { label: "Add or remove people", onClick: () => setOpen({ kind: "people" }) },
          {
            label: group.is_archived ? "Unarchive group" : "Archive group",
            onClick: () => attempt(() => {
              run("archive_group", { id, archived: !group.is_archived });
              say(group.is_archived ? "Group unarchived" : "Group archived");
            }),
          },
          { label: "Delete group", danger: true, onClick: () => setOpen({ kind: "delete" }) },
        ]} />
      </>
    }>
      <ErrorBanner message={error} onDismiss={dismiss} />
      <Summary
        detail={detail} people={people} onAddPeople={() => setOpen({ kind: "people" })}
        onSettle={() => go(link("/settle", { group: id }))} onSeeAll={() => setTab("balances")}
      />
      <SharingCard group={group} />
      <div class="switcher">
        <Choices options={tabs} selected={tab} onSelect={setTab} />
      </div>
      {tab === "totals" && <Totals detail={detail} people={people} />}
      {tab === "expenses" && (
          <Timeline
            detail={detail} people={people} onRestore={(expense) => attempt(() => run("restore_expense", { id: expense }))}
            onOpenPayment={(settlement) => setOpen({ kind: "payment", settlement })}
          />
      )}
      {tab === "balances" && (
          <Settling
            detail={detail} people={people} onManagePeople={() => setOpen({ kind: "people" })}
            onSimplify={(simplify) => attempt(() => run("update_group", { id, simplify_debts: simplify }))}
          />
        )}
      {!group.is_archived && <AddExpenseButton query={{ group: id }} />}

      {open?.kind === "edit" && <GroupDialog existing={group} onClose={close} />}
      {open?.kind === "people" && <PeopleDialog detail={detail} onClose={close} />}
      {open?.kind === "delete" && (
        <Confirm
          title={`Delete ${group.name}?`} onClose={close}
          message="This removes the group for good. If people still owe each other, archive it instead."
          onConfirm={() => {
            close();
            attempt(() => {
              run("delete_group", { id });
              back();
            });
          }}
        />
      )}
      {open?.kind === "payment" && (
        <RemovePayment settlement={open.settlement} whose="the group's balances" onClose={close} attempt={attempt} />
      )}
    </Page>
  );
}

export function RemovePayment({ settlement, whose, onClose, attempt }: {
  settlement: Settlement;
  whose: string;
  onClose: () => void;
  attempt: (action: () => unknown) => void;
}) {
  return (
    <Confirm
      title="Remove this payment?" confirm="Remove payment" onClose={onClose}
      message={`The ${money(settlement.amount_minor, settlement.currency)} payment will no longer count, and ${whose} will go back to what they were.`}
      onConfirm={() => {
        onClose();
        attempt(() => run("delete_settlement", { id: settlement.id }));
      }}
    />
  );
}

const totals = (detail: GroupDetail) =>
  detail.total_spent_by_currency.map((total) => money(total.amount_minor, total.currency)).join(" + ");

const netOf = ({ currency, net_minor, approximate }: MemberBalance) => ({ currency, amount_minor: net_minor, approximate });

/** Your position, and with whom. */
function Summary({ detail, people, onSettle, onAddPeople, onSeeAll }: {
  detail: GroupDetail;
  people: People;
  onSettle: () => void;
  onAddPeople: () => void;
  onSeeAll: () => void;
}) {
  const yours = detail.member_balances
    .filter((balance) => balance.user_id === ME)
    .map(netOf);
  const debts = detail.shown_debts.filter((debt) => [debt.from_user_id, debt.to_user_id].includes(ME))
    .sort((a, b) => b.amount_minor - a.amount_minor);
  return (
    <Card>
      <div class="summary">
        <div class="summary-top">
          <GroupTile group={detail.group} size={64} />
          <Balances
            balances={yours} fallback={detail.display_currency} positive="you are owed" zero="You are settled up here" large
          />
        </div>
        {debts.length > 0 && (
          <div class="debts">
            {debts.slice(0, DEBTS_SHOWN).map((debt) => (
              <DebtLine key={debt.from_user_id + debt.to_user_id + debt.currency} debt={debt} people={people} />
            ))}
            {debts.length > DEBTS_SHOWN && (
              <button type="button" class="debt" onClick={onSeeAll}>and {debts.length - DEBTS_SHOWN} more</button>
            )}
          </div>
        )}
        <OneCurrencyButton balances={detail.member_balances.map(netOf)} />
        {detail.members.length < 2
          ? (
            <>
              <p class="muted small-gap">It is only you in here so far.</p>
              <div class="buttons"><Button icon="person_add" onClick={onAddPeople}>Add people</Button></div>
            </>
          )
          : (
            <div class="buttons">
              <Button icon="payments" settle onClick={onSettle}>Settle up</Button>
              <Button icon="share" secondary onClick={() => shareText(balancesMessage(detail, people))}>Share</Button>
            </div>
          )}
      </div>
    </Card>
  );
}

/** Plain text for a group chat: works for people who do not have the app. */
export function balancesMessage(detail: GroupDetail, people: People): string {
  // In a shared message "You" would be ambiguous, so everyone goes by name.
  const name = (id: string) => people.get(id)?.name ?? "Someone";
  const spent = totals(detail);
  return [
    detail.group.name,
    ...(spent ? [`Spent so far: ${spent}`] : []),
    "",
    ...(detail.active_debts.length === 0
      ? ["Everyone is settled up."]
      : [
        "To settle up:",
        ...detail.active_debts.map((debt) =>
          `${name(debt.from_user_id)} pays ${name(debt.to_user_id)} ${money(debt.amount_minor, debt.currency)}`),
      ]),
  ].join("\n");
}

/** Expenses and payments in one list, newest first. */
function Timeline({ detail, people, onRestore, onOpenPayment }: {
  detail: GroupDetail;
  people: People;
  onRestore: (id: string) => void;
  onOpenPayment: (settlement: Settlement) => void;
}) {
  const entries = [
    ...detail.expenses.map((expense) => ({ ...expense, row: <ExpenseRow key={expense.id} dated expense={expense} people={people} onRestore={() => onRestore(expense.id)} /> })),
    ...detail.settlements.map((settlement) => ({ ...settlement, row: <SettlementRow key={settlement.id} dated settlement={settlement} people={people} onClick={() => onOpenPayment(settlement)} /> })),
  ].sort((a, b) => b.date.localeCompare(a.date) || b.created_at.localeCompare(a.created_at));

  if (entries.length === 0) {
    return (
      <Empty
        icon="receipt_long" title="Nothing here yet"
        subtitle="Add the first shared cost and everyone's balance appears here."
      />
    );
  }
  return groupBy(entries, (entry) => entry.date.slice(0, 7)).map(([month, rows]) => (
    <Section key={month} title={monthTitle(month)}><Card>{rows.map((entry) => entry.row)}</Card></Section>
  ));
}

function Settling({ detail, people, onSimplify, onManagePeople }: {
  detail: GroupDetail;
  people: People;
  onSimplify: (simplify: boolean) => void;
  onManagePeople: () => void;
}) {
  const { group, shown_debts: debts } = detail;
  const saved = detail.raw_debts.length - detail.simplified_debts.length;
  // An estimate cannot be paid, so that opens the list of real amounts.
  const settle = (debt: DebtEdge) => go(link("/settle", debt.approximate ? { group: group.id } : {
    group: group.id, from: debt.from_user_id, to: debt.to_user_id, amount: debt.amount_minor, currency: debt.currency,
  }));
  return (
    <>
      <Section title="Payments to make">
        <Card>
          {debts.length === 0 && <Row title="Everyone is settled up" leading={<Tile icon="check" />} />}
          {debts.map((debt) => {
            const from = people.get(debt.from_user_id);
            const to = nameOf(debt.to_user_id, ME, people);
            const verb = debt.from_user_id === ME ? "pay" : "pays";
            return (
              <Row
                key={`${debt.from_user_id} ${debt.to_user_id} ${debt.currency}`}
                title={`${nameOf(debt.from_user_id, ME, people)} ${verb} ${to === "You" ? "you" : to}`}
                subtitle={shown(debt)}
                leading={<Avatar name={from?.name ?? ""} color={from?.avatar_color} />}
                trailing={<button type="button" class="text-button" onClick={() => settle(debt)}>Settle</button>}
              />
            );
          })}
        </Card>
        <Card>
          <SwitchRow
            title="Simplify debts" checked={group.simplify_debts} onChange={onSimplify}
            subtitle={saved > 0
              ? `${detail.simplified_debts.length} payments instead of ${detail.raw_debts.length}, same totals`
              : "Combines payments when that means fewer of them"}
          />
        </Card>
      </Section>
      <Section title="People" action={{ label: "Add or remove", onClick: onManagePeople }}>
        <Card>
          {detail.members.map((member) => {
            const theirs = detail.member_balances.filter((balance) => balance.user_id === member.id);
            const share = theirs.map((balance) => shown({ ...balance, amount_minor: balance.owed_minor })).join(" + ");
            const isYou = member.id === ME;
            return (
              <Row
                key={member.id} title={isYou ? "You" : member.name} subtitle={share && `Share of costs ${share}`}
                leading={<Avatar name={member.name} color={member.avatar_color} />}
                trailing={
                  <Balances
                    balances={theirs.map(netOf)}
                    fallback={detail.display_currency} positive={isYou ? "get back" : "gets back"} negative={isYou ? "owe" : "owes"}
                  />
                }
              />
            );
          })}
        </Card>
      </Section>
    </>
  );
}

function PeopleDialog({ detail, onClose }: { detail: GroupDetail; onClose: () => void }) {
  const { friends } = useQuery<Bootstrap>("get_bootstrap");
  const { error, attempt } = useAttempt();
  const change = (cmd: string, user: User) => attempt(() => run(cmd, { group_id: detail.group.id, user_id: user.id }));
  const addable = friendsNotIn(friends, detail.members);
  const add = (name: string) =>
    attempt(() => {
      const known = [...friends.map((friend) => friend.user), ...detail.members.filter((member) => member.id !== ME)];
      const person = findOrAddPerson(name, known);
      if (detail.members.some((member) => member.id === person.id)) throw new Error(`${person.name} is already in this group.`);
      run("add_group_member", { group_id: detail.group.id, user_id: person.id });
    });
  const row = (user: User, action: string | null, onClick: () => void) => (
    <div key={user.id} class="pick">
      <Avatar name={user.name} color={user.avatar_color} size={34} />
      <span>{user.id === ME ? "You" : user.name}</span>
      {action && <button type="button" class="text-button" aria-label={`${action} ${user.name}`} onClick={onClick}>{action}</button>}
    </div>
  );
  return (
    <Dialog title="People in this group" onClose={onClose} buttons={<Button onClick={onClose}>Done</Button>}>
      <ErrorBanner message={error} />
      <AddPerson onAdd={add} />
      <div>
        {detail.members.map((member) =>
          row(member, member.id === ME ? null : "Remove", () => change("remove_group_member", member)))}
      </div>
      {addable.length > 0 && (
        <div class="ruled">{addable.map((friend) => row(friend, "Add", () => change("add_group_member", friend)))}</div>
      )}
    </Dialog>
  );
}
