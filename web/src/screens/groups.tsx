import { useState } from "preact/hooks";
import { addDueBills, run, useQuery } from "../engine.ts";
import { firstName, joined, money, nameOf, peopleCount, type People } from "../format.ts";
import { groupColor, groupTypes } from "../icons.tsx";
import { go } from "../router.ts";
import { arriving, sharingAvailable } from "../sync.ts";
import type { Bootstrap, DebtEdge, FriendSummary, Group, GroupSummary, GroupType, SplitMode, User } from "../types.ts";
import {
  AddPerson, Avatar, Button, Card, Choices, CurrencyChips, Dialog, Empty, ErrorBanner, Field, IconButton, Page,
  Row, RowBalance, SwitchRow, Tile, useAttempt,
} from "../ui.tsx";
import { ME, usePeople } from "./expense-row.tsx";
import { BalancePanel, QuickAdd, UpcomingBills, Welcome } from "./overview.tsx";

export const splitModes: Record<SplitMode, string> = {
  equal: "Equally",
  exact: "Exact amounts",
  percent: "Percentages",
  shares: "Shares",
  adjustment: "Adjustments",
  itemized: "By item",
};

/** The friend with this name, made first if they are new. */
export function findOrAddPerson(name: string, friends: User[]): User {
  const same = friends.find((friend) => friend.name.toLowerCase() === name.toLowerCase());
  return same ?? run<User>("add_friend", { name });
}

/** The first page: where you stand, then every group with who owes whom. */
export function Groups() {
  const { balances, friends } = useQuery<Bootstrap>("get_bootstrap");
  const [archived, setArchived] = useState(false);
  const [creating, setCreating] = useState(false);
  const groups = useQuery<GroupSummary[]>("list_groups", { include_archived: true });
  const { error, attempt, dismiss } = useAttempt();
  const people = usePeople();
  const settled = (summary: GroupSummary) => summary.your_balances_by_currency.length === 0;
  const shown = groups.filter(({ group }) => archived || !group.is_archived)
    .sort((a, b) => Number(a.group.is_archived) - Number(b.group.is_archived) || Number(settled(a)) - Number(settled(b)));

  return (
    <Page title="Groups" tab actions={
      <>
        <IconButton icon="search" label="Search expenses" href="/search" />
        <IconButton icon="insights" label="Insights" href="/insights" />
        <IconButton icon="group_add" label="Create a group" onClick={() => setCreating(true)} />
      </>
    }>
      <ErrorBanner message={error} onDismiss={dismiss} />
      {friends.length + groups.length === 0
        ? arriving.value ? <p class="page-note" role="status">Getting your groups</p> : (
          <Welcome
            onCreateGroup={() => setCreating(true)}
            onLoadSample={() => attempt(() => { run("load_sample_data"); addDueBills(); })}
          />
        )
        : (
          <div class="stack">
            <BalancePanel balances={balances} />
            <QuickAdd example={friends[0] ? firstName(friends[0].user.name) : "a friend"} />
            {shown.length === 0
              ? <Empty icon="groups" title="No groups yet" subtitle="Make one for a trip, a flat, or anything you regularly split." />
              : <Card>{shown.map((summary) => <BigGroupRow key={summary.group.id} summary={summary} people={people} />)}</Card>}
            <div class="buttons">
              <Button secondary icon="group_add" onClick={() => setCreating(true)}>New group</Button>
              {sharingAvailable && <Button secondary icon="login" onClick={() => go("/join")}>Join with a code</Button>}
            </div>
            {groups.some(({ group }) => group.is_archived) && (
              <button type="button" class="text-button wide" onClick={() => setArchived(!archived)}>
                {archived ? "Hide archived groups" : "Show archived groups"}
              </button>
            )}
            <UpcomingBills groups={groups} />
          </div>
        )}
      {creating && <GroupDialog onClose={() => setCreating(false)} />}
    </Page>
  );
}

export const GroupTile = ({ group, size }: { group: Group; size: number }) => (
  <Tile icon={groupTypes[group.group_type].icon} color={groupColor(group.id)} size={size} solid />
);

const DEBTS_SHOWN = 2;

function BigGroupRow({ summary, people }: { summary: GroupSummary; people: People }) {
  const { group, your_debts: debts, your_balances_by_currency: balances } = summary;
  const net = balances.length > 1 ? summary.your_converted_net_minor : balances[0]?.amount_minor ?? 0;
  const amount = money(net, balances.length > 1 ? summary.display_currency : balances[0]?.currency ?? "", { absolute: true });
  return (
    <a class="row group-row" href={`#/groups/${group.id}`}>
      <GroupTile group={group} size={64} />
      <span class="row-text">
        <span class="group-name">{group.name}</span>
        {balances.length === 0
          ? <span class="group-balance muted">{summary.expense_count === 0 ? "No expenses yet" : "Settled up"}</span>
          : (
            <span class={`group-balance ${net < 0 ? "owe" : "owed"}`}>
              {net < 0 ? "You owe" : "You are owed"} {balances.length > 1 && "≈ "}{amount}
            </span>
          )}
        {debts.slice(0, DEBTS_SHOWN).map((debt) => <DebtLine key={debt.from_user_id + debt.to_user_id + debt.currency} debt={debt} people={people} />)}
        {debts.length > DEBTS_SHOWN && <span class="debt">and {debts.length - DEBTS_SHOWN} more</span>}
        {group.is_archived && <span class="debt">Archived</span>}
      </span>
    </a>
  );
}

/** "Alex owes you ₹500.00", from your side of it. */
export function DebtLine({ debt, people }: { debt: DebtEdge; people: People }) {
  const amount = money(debt.amount_minor, debt.currency);
  return debt.to_user_id === ME
    ? <span class="debt">{firstName(nameOf(debt.from_user_id, ME, people))} owes you <b class="owed">{amount}</b></span>
    : <span class="debt">You owe {firstName(nameOf(debt.to_user_id, ME, people))} <b class="owe">{amount}</b></span>;
}

export function GroupRow({ summary }: { summary: GroupSummary }) {
  const { group } = summary;
  const spent = summary.total_spent_by_currency.map((total) => money(total.amount_minor, total.currency)).join(" + ");
  return (
    <Row
      title={group.name}
      subtitle={joined(group.is_archived && "Archived", peopleCount(summary.member_count), spent && `${spent} spent`)}
      href={`/groups/${group.id}`}
      leading={<GroupTile group={group} size={44} />}
      trailing={
        <RowBalance
          balances={summary.your_balances_by_currency} converted={summary.your_converted_net_minor}
          display={summary.display_currency} positive="you get back"
        />
      }
    />
  );
}

/** Makes a group, or edits `existing`. */
export function GroupDialog({ existing, onClose }: { existing?: Group; onClose: () => void }) {
  const { settings, currencies, friends } = useQuery<Bootstrap>("get_bootstrap");
  const [name, setName] = useState(existing?.name ?? "");
  const [type, setType] = useState<GroupType>(existing?.group_type ?? "trip");
  const [currency, setCurrency] = useState(existing?.default_currency ?? settings.default_currency);
  const [splitMode, setSplitMode] = useState<SplitMode>(existing?.default_split_mode ?? "equal");
  const [simplify, setSimplify] = useState(existing?.simplify_debts ?? true);
  const [chosen, setChosen] = useState<string[]>([]);
  const [newPeople, setNewPeople] = useState<string[]>([]);
  const { error, attempt } = useAttempt();

  const save = () =>
    attempt(() => {
      const details = {
        name: name.trim(), group_type: type, simplify_debts: simplify, default_split_mode: splitMode, default_currency: currency,
      };
      if (existing) {
        run("update_group", { id: existing.id, ...details });
      } else {
        const known = friends.map((friend) => friend.user);
        const added = newPeople.map((person) => findOrAddPerson(person, known).id);
        go(`/groups/${run<Group>("create_group", { ...details, member_ids: [...chosen, ...added] }).id}`);
      }
      onClose();
    });

  const addPerson = (person: string) => {
    const matches = (other: string) => other.toLowerCase() === person.toLowerCase();
    const friend = friends.find(({ user }) => matches(user.name))?.user;
    if (friend) setChosen([...new Set([...chosen, friend.id])]);
    else if (!newPeople.some(matches)) setNewPeople([...newPeople, person]);
  };

  return (
    <Dialog title={existing ? "Edit group" : "New group"} onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={save} disabled={!name.trim()}>{existing ? "Save" : "Create group"}</Button>
      </>
    }>
      <ErrorBanner message={error} />
      <Field label="Name" value={name} onInput={setName} autocapitalize="words" autofocus />
      <Choices
        options={(Object.keys(groupTypes) as GroupType[]).map((value) => ({ value, ...groupTypes[value] }))}
        selected={type} onSelect={setType}
      />
      {!existing && (
        <>
          <h3>Who is in it, besides you?</h3>
          <div>
            {friends.map(({ user }) => <PickFriend key={user.id} user={user} chosen={chosen} onChange={setChosen} />)}
            {newPeople.map((person) => (
              <div key={person} class="pick">
                <Avatar name={person} size={32} />
                <span>{person}</span>
                <IconButton
                  icon="close" label={`Leave out ${person}`}
                  onClick={() => setNewPeople(newPeople.filter((other) => other !== person))}
                />
              </div>
            ))}
          </div>
          <AddPerson onAdd={addPerson} />
        </>
      )}
      <h3>Currency</h3>
      <CurrencyChips currencies={currencies} selected={currency} onSelect={setCurrency} />
      <h3>Usually split</h3>
      <Choices
        // Items differ on every receipt, so "By item" is not offered as a default.
        options={(Object.keys(splitModes) as SplitMode[]).filter((mode) => mode !== "itemized")
          .map((value) => ({ value, label: splitModes[value] }))}
        selected={splitMode} onSelect={setSplitMode}
      />
      <div class="flush">
        <SwitchRow
          title="Simplify debts" subtitle="Combines payments when that means fewer of them" checked={simplify}
          onChange={setSimplify}
        />
      </div>
    </Dialog>
  );
}

function PickFriend({ user, chosen, onChange }: { user: User; chosen: string[]; onChange: (ids: string[]) => void }) {
  const checked = chosen.includes(user.id);
  return (
    <label class="pick">
      <Avatar name={user.name} color={user.avatar_color} size={32} />
      <span>{user.name}</span>
      <input
        type="checkbox" class="checkbox" checked={checked}
        onChange={() => onChange(checked ? chosen.filter((id) => id !== user.id) : [...chosen, user.id])}
      />
    </label>
  );
}

export const friendsNotIn = (friends: FriendSummary[], members: User[]) =>
  friends.map((friend) => friend.user).filter((user) => !members.some((member) => member.id === user.id));
