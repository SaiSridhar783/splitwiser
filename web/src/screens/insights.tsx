import { useState } from "preact/hooks";
import { run, useQuery } from "../engine.ts";
import { addMonths, currencyCodes, currencyLabel, money, monthTitle, shortMonth, today } from "../format.ts";
import { categories, type IconName } from "../icons.tsx";
import { download } from "../share-out.ts";
import type { Bootstrap, ExportFile, Insights as Report } from "../types.ts";
import { Card, Chip, Choices, DateField, Empty, IconButton, Meter, Page, Section, Tile } from "../ui.tsx";
import { MenuChip } from "./menu-chip.tsx";

const MONTHS_SHOWN = 6;
const PEOPLE_SHOWN = 8;

const periods = {
  "All time": () => [null, null],
  "This month": () => [`${today().slice(0, 7)}-01`, today()],
  "3 months": () => [addMonths(today(), -3), today()],
  "This year": () => [`${today().slice(0, 4)}-01-01`, today()],
} satisfies Record<string, () => (string | null)[]>;
type Period = keyof typeof periods;

export function Insights({ start }: { start: URLSearchParams }) {
  const { groups, currencies, settings } = useQuery<Bootstrap>("get_bootstrap");
  const [group, setGroup] = useState(start.get("group") ?? "");
  const chosen = groups.find((summary) => summary.group.id === group)?.group;
  const [currency, setCurrency] = useState(chosen?.default_currency ?? settings.default_currency);
  const [period, setPeriod] = useState<Period | null>("All time");
  const [custom, setCustom] = useState({ from: "", to: "" });
  const [everyone, setEveryone] = useState(false);

  const [from, to] = period ? periods[period]() : [custom.from || null, custom.to || null];
  const backwards = from && to && from > to;
  const report = useQuery<Report>("get_insights", {
    group_id: group || null, currency, start_date: backwards ? null : from, end_date: backwards ? null : to,
  });
  const cost = (minor: number) => money(minor, report.currency);
  const save = () => {
    const file = run<ExportFile>("export_csv", { group_id: group || null, include_deleted: false });
    download(file.filename, file.mime_type, file.content);
  };

  return (
    <Page title="Insights" actions={<IconButton icon="file_download" label="Save as CSV" onClick={save} />}>
      <div class="chips scroll">
        <MenuChip
          label={chosen?.name ?? "All groups"} active={group !== ""} value={group} onSelect={setGroup}
          options={[["", "All groups"], ...groups.map((summary) => [summary.group.id, summary.group.name] as [string, string])]}
        />
        <MenuChip
          label={currencyLabel(currency)} active={false} value={currency} onSelect={setCurrency}
          options={currencyCodes(currencies, currency).map((code) => [code, currencyLabel(code)])}
        />
        {(Object.keys(periods) as Period[]).map((name) => (
          <Chip key={name} selected={period === name} onClick={() => setPeriod(name)}>{name}</Chip>
        ))}
        <Chip selected={period === null} onClick={() => setPeriod(null)}>Custom</Chip>
      </div>
      {period === null && (
        <div class="fields" style="margin-top:12px">
          <DateField label="From" value={custom.from} onChange={(day) => setCustom({ ...custom, from: day })} />
          <DateField label="To" value={custom.to} onChange={(day) => setCustom({ ...custom, to: day })} />
        </div>
      )}
      {backwards && <p class="page-note danger">Start date cannot be after end date.</p>}
      {report.expense_count === 0
        ? <Empty icon="bar_chart" title="Nothing spent here" subtitle="Choose a longer period or another group." />
        : (
          <>
            <Months key={`${group} ${currency} ${from} ${to}`} report={report} everyone={everyone} cost={cost} onEveryone={setEveryone} />
            <Section title="Where it went">
              <Ranked cost={cost} rows={report.category_breakdown.map((entry) => ({
                label: categories[entry.category].label, icon: categories[entry.category].icon,
                amount: everyone ? entry.total_minor : entry.your_share_minor,
              }))} />
            </Section>
            {report.member_totals.length > 1 && (
              <Section title="Who paid, who used"><People report={report} cost={cost} /></Section>
            )}
            {!group && report.group_totals.length > 1 && (
              <Section title="By group">
                <Ranked cost={cost} rows={report.group_totals.map((entry) => ({
                  label: entry.group_id ? entry.name : "No group", amount: everyone ? entry.total_minor : entry.your_share_minor,
                }))} />
              </Section>
            )}
          </>
        )}
    </Page>
  );
}

type Month = Report["monthly_trend"][number];

/** Fills in months with no spending, so equal gaps on the chart always mean equal time. */
export function continuousMonths(points: Month[], limit = MONTHS_SHOWN): Month[] {
  const known = new Map(points.map((point) => [point.month, point]));
  const last = [...known.keys()].sort().at(-1);
  if (!last) return [];
  const first = [...known.keys()].sort()[0]!;
  const months: Month[] = [];
  for (let month = last; month >= first && months.length < limit; month = addMonths(`${month}-01`, -1).slice(0, 7)) {
    months.unshift(known.get(month) ?? { month, total_spent_minor: 0, your_share_minor: 0, you_paid_minor: 0 });
  }
  return months;
}

type Cost = (minor: number) => string;

function Months({ report, everyone, cost, onEveryone }: {
  report: Report;
  everyone: boolean;
  cost: Cost;
  onEveryone: (everyone: boolean) => void;
}) {
  const months = continuousMonths(report.monthly_trend);
  const [picked, setPicked] = useState(months.length - 1);
  const at = Math.min(picked, months.length - 1);
  const month = months[at];
  if (!month) return null;
  const value = (point: Month) => (everyone ? point.total_spent_minor : point.your_share_minor);
  const before = at > 0 ? value(months[at - 1]!) : 0;
  const change = before > 0 ? Math.round(((value(month) - before) * 100) / before) : null;
  const most = Math.max(1, ...months.map(value));
  return (
    <div class="card" style="margin-top:16px">
      <div class="summary">
        <Choices
          options={[{ value: "yours", label: "Your share" }, { value: "all", label: "Everyone" }]}
          selected={everyone ? "all" : "yours"} onSelect={(choice) => onEveryone(choice === "all")}
        />
        <div style="margin-top:8px" aria-live="polite">
          <div class="muted small">{monthTitle(month.month)}</div>
          <div class="headline">{cost(value(month))}</div>
          <div class="muted small">
            {change === null
              ? "Nothing to compare with the month before"
              : change === 0
              ? "Same as the month before"
              : change > 0 ? `${change}% more than the month before` : `${-change}% less than the month before`}
          </div>
        </div>
        {months.length > 1 && (
          <div class="columns">
            {months.map((point, index) => (
              <button
                key={point.month} type="button" aria-pressed={index === at} onClick={() => setPicked(index)}
                aria-label={`${monthTitle(point.month)}, ${cost(value(point))}`} title={cost(value(point))}
              >
                <span class="column"><i style={{ height: `${Math.max(1.2, (value(point) / most) * 100)}%` }} /></span>
                <span class="column-label">{shortMonth(point.month)}</span>
              </button>
            ))}
          </div>
        )}
        <p class="muted small">
          {cost(everyone ? report.total_spent_minor : report.your_total_share_minor)} over the whole period,{" "}
          {report.expense_count} expenses. You paid {cost(report.your_total_paid_minor)} of it up front.
        </p>
      </div>
    </div>
  );
}

/** Largest first, one colour: length already says everything the colour could. */
function Ranked({ rows, cost }: { rows: { label: string; amount: number; icon?: IconName }[]; cost: Cost }) {
  const sorted = rows.filter((row) => row.amount > 0).sort((a, b) => b.amount - a.amount);
  const total = sorted.reduce((sum, row) => sum + row.amount, 0);
  if (!sorted[0]) return <Card padded><p class="muted small">None of this was yours.</p></Card>;
  return (
    <Card>
      <div class="ranked">
        {sorted.map((row) => (
          <div key={row.label}>
            {row.icon && <Tile icon={row.icon} />}
            <div class="grow">
              <div class="ranked-line"><span>{row.label}</span><span class="row-amount">{cost(row.amount)}</span></div>
              <div class="ranked-line">
                <Meter fraction={row.amount / sorted[0]!.amount} tone="ink" />
                <span class="ranked-part">{Math.round((row.amount * 100) / total) || "<1"}%</span>
              </div>
            </div>
          </div>
        ))}
      </div>
    </Card>
  );
}

function People({ report, cost }: { report: Report; cost: Cost }) {
  const people = report.member_totals.slice(0, PEOPLE_SHOWN);
  const most = Math.max(1, ...people.flatMap((person) => [person.paid_minor, person.owed_minor]));
  const bar = (minor: number, color: string) => (
    <div class="paired">
      <span><i style={{ width: `${(minor / most) * 100}%`, background: color }} /></span>
      <span class="ranked-part">{cost(minor)}</span>
    </div>
  );
  return (
    <Card>
      <div class="summary people-bars">
        <div class="legend">
          <span><i class="dot" style="background:var(--ink)" />Paid up front</span>
          <span><i class="dot" style="background:var(--faint)" />Share of the costs</span>
        </div>
        {people.map((person) => (
          <div key={person.user_id}>
            <div class="ranked-line">{person.name}</div>
            {bar(person.paid_minor, "var(--ink)")}
            {bar(person.owed_minor, "var(--faint)")}
          </div>
        ))}
      </div>
    </Card>
  );
}
