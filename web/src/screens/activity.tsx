import { useState } from "preact/hooks";
import { run, useQuery } from "../engine.ts";
import { dayOf, friendlyDate, groupBy, joined, money } from "../format.ts";
import type { IconName } from "../icons.tsx";
import type { Activity, Bootstrap, Expense } from "../types.ts";
import { Card, Chip, Empty, ErrorBanner, Field, Page, Row, say, Section, Tile, useAttempt } from "../ui.tsx";
import { MenuChip } from "./menu-chip.tsx";

const kinds = {
  All: () => true,
  Expenses: (type: string) => type.startsWith("expense_") || type.startsWith("comment_"),
  Payments: (type: string) => type.startsWith("settlement_"),
  Groups: (type: string) => type.startsWith("group_") || type.startsWith("member_"),
  Deleted: (type: string) => ["expense_deleted", "settlement_deleted", "group_deleted"].includes(type),
  Recurring: (type: string) => type.startsWith("recurring_"),
};
type Kind = keyof typeof kinds;

function iconFor(type: string): IconName {
  if (type.endsWith("_deleted") && type !== "comment_deleted" || type === "friend_removed") return "delete";
  if (["expense_updated", "group_updated", "friend_updated"].includes(type)) return "edit";
  if (type === "expense_restored") return "restore_from_trash";
  if (type === "group_archived") return "archive";
  if (type === "friend_added") return "person_add";
  if (type === "data_imported") return "file_download";
  if (type.startsWith("settlement_")) return "payments";
  if (type.startsWith("comment_")) return "chat_bubble_outline";
  if (type.startsWith("group_") || type.startsWith("member_")) return "people";
  return type.startsWith("recurring_") ? "repeat" : "receipt_long";
}

const timeOf = (timestamp: string) =>
  new Date(timestamp).toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" });

export function ActivityFeed() {
  const { groups, friends } = useQuery<Bootstrap>("get_bootstrap");
  const [query, setQuery] = useState("");
  const [kind, setKind] = useState<Kind>("All");
  const [group, setGroup] = useState("");
  const [friend, setFriend] = useState("");
  const { error, attempt, dismiss } = useAttempt();

  const items = useQuery<Activity[]>("list_activity", {
    group_id: group || null, friend_id: friend || null, query: query.trim() || null, limit: 200,
  }).filter((item) => kinds[kind](item.activity_type)).sort((a, b) => b.timestamp.localeCompare(a.timestamp));
  const restorable = new Set(
    useQuery<Expense[]>("list_expenses", { include_deleted: true }).filter((e) => e.is_deleted).map((e) => e.id),
  );
  const groupName = (id: string | null) => groups.find((summary) => summary.group.id === id)?.group.name;
  const filtered = query.trim() !== "" || kind !== "All" || group !== "" || friend !== "";
  const clear = () => {
    setQuery("");
    setKind("All");
    setGroup("");
    setFriend("");
  };

  return (
    <Page title="Activity" tab>
      <Field label="Search activity" value={query} onInput={setQuery} onPage quiet leading="search" type="search" />
      <div class="chips scroll" style="margin-top:12px">
        {(Object.keys(kinds) as Kind[]).map((name) => (
          <Chip key={name} selected={kind === name} onClick={() => setKind(name)}>{name}</Chip>
        ))}
        <MenuChip
          label={groupName(group) ?? "Group"} active={group !== ""} value={group} onSelect={setGroup}
          options={[["", "All groups"], ...groups.map((summary) => [summary.group.id, summary.group.name] as [string, string])]}
        />
        <MenuChip
          label={friends.find(({ user }) => user.id === friend)?.user.name ?? "Friend"} active={friend !== ""} value={friend}
          onSelect={setFriend} options={[["", "All friends"], ...friends.map(({ user }) => [user.id, user.name] as [string, string])]}
        />
      </div>
      <ErrorBanner message={error} onDismiss={dismiss} />
      {items.length === 0 && (
        <Empty
          icon="history" title={filtered ? "Nothing matches" : "No activity yet"}
          subtitle={filtered ? "Try a different search or filter." : "Every expense, payment and change is listed here as it happens."}
          action={filtered ? { label: "Clear filters", onClick: clear } : undefined}
        />
      )}
      {groupBy(items, (item) => dayOf(item.timestamp)).map(([day, entries]) => (
        <Section key={day} title={friendlyDate(day)}>
          <Card>
            {entries.map((item) => (
              <ActivityRow
                key={item.id} item={item} groupName={groupName(item.group_id)}
                onRestore={item.activity_type === "expense_deleted" && item.expense_id && restorable.has(item.expense_id)
                  ? () => attempt(() => {
                    run("restore_expense", { id: item.expense_id });
                    say("Expense restored");
                  })
                  : undefined}
              />
            ))}
          </Card>
        </Section>
      ))}
    </Page>
  );
}

function ActivityRow({ item, groupName, onRestore }: { item: Activity; groupName?: string; onRestore?: () => void }) {
  // A payment only moves an existing balance, so it gets no plus or minus of its own.
  const impact = item.settlement_id ? 0 : item.user_net_impact_minor ?? 0;
  const row = (
    <Row
      title={<span class="wrap">{item.summary}</span>}
      subtitle={joined(timeOf(item.timestamp), groupName)}
      href={item.expense_id ? `/expense/${item.expense_id}` : item.group_id && groupName ? `/groups/${item.group_id}` : undefined}
      leading={<Tile icon={iconFor(item.activity_type)} />}
      trailing={!onRestore && impact !== 0 && item.currency && (
        <span class={impact > 0 ? "amount owed" : "amount owe"}>{impact > 0 && "+"}{money(impact, item.currency)}</span>
      )}
    />
  );
  if (!onRestore) return row;
  return <div class="row-with-action">{row}<button type="button" class="text-button" onClick={onRestore}>Restore</button></div>;
}
