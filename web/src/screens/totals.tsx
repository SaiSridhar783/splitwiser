import { useState } from "preact/hooks";
import { useQuery } from "../engine.ts";
import { firstName, money, monthTitle, nameOf, type People, shown, today } from "../format.ts";
import { link } from "../router.ts";
import type { GroupDetail, GroupTotals } from "../types.ts";
import { Avatar, Card, Choices, Chevron, Empty, personColor, Row, SplitBar, Tile } from "../ui.tsx";
import { ME } from "./expense-row.tsx";

const ALL = "all";

/** What the group spent and your part in it, since the start or in one month. */
export function Totals({ detail, people }: { detail: GroupDetail; people: People }) {
  const [period, setPeriod] = useState(ALL);
  const id = detail.group.id;
  const all = useQuery<GroupTotals[]>("get_group_totals", { id, month: period === ALL ? null : period });
  const months = [...new Set([...detail.expenses, ...detail.settlements].map((entry) => entry.date.slice(0, 7)))].sort().reverse();
  const label = (month: string) => {
    const title = monthTitle(month);
    return month.startsWith(today().slice(0, 4)) ? title.split(" ")[0]! : title;
  };
  if (months.length === 0) {
    return <Empty icon="bar_chart" title="No totals yet" subtitle="They appear with the first expense." />;
  }
  return (
    <div class="stack totals">
      <Choices
        options={[{ value: ALL, label: "All time" }, ...months.map((month) => ({ value: month, label: label(month) }))]}
        selected={period} onSelect={setPeriod} scroll
      />
      {all.map((totals) => <CurrencyTotals key={totals.currency} totals={totals} people={people} />)}
      <Card>
        <Row title="Charts for this group" href={link("/insights", { group: id })} leading={<Tile icon="insights" />} trailing={<Chevron />} />
      </Card>
    </div>
  );
}

function CurrencyTotals({ totals, people }: { totals: GroupTotals; people: People }) {
  const amount = (minor: number) => money(minor, totals.currency, { absolute: true });
  const change = totals.balance_change_minor;
  const payers = totals.members.filter((member) => member.paid_minor > 0);
  return (
    <Card>
      <div class="summary">
        <p class="muted">Total group spending</p>
        <p class="big-number">{shown({ ...totals, amount_minor: totals.spent_minor })}</p>
        <SplitBar
          parts={payers.map((member) => ({
            id: member.user_id, amount: member.paid_minor, color: personColor(people.get(member.user_id)?.avatar_color),
          }))}
          label={`Who paid: ${payers.map((member) => `${nameOf(member.user_id, ME, people)} ${amount(member.paid_minor)}`).join(", ")}`}
        />
        <dl class="lines">
          <dt>You paid for</dt><dd>{amount(totals.you_paid_minor)}</dd>
          <dt>Your share</dt><dd>{amount(totals.your_share_minor)}</dd>
          <dt>Payments you made</dt><dd>{amount(totals.payments_made_minor)}</dd>
          <dt>Payments you received</dt><dd>{amount(totals.payments_received_minor)}</dd>
          <dt class="strong">Change in your balance</dt>
          <dd class={`strong ${change > 0 ? "owed" : change < 0 ? "owe" : ""}`}>{change > 0 ? "+" : change < 0 ? "−" : ""}{amount(change)}</dd>
        </dl>
      </div>
      {totals.members.map((member) => (
        <Row
          key={member.user_id} title={firstName(nameOf(member.user_id, ME, people))} subtitle={`Share ${amount(member.share_minor)}`}
          leading={<Avatar name={people.get(member.user_id)?.name ?? ""} color={people.get(member.user_id)?.avatar_color} />}
          trailing={<span class="balance"><span class="amount">{amount(member.paid_minor)}</span><span class="balance-label">paid</span></span>}
        />
      ))}
    </Card>
  );
}
