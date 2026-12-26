import type { ComponentChildren } from "preact";
import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import { type Draft, type Line, newLine, resolve, type Resolved, saveDraft, startDraft, toggle, togglePerson, chooseGroup } from "../draft.ts";
import { run, useQuery } from "../engine.ts";
import { addMonths, firstName, friendlyDate, money, nameOf, plainAmount, symbolOf, today, type People } from "../format.ts";
import { allCategories, categories, Icon } from "../icons.tsx";
import { back, goInstead } from "../router.ts";
import { deleteReceipt, saveReceipt, useReceipt } from "../receipts.ts";
import type { Bootstrap, Category, Frequency, SplitMode, User } from "../types.ts";
import {
  AddPerson, Avatar, Button, Card, Chip, Chips, Choices, DateField, ErrorBanner, Field, IconButton, messageOf, Notice, Page,
  personColor, SplitBar, TextArea, useAttempt,
} from "../ui.tsx";
import { AmountField } from "./amount-field.tsx";
import { ME, usePeople } from "./expense-row.tsx";
import { findOrAddPerson, splitModes } from "./groups.tsx";
import { frequencies } from "./plan-rows.tsx";

type SectionName = "with" | "payer" | "split" | "category" | "repeats" | "notes" | "receipt";

export function ExpenseForm({ expenseId, query }: { expenseId: string | null; query: URLSearchParams }) {
  const boot = useQuery<Bootstrap>("get_bootstrap");
  const [draft, setDraft] = useState(() => startDraft(query, expenseId));
  const members = useMemo(
    () => (draft.group ? run<{ members: User[] }>("get_group_detail", { id: draft.group }).members : []), [draft.group],
  );
  const people = usePeople(members);
  const plainStart = !expenseId && !["group", "friend", "quick", "again"].some((key) => query.has(key));
  const [open, setOpen] = useState<SectionName | null>(plainStart ? "with" : null);
  const { error, busy, attempt, dismiss } = useAttempt();

  // Photos added while this form is open, so that the ones not kept can be thrown away.
  const originalReceipt = useRef(draft.receipt);
  const added = useRef<string[]>([]);
  const saved = useRef<string | null>(null);
  useEffect(() => () => {
    added.current.filter((photo) => photo !== saved.current).forEach((photo) => void deleteReceipt(photo));
  }, []);

  const change = (next: Partial<Draft>) => {
    dismiss();
    setDraft((current) => ({ ...current, ...next }));
  };
  useEffect(() => {
    if (draft.categoryChosen || !draft.description.trim()) return;
    const wait = setTimeout(() => {
      const { category } = run<{ category: Category | null }>("suggest_category", { description: draft.description });
      setDraft((current) => (current.categoryChosen ? current : { ...current, category: category ?? "general" }));
    }, 250);
    return () => clearTimeout(wait);
  }, [draft.description, draft.categoryChosen]);

  const preview = useMemo((): Resolved | string | null => {
    // Nothing typed yet is not a mistake.
    if (draft.mode !== "itemized" && !draft.amount.trim()) return null;
    try {
      return resolve(draft);
    } catch (problem) {
      return messageOf(problem);
    }
  }, [draft]);

  const save = () =>
    attempt(() => {
      const id = saveDraft(draft);
      saved.current = draft.repeats ? null : draft.receipt;
      const old = originalReceipt.current;
      if (draft.id && old && old !== draft.receipt) void deleteReceipt(old);
      if (draft.id || !id) back();
      else goInstead(`/expense/${id}`);
    });

  const section = (name: SectionName) => ({ open: open === name, onToggle: () => setOpen(open === name ? null : name) });
  const byItem = draft.mode === "itemized";
  const total = typeof preview === "object" && preview ? preview.total : 0;

  return (
    <Page
      title={draft.id ? "Edit expense" : draft.repeats ? "New recurring bill" : "New expense"} close
      footer={
        <Button onClick={save} disabled={busy}>
          {draft.id ? "Save changes" : draft.repeats ? "Save recurring bill" : "Save expense"}
        </Button>
      }
    >
      <ErrorBanner message={error} onDismiss={dismiss} />
      {draft.notice && <Notice onDismiss={() => change({ notice: null })}>{draft.notice}</Notice>}
      <AmountField
        amount={byItem ? (total ? plainAmount(total, draft.currency) : "") : draft.amount} readOnly={byItem}
        onAmount={(amount) => change({ amount })} currency={draft.currency} onCurrency={(currency) => change({ currency })}
        currencies={boot.currencies} caption={byItem ? "Adds up from the items below" : undefined}
      />
      <div class="stack">
        <Field
          label="What was it for?" value={draft.description} onInput={(description) => change({ description })} onPage quiet
          leading={categories[draft.category].icon} autocapitalize="sentences"
        />
        <Card>
          <FormRow label="With" value={withSummary(draft, people, boot)} {...section("with")}>
            <WithEditor draft={draft} boot={boot} onChange={setDraft} attempt={attempt} />
          </FormRow>
          <FormRow label="Paid by" value={payerSummary(draft, people)} {...section("payer")}>
            <PayerEditor draft={draft} people={people} onChange={change} />
          </FormRow>
          <FormRow label="Split" value={splitSummary(draft)} {...section("split")}>
            <SplitEditor draft={draft} people={people} onChange={change} />
          </FormRow>
          <Preview preview={preview} currency={draft.currency} people={people} />
        </Card>
        <Card>
          <label class="form-row">
            <span class="muted">{draft.repeats ? "First due" : "Date"}</span>
            <b>{friendlyDate(draft.date)}</b>
            <span class="faint"><Icon name="expand_more" size={20} /></span>
            <input
              type="date" class="over" value={draft.date} onClick={(event) => event.currentTarget.showPicker?.()}
              onChange={(event) => change({ date: event.currentTarget.value || today() })}
            />
          </label>
          <FormRow label="Category" value={categories[draft.category].label} {...section("category")}>
            <Choices
              options={allCategories.map((value) => ({ value, ...categories[value] }))} selected={draft.category}
              onSelect={(category) => {
                change({ category, categoryChosen: true });
                setOpen(null);
              }}
            />
          </FormRow>
          {!draft.id && (
            <FormRow label="Repeats" value={repeatSummary(draft)} {...section("repeats")}>
              <RepeatEditor draft={draft} onChange={change} />
            </FormRow>
          )}
          <FormRow label="Notes" value={draft.notes.trim() || "None"} {...section("notes")}>
            <TextArea label="Anything worth remembering" value={draft.notes} onInput={(notes) => change({ notes })} />
          </FormRow>
          {!draft.repeats && (
            <FormRow label="Receipt" value={draft.receipt ? "Photo added" : "None"} {...section("receipt")}>
              <ReceiptEditor
                receipt={draft.receipt} onRemove={() => change({ receipt: null })}
                onPick={(file) => attempt(async () => {
                  const receipt = await saveReceipt(file);
                  added.current.push(receipt);
                  change({ receipt });
                })}
              />
            </FormRow>
          )}
        </Card>
      </div>
    </Page>
  );
}

// One-line answers

const short = (id: string, people: People) => firstName(nameOf(id, ME, people));

function withSummary(draft: Draft, people: People, boot: Bootstrap): string {
  if (draft.group) return boot.groups.find(({ group }) => group.id === draft.group)?.group.name ?? "Group";
  const names = draft.people.filter((id) => id !== ME).map((id) => short(id, people));
  if (names.length === 0) return "Just you";
  return names.length <= 2 ? names.join(" and ") : `${names[0]} and ${names.length - 1} others`;
}

function payerSummary(draft: Draft, people: People): string {
  if (!draft.severalPaid) return short(draft.payer, people);
  const count = Object.values(draft.paid).filter((text) => text.trim()).length;
  return count === 1 ? "1 person" : `${count} people`;
}

function splitSummary(draft: Draft): string {
  const everyone = draft.people.every((person) => draft.sharing.includes(person));
  return draft.mode === "equal" && !everyone
    ? `Equally, ${draft.sharing.length} of ${draft.people.length}`
    : splitModes[draft.mode];
}

function repeatSummary(draft: Draft): string {
  if (!draft.repeats) return "Never";
  return draft.until ? `${frequencies[draft.repeats]} until ${friendlyDate(draft.until)}` : frequencies[draft.repeats];
}

// Editors

/** Label, current answer, and the editor underneath when open. */
function FormRow({ label, value, open, onToggle, children }: {
  label: string;
  value: string;
  open: boolean;
  onToggle: () => void;
  children: ComponentChildren;
}) {
  return (
    <div class="form-section">
      <button type="button" class="form-row" aria-expanded={open} onClick={onToggle}>
        <span class="muted">{label}</span>
        <b>{value}</b>
        <span class="faint"><Icon name={open ? "expand_less" : "expand_more"} size={20} /></span>
      </button>
      {open && <div class="form-editor">{children}</div>}
    </div>
  );
}

function WithEditor({ draft, boot, onChange, attempt }: {
  draft: Draft;
  boot: Bootstrap;
  onChange: (update: (draft: Draft) => Draft) => void;
  attempt: (action: () => unknown) => void;
}) {
  const groups = boot.groups.map(({ group }) => group).filter((group) => !group.is_archived || group.id === draft.group);
  const friends = boot.friends.map((friend) => friend.user);
  return (
    <>
      {groups.length > 0 && (
        <Choices
          scroll options={[{ value: "", label: "No group" }, ...groups.map((group) => ({ value: group.id, label: group.name }))]}
          selected={draft.group ?? ""} onSelect={(group) => onChange((current) => chooseGroup(current, group || null))}
        />
      )}
      {!draft.group && (
        <>
          {friends.length > 0 && (
            <Chips>
              {friends.map((friend) => (
                <Chip
                  key={friend.id} selected={draft.people.includes(friend.id)}
                  leading={<Avatar name={friend.name} color={friend.avatar_color} size={24} />}
                  onClick={() => onChange((current) => togglePerson(current, friend.id))}
                >
                  {friend.name}
                </Chip>
              ))}
            </Chips>
          )}
          <AddPerson onAdd={(name) => attempt(() => {
            const person = findOrAddPerson(name, friends);
            onChange((current) => (current.people.includes(person.id) ? current : togglePerson(current, person.id)));
          })} />
        </>
      )}
    </>
  );
}

function PersonLine({ id, people, children }: { id: string; people: People; children: ComponentChildren }) {
  const user = people.get(id);
  return (
    <label class="pick">
      <Avatar name={user?.name ?? ""} color={user?.avatar_color} size={32} />
      <span>{nameOf(id, ME, people)}</span>
      {children}
    </label>
  );
}

function MoneyInput({ value, onInput, currency, label, signed }: {
  value: string | undefined;
  onInput: (value: string) => void;
  currency: string;
  label: string;
  signed?: boolean;
}) {
  return (
    <span class="small-input wide">
      {symbolOf(currency).trim()}
      {/* The decimal pad has no minus key on many keyboards. */}
      <input
        aria-label={label} placeholder="0" autocomplete="off" inputMode={signed ? "text" : "decimal"} value={value ?? ""}
        onInput={(event) => onInput(event.currentTarget.value)}
      />
    </span>
  );
}

type EditorProps = { draft: Draft; people: People; onChange: (next: Partial<Draft>) => void };

function PayerEditor({ draft, people, onChange }: EditorProps) {
  const name = (id: string) => people.get(id)?.name ?? "";
  return (
    <>
      {draft.severalPaid
        ? draft.people.map((id) => (
          <PersonLine key={id} id={id} people={people}>
            <MoneyInput
              label={`Paid by ${name(id)}`} value={draft.paid[id]} currency={draft.currency}
              onInput={(text) => onChange({ paid: { ...draft.paid, [id]: text } })}
            />
          </PersonLine>
        ))
        : (
          <Chips>
            {draft.people.map((id) => (
              <Chip
                key={id} selected={draft.payer === id} onClick={() => onChange({ payer: id })}
                leading={<Avatar name={name(id)} color={people.get(id)?.avatar_color} size={24} />}
              >
                {short(id, people)}
              </Chip>
            ))}
          </Chips>
        )}
      {draft.people.length > 1 && (
        <Switch
          label="More than one person paid" checked={draft.severalPaid}
          onChange={(severalPaid) => onChange({
            severalPaid,
            paid: severalPaid && Object.keys(draft.paid).length === 0 && draft.amount ? { [draft.payer]: draft.amount } : draft.paid,
          })}
        />
      )}
    </>
  );
}

const Switch = ({ label, checked, onChange }: { label: string; checked: boolean; onChange: (checked: boolean) => void }) => (
  <label class="pick">
    <span class="grow">{label}</span>
    <input type="checkbox" role="switch" class="switch" checked={checked} onChange={(event) => onChange(event.currentTarget.checked)} />
  </label>
);

function SplitEditor(props: EditorProps) {
  const { draft, people, onChange } = props;
  const name = (id: string) => people.get(id)?.name ?? "";
  const step = (id: string, by: number) =>
    onChange({ weights: { ...draft.weights, [id]: String(Math.max(0, (Number(draft.weights[id]) || 0) + by)) } });
  return (
    <>
      <Choices
        options={(Object.keys(splitModes) as SplitMode[]).map((value) => ({ value, label: splitModes[value] }))}
        selected={draft.mode} onSelect={(mode) => onChange({ mode })}
      />
      {draft.mode === "adjustment" && (
        <p class="muted small">Split equally, then add to or take from anyone's part. Use a minus sign for less.</p>
      )}
      {draft.mode === "itemized"
        ? <ItemsEditor {...props} />
        : draft.people.map((id) => (
          <PersonLine key={id} id={id} people={people}>
            {draft.mode === "equal" && (
              <input
                type="checkbox" class="checkbox" checked={draft.sharing.includes(id)}
                onChange={() => onChange({ sharing: toggle(draft.sharing, id) })}
              />
            )}
            {draft.mode === "exact" && (
              <MoneyInput
                label={`Amount for ${name(id)}`} value={draft.exact[id]} currency={draft.currency}
                onInput={(text) => onChange({ exact: { ...draft.exact, [id]: text } })}
              />
            )}
            {draft.mode === "percent" && (
              <span class="small-input">
                <input
                  aria-label={`Percentage for ${name(id)}`} placeholder="0" inputMode="decimal" autocomplete="off"
                  value={draft.percent[id] ?? ""}
                  onInput={(event) => onChange({ percent: { ...draft.percent, [id]: event.currentTarget.value } })}
                />
                %
              </span>
            )}
            {draft.mode === "shares" && (
              <span class="stepper">
                <IconButton icon="remove" label={`Fewer shares for ${name(id)}`} onClick={() => step(id, -1)} />
                <b>{draft.weights[id] || "0"}</b>
                <IconButton icon="add" label={`More shares for ${name(id)}`} onClick={() => step(id, 1)} />
              </span>
            )}
            {draft.mode === "adjustment" && (
              <MoneyInput
                label={`Adjustment for ${name(id)}`} value={draft.adjustments[id]} currency={draft.currency} signed
                onInput={(text) => onChange({ adjustments: { ...draft.adjustments, [id]: text } })}
              />
            )}
          </PersonLine>
        ))}
    </>
  );
}

function ItemsEditor({ draft, people, onChange }: EditorProps) {
  const edit = (key: string, next: Partial<Line>) =>
    onChange({ lines: draft.lines.map((line) => (line.key === key ? { ...line, ...next } : line)) });
  return (
    <>
      <p class="muted small">Pick who had each item. Tax, tip and discount are shared in proportion.</p>
      {draft.lines.map((line, index) => (
        <div key={line.key} class="item">
          <div class="beside">
            <Field label={`Item ${index + 1}`} value={line.name} onInput={(name) => edit(line.key, { name })} quiet />
            {draft.lines.length > 1 && (
              <IconButton
                icon="delete" label={`Remove item ${index + 1}`}
                onClick={() => onChange({ lines: draft.lines.filter((other) => other.key !== line.key) })}
              />
            )}
          </div>
          <div class="item-numbers">
            <Field label="Qty" value={line.quantity} onInput={(quantity) => edit(line.key, { quantity })} inputMode="numeric" />
            <Field
              label="Line total" value={line.amount} onInput={(amount) => edit(line.key, { amount })} inputMode="decimal"
              prefix={symbolOf(draft.currency)}
            />
          </div>
          <Chips>
            {draft.people.map((id) => (
              <Chip key={id} selected={line.people.includes(id)} onClick={() => edit(line.key, { people: toggle(line.people, id) })}>
                {short(id, people)}
              </Chip>
            ))}
            {line.people.length < draft.people.length && (
              <button type="button" class="text-button" onClick={() => edit(line.key, { people: draft.people })}>Everyone</button>
            )}
          </Chips>
        </div>
      ))}
      <Button secondary icon="add" onClick={() => onChange({ lines: [...draft.lines, newLine(draft.people)] })}>Add item</Button>
      <div class="fields">
        <Field label="Tax" value={draft.tax} onInput={(tax) => onChange({ tax })} inputMode="decimal" />
        <Field label="Tip" value={draft.tip} onInput={(tip) => onChange({ tip })} inputMode="decimal" />
        <Field label="Discount" value={draft.discount} onInput={(discount) => onChange({ discount })} inputMode="decimal" />
      </div>
    </>
  );
}

/** What each person ends up with, updated as you type. */
function Preview({ preview, currency, people }: { preview: Resolved | string | null; currency: string; people: People }) {
  if (!preview) return null;
  if (typeof preview === "string") return <p class="split-preview danger small">{preview}</p>;
  const shares = preview.shares.filter((share) => share.owed_minor > 0);
  return (
    <div class="split-preview">
      <SplitBar
        parts={shares.map((share) => ({
          id: share.user_id, amount: share.owed_minor, color: personColor(people.get(share.user_id)?.avatar_color),
        }))}
        label={`Split: ${shares.map((share) => `${short(share.user_id, people)} ${money(share.owed_minor, currency)}`).join(", ")}`}
      />
      {shares.map((share) => (
        <div key={share.user_id} class="share-line">
          <Avatar name={people.get(share.user_id)?.name ?? ""} color={people.get(share.user_id)?.avatar_color} size={22} />
          <span>{nameOf(share.user_id, ME, people)}</span>
          <span class="row-amount">{money(share.owed_minor, currency)}</span>
        </div>
      ))}
    </div>
  );
}

function RepeatEditor({ draft, onChange }: Omit<EditorProps, "people">) {
  return (
    <>
      <Choices
        options={[
          { value: "never" as const, label: "Never" },
          ...(Object.keys(frequencies) as Frequency[]).map((value) => ({ value, label: frequencies[value] })),
        ]}
        selected={draft.repeats ?? "never"}
        onSelect={(value) => onChange({ repeats: value === "never" ? null : value })}
      />
      {draft.repeats && (
        <>
          <Switch
            label="Stop on a date" checked={draft.until !== null}
            onChange={(stops) => onChange({ until: stops ? addMonths(draft.date, 6) : null })}
          />
          {draft.until !== null && (
            <DateField label="Last date" value={draft.until} onChange={(until) => onChange({ until: until || null })} />
          )}
          {draft.receipt && (
            <p class="muted small">The photo you added will not be kept: recurring bills have no receipt.</p>
          )}
        </>
      )}
    </>
  );
}

function ReceiptEditor({ receipt, onPick, onRemove }: {
  receipt: string | null;
  onPick: (file: File) => void;
  onRemove: () => void;
}) {
  const url = useReceipt(receipt);
  const pick = (event: { currentTarget: HTMLInputElement }) => {
    const file = event.currentTarget.files?.[0];
    if (file) onPick(file);
    event.currentTarget.value = "";
  };
  return (
    <>
      {receipt && (
        <div class="receipt-photo">
          {url ? <img src={url} alt="Receipt photo" /> : <p class="muted small">This photo is on another device.</p>}
          <IconButton icon="close" label="Remove photo" onClick={onRemove} />
        </div>
      )}
      <div class="buttons">
        <label class="button secondary only-touch">
          <Icon name="photo_camera" size={18} />Take photo
          <input type="file" accept="image/*" capture="environment" class="hidden" onChange={pick} />
        </label>
        <label class="button secondary">
          <Icon name="photo_library" size={18} />Choose
          <input type="file" accept="image/*" class="hidden" onChange={pick} />
        </label>
      </div>
    </>
  );
}
