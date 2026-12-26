import { useState } from "preact/hooks";
import { run, useMaybe, useQuery } from "../engine.ts";
import { firstName, groupBy, money, monthTitle, nameOf, peopleCount, type People } from "../format.ts";
import { back, go, link, route } from "../router.ts";
import { shareText } from "../share-out.ts";
import { groupDeleted } from "../sync.ts";
import type { Bootstrap, DebtEdge, GroupDetail, Settlement, User } from "../types.ts";
import {
  AddPerson, Avatar, Balances, Button, Card, Choices, Confirm, Dialog, Empty, ErrorBanner, IconButton, Menu, Page,
  personColor, Row, say, Section, SplitBar, SwitchRow, Tile, useAttempt,
} from "../ui.tsx";
import { AddExpenseButton } from "./add-button.tsx";
import { ExpenseRow, ME, SettlementRow, usePeople } from "./expense-row.tsx";
import { findOrAddPerson, friendsNotIn, GroupDialog } from "./groups.tsx";
import { Gone } from "./gone.tsx";
import { SharingCard } from "./sharing.tsx";

type Open = { kind: "edit" | "people" | "delete" } | { kind: "payment"; settlement: Settlement } | null;

export function GroupPage({ id }: { id: string }) {
  const detail = useMaybe<GroupDetail>("get_group_detail", { id });
  const people = usePeople(detail?.members);
  const [open, setOpen] = useState<Open>(null);
  const { error, attempt, dismiss } = useAttempt();
  if (!detail) return <Gone title="Group" what="This group" />;

  const { group } = detail;
  const tab = route.value.query.get("tab") === "balances" ? "balances" : "expenses";
  // Part of the address, so Back from an expense returns to the same half.
  const setTab = (next: string) => {
    history.replaceState(history.state, "", `#${link(`/groups/${id}`, { tab: next === "balances" ? next : null })}`);
    route.value = { ...route.value, query: new URLSearchParams(next === "balances" ? { tab: next } : {}) };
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
        onSettle={() => go(link("/settle", { group: id }))}
      />
      <SharingCard group={group} />
      <div class="switcher">
        <Choices
          options={[{ value: "expenses", label: "Expenses" }, { value: "balances", label: "Balances" }]}
          selected={tab} onSelect={setTab}
        />
      </div>
      {tab === "expenses"
        ? (
          <Timeline
            detail={detail} people={people} onRestore={(expense) => attempt(() => run("restore_expense", { id: expense }))}
            onOpenPayment={(settlement) => setOpen({ kind: "payment", settlement })}
          />
        )
        : (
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
              groupDeleted(id, () => run("delete_group", { id }));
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

/** Your position, then the group's total divided by who paid for it. */
function Summary({ detail, people, onSettle, onAddPeople }: {
  detail: GroupDetail;
  people: People;
  onSettle: () => void;
  onAddPeople: () => void;
}) {
  const yours = detail.member_balances
    .filter((balance) => balance.user_id === ME)
    .map((balance) => ({ currency: balance.currency, amount_minor: balance.net_minor }));
  // Amounts in different currencies cannot share one bar, so it shows the most used one.
  const uses = (currency: string) => detail.expenses.filter((e) => !e.is_deleted && e.currency === currency).length;
  const main = detail.total_spent_by_currency.toSorted((a, b) => uses(b.currency) - uses(a.currency))[0]?.currency;
  const payers = detail.members
    .map((member) => ({
      member,
      name: firstName(nameOf(member.id, ME, people)),
      paid: detail.member_balances
        .filter((balance) => balance.user_id === member.id && balance.currency === main)
        .reduce((sum, balance) => sum + balance.paid_minor, 0),
    }))
    .filter((payer) => payer.paid > 0)
    .sort((a, b) => b.paid - a.paid);

  return (
    <Card>
      <div class="summary">
        <Balances balances={yours} fallback={detail.display_currency} positive="you get back" zero="You are settled up here" large />
        {main && (
          <>
            <p class="muted small-gap">{totals(detail)} spent by {peopleCount(detail.members.length).toLowerCase()}</p>
            <SplitBar
              parts={payers.map(({ member, paid }) => ({ id: member.id, amount: paid, color: personColor(member.avatar_color) }))}
              label={`Who paid: ${payers.map(({ name, paid }) => `${name} ${money(paid, main)}`).join(", ")}`}
            />
            <div class="legend">
              {payers.map(({ member, name, paid }) => (
                <span key={member.id}>
                  <i class="dot" style={{ background: personColor(member.avatar_color) }} />{name} paid {money(paid, main)}
                </span>
              ))}
            </div>
          </>
        )}
        {detail.members.length < 2
          ? (
            <>
              <p class="muted small-gap">It is only you in here so far.</p>
              <div class="buttons"><Button icon="person_add" onClick={onAddPeople}>Add people</Button></div>
            </>
          )
          : (
            <div class="buttons">
              <Button icon="payments" onClick={onSettle}>Settle up</Button>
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
    ...detail.expenses.map((expense) => ({ ...expense, row: <ExpenseRow key={expense.id} expense={expense} people={people} onRestore={() => onRestore(expense.id)} /> })),
    ...detail.settlements.map((settlement) => ({ ...settlement, row: <SettlementRow key={settlement.id} settlement={settlement} people={people} onClick={() => onOpenPayment(settlement)} /> })),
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
  const { group, active_debts: debts } = detail;
  const saved = detail.raw_debts.length - detail.simplified_debts.length;
  const settle = (debt: DebtEdge) => go(link("/settle", {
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
                subtitle={money(debt.amount_minor, debt.currency)}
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
            const share = theirs.map((balance) => money(balance.owed_minor, balance.currency)).join(" + ");
            const isYou = member.id === ME;
            return (
              <Row
                key={member.id} title={isYou ? "You" : member.name} subtitle={share && `Share of costs ${share}`}
                leading={<Avatar name={member.name} color={member.avatar_color} />}
                trailing={
                  <Balances
                    balances={theirs.map((balance) => ({ currency: balance.currency, amount_minor: balance.net_minor }))}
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
