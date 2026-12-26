import { useState } from "preact/hooks";
import { useQuery } from "../engine.ts";
import { currencyCodes, currencyLabel, friendlyDate, joined, money, parseAmount } from "../format.ts";
import { allCategories, categories, Icon } from "../icons.tsx";
import type { Bootstrap, Category, Expense } from "../types.ts";
import {
  Button, Card, Choices, DateField, Empty, Field, IconButton, Page, Section, SwitchRow,
} from "../ui.tsx";
import { ExpenseRow, usePeople } from "./expense-row.tsx";

const blank = {
  query: "", group: "", friend: "", category: "" as Category | "", currency: "", from: "", to: "", least: "", most: "", deleted: false,
};

export function Search({ start }: { start: URLSearchParams }) {
  const boot = useQuery<Bootstrap>("get_bootstrap");
  const people = usePeople();
  const [showFilters, setShowFilters] = useState(false);
  const [form, setForm] = useState({ ...blank, group: start.get("group") ?? "", friend: start.get("friend") ?? "" });
  const set = (next: Partial<typeof blank>) => setForm({ ...form, ...next });

  const currency = form.currency || boot.settings.default_currency;
  const limit = (text: string) => (text.trim() ? parseAmount(text, currency) : null);
  const limited = limit(form.least) !== null || limit(form.most) !== null;
  const found = useQuery<Expense[]>("search_expenses", {
    query: form.query.trim() || null, group_id: form.group || null, friend_id: form.friend || null, category: form.category || null,
    // An amount only means something in one currency.
    currency: form.currency || (limited ? currency : null), start_date: form.from || null, end_date: form.to || null,
    min_amount_minor: limit(form.least), max_amount_minor: limit(form.most), include_deleted: form.deleted,
  });

  const { query, ...filters } = form;
  const active = Object.values(filters).filter(Boolean).length;
  const groupNames = new Map(boot.groups.map(({ group }) => [group.id, group.name]));
  const totals = new Map<string, number>();
  for (const expense of found) {
    if (!expense.is_deleted) totals.set(expense.currency, (totals.get(expense.currency) ?? 0) + expense.total_minor);
  }

  return (
    <Page title="Search" actions={
      <IconButton
        icon="filter_list" label={active ? `Filters, ${active} on` : "Filters"} onClick={() => setShowFilters(!showFilters)}
      />
    }>
      <Field
        label="Description, note or person" value={query} onInput={(text) => set({ query: text })} onPage quiet leading="search"
        type="search" autofocus
      />
      {active > 0 && !showFilters && (
        <button type="button" class="text-button" onClick={() => setShowFilters(true)}>
          {active === 1 ? "1 filter is on" : `${active} filters are on`}
        </button>
      )}
      {showFilters && (
        <div class="card form" style="margin-top:12px">
          <div class="fields">
            <Pick
              label="Group" none="Any" value={form.group} onSelect={(group) => set({ group })}
              options={boot.groups.map(({ group }) => [group.id, group.name])}
            />
            <Pick
              label="With" none="Anyone" value={form.friend} onSelect={(friend) => set({ friend })}
              options={boot.friends.map(({ user }) => [user.id, user.name])}
            />
          </div>
          <Choices
            scroll options={[{ value: "", label: "Any category" }, ...allCategories.map((value) => ({ value, ...categories[value] }))]}
            selected={form.category} onSelect={(category) => set({ category: category as Category | "" })}
          />
          <Choices
            scroll selected={form.currency} onSelect={(code) => set({ currency: code })}
            options={[
              { value: "", label: "Any currency" },
              ...currencyCodes(boot.currencies, boot.settings.default_currency).map((value) => ({ value, label: currencyLabel(value) })),
            ]}
          />
          <div class="fields">
            <DateField label="From" value={form.from} onChange={(from) => set({ from })} />
            <DateField label="To" value={form.to} onChange={(to) => set({ to })} />
          </div>
          <div class="fields">
            <Field label={`At least (${currency})`} value={form.least} onInput={(least) => set({ least })} inputMode="decimal" />
            <Field label={`At most (${currency})`} value={form.most} onInput={(most) => set({ most })} inputMode="decimal" />
          </div>
          <div class="flush"><SwitchRow title="Include deleted" checked={form.deleted} onChange={(deleted) => set({ deleted })} /></div>
          <div class="buttons">
            <Button secondary onClick={() => setForm(blank)}>Clear</Button>
            <Button onClick={() => setShowFilters(false)}>Show results</Button>
          </div>
        </div>
      )}
      {found.length === 0
        ? (
          <Empty
            icon="search_off" title="No expenses found"
            subtitle={query.trim() || active ? "Try fewer words or clear the filters." : "Expenses you add can be searched here."}
            action={query.trim() || active ? { label: "Clear search", onClick: () => setForm(blank) } : undefined}
          />
        )
        : (
          <Section title={found.length === 1 ? "1 expense" : `${found.length} expenses`}>
            <p class="muted small" style="padding:0 4px 12px">{[...totals].map(([code, minor]) => money(minor, code)).join(" + ")}</p>
            <Card>
              {found.map((expense) => (
                <ExpenseRow
                  key={expense.id} expense={expense} people={people}
                  context={joined(friendlyDate(expense.date), expense.group_id && groupNames.get(expense.group_id))}
                />
              ))}
            </Card>
          </Section>
        )}
    </Page>
  );
}

function Pick({ label, none, value, options, onSelect }: {
  label: string;
  none: string;
  value: string;
  options: string[][];
  onSelect: (value: string) => void;
}) {
  return (
    <label class="field picker">
      <span class="field-main">
        <span class="date-value clip">{options.find(([id]) => id === value)?.[1] ?? none}</span>
        <span class="date-label">{label}</span>
      </span>
      <Icon name="expand_more" />
      <select value={value} onChange={(event) => onSelect(event.currentTarget.value)}>
        <option value="">{none}</option>
        {options.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
      </select>
    </label>
  );
}
