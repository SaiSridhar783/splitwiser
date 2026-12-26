import type { ComponentChildren } from "preact";
import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import { type Draft, type Line, newLine, resolve, type Resolved, saveDraft, startDraft, toggle, togglePerson, chooseGroup } from "../draft.ts";
import { run, useQuery } from "../engine.ts";
import { addDays, addMonths, firstName, friendlyDate, money, nameOf, type People, plainAmount, symbolOf, today } from "../format.ts";
import { allCategories, categories, groupTypes, Icon } from "../icons.tsx";
import { back, go, goInstead } from "../router.ts";
import { deleteReceipt, saveReceipt, useReceipt } from "../receipts.ts";
import type { Bootstrap, Category, Frequency, SplitMode, User } from "../types.ts";
import {
  AddPerson, Avatar, Button, Card, Chip, Chips, Choices, DateField, ErrorBanner, Field, IconButton, messageOf, Notice, Page,
  personColor, say, SplitBar, TextArea, useAttempt,
} from "../ui.tsx";
import { AmountField } from "./amount-field.tsx";
import { ME, usePeople } from "./expense-row.tsx";
import { findOrAddPerson, splitModes } from "./groups.tsx";
import { frequencies } from "./plan-rows.tsx";

type Extra = "repeats" | "notes" | "receipt";

/** From this many friends on, their chips scroll sideways instead of filling the page. */
const SCROLL_FROM = 7;

export function ExpenseForm({ expenseId, query }: { expenseId: string | null; query: URLSearchParams }) {
  const boot = useQuery<Bootstrap>("get_bootstrap");
  const [draft, setDraft] = useState(() => startDraft(query, expenseId));
  const members = useMemo(
    () => (draft.group ? run<{ members: User[] }>("get_group_detail", { id: draft.group }).members : []), [draft.group],
  );
  const people = usePeople(members);
  const [shown, setShown] = useState<Extra[]>(() => [
    ...(draft.repeats ? ["repeats" as const] : []), ...(draft.notes ? ["notes" as const] : []),
  ]);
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
      const name = draft.description.trim();
      if (draft.id) say("Changes saved");
      else if (id) say(`${name} added`, { label: "View", run: () => go(`/expense/${id}`) });
      else say(`${name} will repeat ${frequencies[draft.repeats!].toLowerCase()}`);
      // Moving it to another group makes it a new expense there.
      if (draft.id && id !== draft.id) goInstead(`/expense/${id}`);
      else back();
    });

  const pickReceipt = (file: File) =>
    attempt(async () => {
      const receipt = await saveReceipt(file);
      added.current.push(receipt);
      change({ receipt });
    });
  const show = (extra: Extra) => setShown([...shown, extra]);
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
        autofocus={!expenseId && !draft.amount}
      />
      <div class="stack">
        <Field
          label="What was it for?" value={draft.description} onInput={(description) => change({ description })} onPage quiet
          leading={categories[draft.category].icon} autocapitalize="sentences"
        />
        <Card>
          <div class="form">
            <With draft={draft} boot={boot} onChange={setDraft} attempt={attempt} />
            {draft.people.length > 1 && (
              <>
                <PaidBy draft={draft} people={people} onChange={change} />
                <Split draft={draft} people={people} onChange={change} preview={preview} />
              </>
            )}
          </div>
        </Card>
        <Card>
          <div class="form">
            <Part label={draft.repeats ? "First due" : "Date"}>
              <DateChips day={draft.date} onPick={(date) => change({ date })} />
            </Part>
            <Part label="Category">
              <CategoryChips selected={draft.category} onSelect={(category) => change({ category, categoryChosen: true })} />
            </Part>
            {shown.includes("repeats") && !draft.id && (
              <Part label="Repeats"><RepeatEditor draft={draft} onChange={change} /></Part>
            )}
            {shown.includes("notes") && (
              <TextArea label="Anything worth remembering" value={draft.notes} onInput={(notes) => change({ notes })} autofocus={!draft.notes} />
            )}
            {draft.receipt && !draft.repeats && (
              <ReceiptPhoto receipt={draft.receipt} onRemove={() => change({ receipt: null })} />
            )}
            <Chips>
              {!shown.includes("repeats") && !draft.id && (
                <Chip icon="repeat" onClick={() => { show("repeats"); change({ repeats: "monthly" }); }}>Repeat</Chip>
              )}
              {!shown.includes("notes") && <Chip icon="notes" onClick={() => show("notes")}>Note</Chip>}
              {!draft.receipt && !draft.repeats && <ReceiptChip onPick={pickReceipt} />}
            </Chips>
          </div>
        </Card>
      </div>
    </Page>
  );
}

const short = (id: string, people: People) => firstName(nameOf(id, ME, people));

const Part = ({ label, children }: { label: string; children: ComponentChildren }) => (
  <div class="part"><h3>{label}</h3>{children}</div>
);

/** Everyone you could split with, one tap each. */
function With({ draft, boot, onChange, attempt }: {
  draft: Draft;
  boot: Bootstrap;
  onChange: (update: (draft: Draft) => Draft) => void;
  attempt: (action: () => unknown) => void;
}) {
  // What the form was opened with comes first; after that the order stays put.
  const [first] = useState([draft.group, ...draft.people]);
  const leading = (id: string) => (first.includes(id) ? 0 : 1);
  const groups = boot.groups.map(({ group }) => group).filter((group) => !group.is_archived || group.id === draft.group)
    .sort((a, b) => leading(a.id) - leading(b.id));
  const friends = boot.friends.map((friend) => friend.user).sort((a, b) => leading(a.id) - leading(b.id));
  const [adding, setAdding] = useState(friends.length === 0);
  return (
    <Part label="With">
      {groups.length > 0 && (
        <Chips scroll>
          {groups.map((group) => (
            <Chip
              key={group.id} icon={groupTypes[group.group_type].icon} selected={draft.group === group.id}
              onClick={() => onChange((current) => chooseGroup(current, current.group === group.id ? null : group.id))}
            >
              {group.name}
            </Chip>
          ))}
        </Chips>
      )}
      {!draft.group && (
        <>
          <Chips scroll={friends.length >= SCROLL_FROM}>
            {friends.map((friend) => (
              <Chip
                key={friend.id} selected={draft.people.includes(friend.id)}
                leading={<Avatar name={friend.name} color={friend.avatar_color} size={24} />}
                onClick={() => onChange((current) => togglePerson(current, friend.id))}
              >
                {friend.name}
              </Chip>
            ))}
            {!adding && <Chip icon="person_add" onClick={() => setAdding(true)}>Someone new</Chip>}
          </Chips>
          {adding && (
            <AddPerson onAdd={(name) => attempt(() => {
              const person = findOrAddPerson(name, friends);
              onChange((current) => (current.people.includes(person.id) ? current : togglePerson(current, person.id)));
            })} />
          )}
        </>
      )}
    </Part>
  );
}

type EditorProps = { draft: Draft; people: People; onChange: (next: Partial<Draft>) => void };

function PaidBy({ draft, people, onChange }: EditorProps) {
  const name = (id: string) => people.get(id)?.name ?? "";
  const several = () =>
    onChange({
      severalPaid: true,
      paid: Object.keys(draft.paid).length === 0 && draft.amount ? { [draft.payer]: draft.amount } : draft.paid,
    });
  return (
    <Part label="Paid by">
      <Chips scroll={draft.people.length >= SCROLL_FROM}>
        {draft.people.map((id) => (
          <Chip
            key={id} selected={!draft.severalPaid && draft.payer === id} onClick={() => onChange({ payer: id, severalPaid: false })}
            leading={<Avatar name={name(id)} color={people.get(id)?.avatar_color} size={24} />}
          >
            {short(id, people)}
          </Chip>
        ))}
        <Chip icon="people" selected={draft.severalPaid} onClick={several}>Several</Chip>
      </Chips>
      {draft.severalPaid && (
        <div>
          {draft.people.map((id) => (
            <PersonLine key={id} id={id} people={people}>
              <MoneyInput
                label={`Paid by ${name(id)}`} value={draft.paid[id]} currency={draft.currency}
                onInput={(text) => onChange({ paid: { ...draft.paid, [id]: text } })}
              />
            </PersonLine>
          ))}
        </div>
      )}
    </Part>
  );
}

/** How it is divided. Everyone is on one line, with what they pay and the way to change it. */
function Split({ preview, ...props }: EditorProps & { preview: Resolved | string | null }) {
  const { draft, people, onChange } = props;
  const name = (id: string) => people.get(id)?.name ?? "";
  const step = (id: string, by: number) =>
    onChange({ weights: { ...draft.weights, [id]: String(Math.max(0, (Number(draft.weights[id]) || 0) + by)) } });
  const shares = preview && typeof preview === "object" ? preview.shares : [];
  const cost = (id: string) => {
    const share = shares.find((entry) => entry.user_id === id);
    return share && share.owed_minor > 0 ? money(share.owed_minor, draft.currency) : undefined;
  };
  return (
    <Part label="Split">
      <Choices
        options={(Object.keys(splitModes) as SplitMode[]).map((value) => ({ value, label: splitModes[value] }))}
        selected={draft.mode} onSelect={(mode) => onChange({ mode })}
      />
      {draft.mode === "adjustment" && (
        <p class="muted small">Split equally, then add to or take from anyone's part. Use a minus sign for less.</p>
      )}
      {draft.mode === "itemized" && <ItemsEditor {...props} />}
      {shares.length > 0 && (
        <SplitBar
          parts={shares.map((share) => ({
            id: share.user_id, amount: share.owed_minor, color: personColor(people.get(share.user_id)?.avatar_color),
          }))}
          label={`Split: ${shares.map((share) => `${short(share.user_id, people)} ${money(share.owed_minor, draft.currency)}`).join(", ")}`}
        />
      )}
      <div>
        {draft.people.map((id) => (
          <PersonLine key={id} id={id} people={people} cost={draft.mode === "exact" ? undefined : cost(id)}>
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
      </div>
      {typeof preview === "string" && <p class="still-to-do" role="status">{preview}</p>}
    </Part>
  );
}

function PersonLine({ id, people, cost, children }: { id: string; people: People; cost?: string; children: ComponentChildren }) {
  const user = people.get(id);
  return (
    <label class="pick">
      <Avatar name={user?.name ?? ""} color={user?.avatar_color} size={32} />
      <span>{nameOf(id, ME, people)}</span>
      {cost && <span class="row-amount">{cost}</span>}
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

function DateChips({ day, onPick }: { day: string; onPick: (day: string) => void }) {
  const now = today();
  const yesterday = addDays(now, -1);
  const other = day !== now && day !== yesterday;
  return (
    <Chips>
      <Chip selected={day === now} onClick={() => onPick(now)}>Today</Chip>
      <Chip selected={day === yesterday} onClick={() => onPick(yesterday)}>Yesterday</Chip>
      <label class={other ? "chip menu-chip active" : "chip menu-chip"}>
        <Icon name="calendar_today" size={17} />{other ? friendlyDate(day) : "Other day"}
        <input
          type="date" class="over" aria-label="Other day" value={day} onClick={(event) => event.currentTarget.showPicker?.()}
          onChange={(event) => onPick(event.currentTarget.value || now)}
        />
      </label>
    </Chips>
  );
}

/** Follows the choice, because what you type can change it while it is off to the side. */
function CategoryChips({ selected, onSelect }: { selected: Category; onSelect: (category: Category) => void }) {
  const row = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const chips = row.current?.querySelector<HTMLElement>(".chips");
    const chip = chips?.querySelector<HTMLElement>('[aria-pressed="true"]');
    if (chips && chip) chips.scrollTo({ left: chip.offsetLeft - chips.offsetLeft - (chips.clientWidth - chip.clientWidth) / 2 });
  }, [selected]);
  return (
    <div ref={row}>
      <Choices options={allCategories.map((value) => ({ value, ...categories[value] }))} selected={selected} onSelect={onSelect} scroll />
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
          <label class="pick">
            <span class="grow">Stop on a date</span>
            <input
              type="checkbox" role="switch" class="switch" checked={draft.until !== null}
              onChange={(event) => onChange({ until: event.currentTarget.checked ? addMonths(draft.date, 6) : null })}
            />
          </label>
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

/** Phones offer both the camera and the photo library here by themselves. */
const ReceiptChip = ({ onPick }: { onPick: (file: File) => void }) => (
  <label class="chip menu-chip">
    <Icon name="photo_camera" size={17} />Receipt
    <input
      type="file" accept="image/*" class="over" aria-label="Add a photo of the receipt"
      onChange={(event) => {
        const file = event.currentTarget.files?.[0];
        if (file) onPick(file);
        event.currentTarget.value = "";
      }}
    />
  </label>
);

function ReceiptPhoto({ receipt, onRemove }: { receipt: string; onRemove: () => void }) {
  const url = useReceipt(receipt);
  return (
    <div class="receipt-photo">
      {url ? <img src={url} alt="Receipt photo" /> : <p class="muted small">This photo is on another device.</p>}
      <IconButton icon="close" label="Remove photo" onClick={onRemove} />
    </div>
  );
}
