import { useMemo, useState } from "preact/hooks";
import { run, useQuery } from "../engine.ts";
import { firstName, joined, money, nameOf, parseAmount, plainAmount, today } from "../format.ts";
import { Icon, type IconName } from "../icons.tsx";
import { back } from "../router.ts";
import { shareText } from "../share-out.ts";
import type { Bootstrap, DebtEdge, FriendSummary, GroupSummary, PaymentMethod, Settlement } from "../types.ts";
import {
  Avatar, Balances, Button, Card, Choices, DateField, Dialog, ErrorBanner, Field, IconButton, Page, Row, say, Section,
  useAttempt,
} from "../ui.tsx";
import { AmountField } from "./amount-field.tsx";
import { ME, SettlementRow, usePeople } from "./expense-row.tsx";
import { RemovePayment } from "./group.tsx";

export const paymentMethods: Record<PaymentMethod, string> = {
  cash: "Cash", upi: "UPI", venmo: "Venmo", paypal: "PayPal", bank_transfer: "Bank transfer", card: "Card", other: "Other",
};
const methodIcons: Record<PaymentMethod, IconName> = {
  cash: "payments", upi: "qr_code_2", venmo: "phone_android", paypal: "account_balance_wallet",
  bank_transfer: "account_balance", card: "credit_card", other: "more_horiz",
};

type Debt = DebtEdge & { group_id?: string | null };

/**
 * What is open between you and a friend, one entry per group and currency. Recording a payment against
 * the right group is what makes that group's balance clear.
 */
export function debtsWith(friend: FriendSummary): Debt[] {
  const id = friend.user.id;
  const inGroups = run<GroupSummary[]>("list_groups", { include_archived: true })
    .filter(({ group }) => group.member_ids.includes(id))
    .flatMap(({ group }) => run<Debt[]>("get_simplified_debts", { group_id: group.id }))
    .filter((debt) => [debt.from_user_id, debt.to_user_id].every((user) => user === ME || user === id));
  // Whatever the groups do not account for was split directly.
  const direct = friend.balances_by_currency.flatMap(({ currency, amount_minor }): Debt[] => {
    const grouped = inGroups.filter((debt) => debt.currency === currency)
      .reduce((sum, debt) => sum + (debt.to_user_id === ME ? debt.amount_minor : -debt.amount_minor), 0);
    const rest = amount_minor - grouped;
    if (rest === 0) return [];
    const [from_user_id, to_user_id] = rest > 0 ? [id, ME] : [ME, id];
    return [{ from_user_id, to_user_id, currency, amount_minor: Math.abs(rest) }];
  });
  return [...inGroups, ...direct];
}

const sameDebt = (a: Debt, b: { from: string; to: string; currency: string; group: string | null }) =>
  a.from_user_id === b.from && a.to_user_id === b.to && a.currency === b.currency && (a.group_id ?? null) === b.group;

export function Settle({ query }: { query: URLSearchParams }) {
  const boot = useQuery<Bootstrap>("get_bootstrap");
  const people = usePeople();
  const friend = boot.friends.find(({ user }) => user.id === query.get("friend"));
  const startGroup = query.get("group");

  // Payments you are part of come first, so the form starts with one of yours.
  const debtsFor = (group: string | null) =>
    (friend ? debtsWith(friend) : run<Debt[]>("get_simplified_debts", { group_id: group }))
      .toSorted((a, b) => Number(isYours(b)) - Number(isYours(a)));

  const [form, setForm] = useState(() => {
    const first = debtsFor(startGroup)[0];
    const given = query.get("from") !== null;
    const from = query.get("from") ?? first?.from_user_id ?? ME;
    const to = query.get("to") ?? first?.to_user_id ?? friend?.user.id ?? boot.friends[0]?.user.id ?? "";
    const currency = query.get("currency") ?? first?.currency ??
      boot.groups.find(({ group }) => group.id === startGroup)?.group.default_currency ?? boot.settings.default_currency;
    const amount = given ? Number(query.get("amount") ?? 0) : first?.amount_minor ?? 0;
    return {
      from, to, currency,
      group: friend ? first?.group_id ?? null : startGroup,
      amount: amount > 0 ? plainAmount(amount, currency) : "",
      upi: people.get(to)?.upi_id ?? "",
      date: today(),
      note: "",
    };
  });
  const [method, setMethod] = useState<PaymentMethod>("cash");
  const [code, setCode] = useState<{ size: number; modules: string } | null>(null);
  const [removing, setRemoving] = useState<Settlement | null>(null);
  const { error, attempt, dismiss } = useAttempt();

  const debts = useMemo(() => debtsFor(friend ? null : form.group), [boot, form.group]);
  const recent = useQuery<Settlement[]>("list_settlements", { group_id: friend ? null : form.group, friend_id: friend?.user.id })
    .toSorted((a, b) => (b.date + b.created_at).localeCompare(a.date + a.created_at))
    .slice(0, 10);

  const change = (next: Partial<typeof form>) => {
    dismiss();
    const merged = { ...form, ...next };
    // The UPI ID always belongs to whoever receives the money.
    if (merged.to !== form.to) merged.upi = people.get(merged.to)?.upi_id ?? "";
    setForm(merged);
  };
  const you = (id: string) => (nameOf(id, ME, people) === "You" ? "you" : nameOf(id, ME, people));
  const typed = parseAmount(form.amount, form.currency);
  const full = debts.find((debt) => sameDebt(debt, form));
  const groupName = (id: string | null | undefined) =>
    (id ? boot.groups.find(({ group }) => group.id === id)?.group.name ?? "Group" : "No group");

  const done = () => {
    say("Payment recorded");
    back();
  };
  const record = () =>
    attempt(() => {
      if (!form.to) throw new Error("Select both who paid and who received.");
      if (!typed || typed < 0) throw new Error("Enter a valid amount greater than zero.");
      run("record_settlement", {
        group_id: form.group, from_user_id: form.from, to_user_id: form.to, amount_minor: typed, currency: form.currency,
        payment_method: method, date: form.date, note: form.note.trim() || null,
      });
      done();
    });
  const settleEverything = () =>
    attempt(() => {
      run("settle_friend", { friend_id: friend!.user.id, payment_method: method, date: form.date, note: form.note.trim() || null });
      done();
    });
  const upiLink = () => {
    if (!form.upi.trim()) throw new Error("Enter the UPI ID to pay to, like name@bank.");
    if (!typed || typed < 0) throw new Error("Enter an amount above 0 first.");
    return run<{ uri: string }>("build_upi_uri", {
      payee_upi_id: form.upi.trim(), payee_name: people.get(form.to)?.name ?? "", amount_minor: typed,
      currency: form.currency, note: form.note.trim() || "Splitwiser settlement",
    }).uri;
  };

  return (
    <Page title="Settle up">
      <ErrorBanner message={error} onDismiss={dismiss} />
      {friend?.balances_by_currency.some((balance) => balance.amount_minor !== 0) && (
        <Card>
          <div class="summary">
            <div class="beside">
              <Balances
                balances={friend.balances_by_currency} fallback={friend.display_currency} large
                positive={`${firstName(friend.user.name)} owes you`} negative={`you owe ${firstName(friend.user.name)}`}
              />
              <Avatar name={friend.user.name} color={friend.user.avatar_color} size={52} />
            </div>
            <Methods selected={method} onSelect={setMethod} />
            <div class="buttons"><Button icon="check" onClick={settleEverything}>Settle everything</Button></div>
            {debts.length > 1 && (
              <p class="muted small">
                Records {debts.length} payments, one for each group and currency, so every balance clears.
              </p>
            )}
          </div>
        </Card>
      )}
      {debts.length > 0 && (
        <Section title={friend ? "Or one at a time" : "Payments to make"}>
          <Card>
            {debts.map((debt) => {
              const from = people.get(debt.from_user_id);
              return (
                <Row
                  key={`${debt.group_id} ${debt.from_user_id} ${debt.to_user_id} ${debt.currency}`}
                  title={`${nameOf(debt.from_user_id, ME, people)} ${debt.from_user_id === ME ? "pay" : "pays"} ${you(debt.to_user_id)}`}
                  subtitle={joined(money(debt.amount_minor, debt.currency), friend && groupName(debt.group_id))}
                  leading={<Avatar name={from?.name ?? ""} color={from?.avatar_color} />}
                  trailing={sameDebt(debt, form) && <span aria-label="Filled in below"><Icon name="check" /></span>}
                  onClick={() => change({
                    group: debt.group_id ?? null, from: debt.from_user_id, to: debt.to_user_id, currency: debt.currency,
                    amount: plainAmount(debt.amount_minor, debt.currency),
                  })}
                />
              );
            })}
          </Card>
        </Section>
      )}
      <Section title="Record a payment">
        <Card>
          <div class="form">
            <div class="from-to">
              <PersonPicker label="From" id={form.from} people={people} onPick={(id) => change({ from: id, to: form.to === id ? form.from : form.to })} />
              <IconButton icon="swap_horiz" label="Swap who paid and who received" onClick={() => change({ from: form.to, to: form.from })} />
              <PersonPicker label="To" id={form.to} people={people} onPick={(id) => change({ to: id, from: form.from === id ? form.to : form.from })} />
            </div>
            <AmountField
              amount={form.amount} onAmount={(amount) => change({ amount })} currency={form.currency}
              onCurrency={(currency) => change({ currency })} currencies={boot.currencies}
            />
            {full && typed !== full.amount_minor && (
              <button
                type="button" class="text-button wide"
                onClick={() => change({ amount: plainAmount(full.amount_minor, full.currency) })}
              >
                Use the full {money(full.amount_minor, full.currency)}
              </button>
            )}
            <Methods selected={method} onSelect={setMethod} />
            {/* UPI only moves rupees. */}
            {method === "upi" && form.currency === "INR" && (
              <>
                <Field label="Pay to UPI ID" value={form.upi} onInput={(upi) => change({ upi })} inputMode="email" autocapitalize="none" />
                <div class="buttons">
                  {/* You can only pay from this phone when you are the one paying. */}
                  {form.from === ME && (
                    <Button secondary icon="phone_android" onClick={() => attempt(() => location.assign(upiLink()))}>Pay</Button>
                  )}
                  <Button secondary icon="qr_code_2" onClick={() => attempt(() => setCode(run("build_qr", { text: upiLink() })))}>QR code</Button>
                  <Button secondary icon="share" onClick={() => attempt(() => shareText(upiLink()))}>Link</Button>
                </div>
              </>
            )}
            <label class="field picker">
              <span class="field-main"><span class="date-value">{groupName(form.group)}</span><span class="date-label">Counts towards</span></span>
              <Icon name="expand_more" />
              <select value={form.group ?? ""} onChange={(event) => change({ group: event.currentTarget.value || null })}>
                <option value="">No group</option>
                {boot.groups.map(({ group }) => <option key={group.id} value={group.id}>{group.name}</option>)}
              </select>
            </label>
            <DateField label="Date" value={form.date} onChange={(date) => change({ date: date || today() })} />
            <Field label="Note (optional)" value={form.note} onInput={(note) => change({ note })} />
            <Button onClick={record}>Record payment</Button>
          </div>
        </Card>
      </Section>
      {recent.length > 0 && (
        <Section title="Recent payments">
          <Card>
            {recent.map((payment) => (
              <SettlementRow
                key={payment.id} settlement={payment} people={people}
                trailing={
                  <>
                    <span class="row-amount">{money(payment.amount_minor, payment.currency)}</span>
                    <IconButton icon="delete" label="Remove this payment" onClick={() => setRemoving(payment)} />
                  </>
                }
              />
            ))}
          </Card>
        </Section>
      )}
      {code && (
        <Dialog title={`Scan to pay ${money(typed ?? 0, form.currency)}`} onClose={() => setCode(null)} buttons={
          <button type="button" class="text-button" onClick={() => setCode(null)}>Done</button>
        }>
          <QrCode code={code} label={`UPI payment code for ${money(typed ?? 0, form.currency)} to ${people.get(form.to)?.name}`} />
          <p class="center">
            Works with any UPI app. Pays {people.get(form.to)?.name} at {form.upi.trim()}. Come back and record the payment
            once it goes through.
          </p>
        </Dialog>
      )}
      {removing && (
        <RemovePayment settlement={removing} whose="balances" onClose={() => setRemoving(null)} attempt={attempt} />
      )}
    </Page>
  );
}

const isYours = (debt: Debt) => debt.from_user_id === ME || debt.to_user_id === ME;

const Methods = ({ selected, onSelect }: { selected: PaymentMethod; onSelect: (method: PaymentMethod) => void }) => (
  <Choices
    options={(Object.keys(paymentMethods) as PaymentMethod[]).map((value) => ({
      value, label: paymentMethods[value], icon: methodIcons[value],
    }))}
    selected={selected} onSelect={onSelect}
  />
);

function PersonPicker({ label, id, people, onPick }: {
  label: string;
  id: string;
  people: ReturnType<typeof usePeople>;
  onPick: (id: string) => void;
}) {
  const user = people.get(id);
  return (
    <label class="person-picker">
      <span class="muted small">{label}</span>
      <Avatar name={user?.name ?? "?"} color={user?.avatar_color} size={48} />
      <span class="person-name">{user ? firstName(nameOf(id, ME, people)) : "Choose"}<Icon name="expand_more" size={18} /></span>
      <select aria-label={label} value={id} onChange={(event) => onPick(event.currentTarget.value)}>
        {[...people.keys()].map((person) => <option key={person} value={person}>{nameOf(person, ME, people)}</option>)}
      </select>
    </label>
  );
}

function QrCode({ code, label }: { code: { size: number; modules: string }; label: string }) {
  const edge = 4; // scanners need this much white around the code
  const dark = [...code.modules].map((module, at) =>
    module === "1" ? `M${(at % code.size) + edge} ${Math.floor(at / code.size) + edge}h1v1h-1z` : "").join("");
  return (
    <svg class="qr" role="img" aria-label={label} viewBox={`0 0 ${code.size + edge * 2} ${code.size + edge * 2}`} shape-rendering="crispEdges">
      <rect width="100%" height="100%" fill="#fff" />
      <path d={dark} fill="#000" />
    </svg>
  );
}
