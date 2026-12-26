import { useState } from "preact/hooks";
import { run, useMaybe, useQuery } from "../engine.ts";
import { dayOf, friendlyDate, joined, money, nameOf, type People } from "../format.ts";
import { categories } from "../icons.tsx";
import { go, link } from "../router.ts";
import { useReceipt } from "../receipts.ts";
import { shareText } from "../share-out.ts";
import type { Comment, Expense, GroupDetail, RecurringRule, Share, SplitMode } from "../types.ts";
import {
  Avatar, Balance, Button, Card, Chevron, Confirm, Dialog, ErrorBanner, Field, IconButton, Menu, Page, personColor, Row, say,
  Section, SplitBar, Tile, useAttempt,
} from "../ui.tsx";
import { ME, netFor, usePeople } from "./expense-row.tsx";
import { Gone } from "./gone.tsx";
import { splitModes } from "./groups.tsx";
import { frequencies } from "./plan-rows.tsx";

const splitTitles: Record<SplitMode, string> = {
  equal: "Split equally",
  exact: "Split by exact amounts",
  percent: "Split by percentage",
  shares: "Split by shares",
  adjustment: "Split with adjustments",
  itemized: "Split by item",
};

export function ExpensePage({ id }: { id: string }) {
  const expense = useMaybe<Expense>("get_expense", { id });
  const detail = useMaybe<GroupDetail>("get_group_detail", { id: expense?.group_id ?? "" });
  const rules = useQuery<RecurringRule[]>("list_recurring");
  const people = usePeople(detail?.members);
  const photo = useReceipt(expense?.receipt_uri ?? null);
  const [open, setOpen] = useState<"delete" | "photo" | Comment | null>(null);
  const [comment, setComment] = useState("");
  const { error, attempt, dismiss } = useAttempt();
  if (!expense) return <Gone title="Expense" what="This expense" />;

  const cost = (minor: number) => <span class="row-amount">{money(minor, expense.currency)}</span>;
  const involved = [...expense.shares, ...expense.payers].some((entry) => entry.user_id === ME);
  const rule = rules.find((candidate) => candidate.id === expense.recurring_rule_id);
  const restore = () => attempt(() => {
    run("restore_expense", { id });
    say("Expense restored");
  });

  return (
    <Page
      title="Expense"
      actions={!expense.is_deleted && (
        <>
          <IconButton icon="edit" label="Edit expense" href={`/expense/${id}/edit`} />
          <Menu label="More expense options" items={[
            { label: "Add again", onClick: () => go(link("/expense/new", { again: id })) },
            { label: "Share", onClick: () => shareText(expenseMessage(expense, people)) },
            { label: "Delete", danger: true, onClick: () => setOpen("delete") },
          ]} />
        </>
      )}
      footer={!expense.is_deleted && (
        <form onSubmit={(event) => {
          event.preventDefault();
          if (comment.trim()) attempt(() => {
            run("add_comment", { expense_id: id, body: comment.trim() });
            setComment("");
          });
        }}>
          <Field
            label="Add a comment" value={comment} onInput={setComment} onPage quiet enterkeyhint="send"
            trailing={<IconButton icon="send" label="Send comment" type="submit" disabled={!comment.trim()} />}
          />
        </form>
      )}
    >
      <ErrorBanner message={error} onDismiss={dismiss} />
      {expense.is_deleted && (
        <Card padded>
          <b>This expense was deleted</b>
          <p class="muted small" style="margin-bottom:12px">It no longer counts towards anyone's balance.</p>
          <Button onClick={restore}>Restore it</Button>
        </Card>
      )}
      <Card>
        <div class="summary">
          <div class="beside top-aligned">
            <div>
              <div class={expense.is_deleted ? "row-title struck wrap" : "row-title wrap"}>{expense.description}</div>
              <div class="headline">{money(expense.total_minor, expense.currency)}</div>
            </div>
            <Tile icon={categories[expense.category].icon} size={48} />
          </div>
          <p class="muted small">
            {joined(friendlyDate(expense.date), categories[expense.category].label, rule && `Repeats ${frequencies[rule.frequency].toLowerCase()}`)}
          </p>
          {involved && !expense.is_deleted && (
            <Balance
              minor={netFor(expense, ME)} currency={expense.currency} large positive="you lent" negative="you owe for this"
              zero="You paid exactly your share"
            />
          )}
          {expense.notes && <p class="notes">{expense.notes}</p>}
        </div>
        {detail && <Row title={detail.group.name} href={`/groups/${detail.group.id}`} trailing={<Chevron />} />}
      </Card>
      <Section title={splitTitles[expense.split_mode]}><SplitCard expense={expense} people={people} /></Section>
      {expense.itemized && (
        <Section title="Items">
          <Card>
            {expense.itemized.items.map((item, index) => (
              <Row
                key={index} title={item.quantity > 1 ? `${item.quantity} × ${item.name}` : item.name}
                subtitle={item.assigned_user_ids.map((person) => nameOf(person, ME, people)).join(", ")}
                trailing={cost(item.amount_minor)}
              />
            ))}
            {([["Tax", expense.itemized.tax_minor], ["Tip", expense.itemized.tip_minor], ["Discount", -expense.itemized.discount_minor]] as const)
              .filter(([, minor]) => minor !== 0)
              .map(([label, minor]) => <Row key={label} title={label} trailing={cost(minor)} />)}
          </Card>
        </Section>
      )}
      {photo && (
        <Section title="Receipt">
          <button type="button" class="receipt-photo" onClick={() => setOpen("photo")}>
            <img src={photo} alt="Receipt photo, tap to enlarge" />
          </button>
        </Section>
      )}
      {expense.comments.length > 0 && (
        <Section title="Comments">
          <Card>
            {expense.comments.map((entry) => (
              <div key={entry.id} class="row comment">
                <Avatar name={people.get(entry.author_id)?.name ?? ""} color={people.get(entry.author_id)?.avatar_color} size={32} />
                <div class="row-text">
                  <span class="muted small">{joined(nameOf(entry.author_id, ME, people), friendlyDate(dayOf(entry.created_at)))}</span>
                  <span>{entry.body}</span>
                </div>
                <button type="button" class="text-button" onClick={() => setOpen(entry)}>Delete</button>
              </div>
            ))}
          </Card>
        </Section>
      )}

      {open === "delete" && (
        <Confirm
          title={`Delete ${expense.description}?`} onClose={() => setOpen(null)}
          message="Balances will be worked out without it. You can restore it later from Activity."
          onConfirm={() => {
            setOpen(null);
            attempt(() => {
              run("delete_expense", { id });
              say("Expense deleted", { label: "Restore", run: restore });
            });
          }}
        />
      )}
      {open === "photo" && photo && (
        <Dialog title="Receipt" onClose={() => setOpen(null)} buttons={<Button onClick={() => setOpen(null)}>Close</Button>}>
          <img class="full-photo" src={photo} alt="Receipt photo" />
        </Dialog>
      )}
      {open && typeof open === "object" && (
        <Confirm
          title="Delete this comment?" message={`"${open.body.slice(0, 120)}"`} onClose={() => setOpen(null)}
          onConfirm={() => {
            setOpen(null);
            attempt(() => run("delete_comment", { expense_id: id, comment_id: open.id }));
          }}
        />
      )}
    </Page>
  );
}

/** Everyone involved: their part of the bill, and what they put in if they paid. */
function SplitCard({ expense, people }: { expense: Expense; people: People }) {
  const { currency } = expense;
  const paid = new Map(expense.payers.map((payer) => [payer.user_id, payer.paid_minor]));
  const shares = new Map(expense.shares.map((share) => [share.user_id, share]));
  const everyone = [...new Set([...paid.keys(), ...shares.keys()])];
  const owed = (id: string) => shares.get(id)?.owed_minor ?? 0;
  return (
    <Card>
      <div class="bar-inset">
        <SplitBar
          parts={everyone.map((id) => ({ id, amount: owed(id), color: personColor(people.get(id)?.avatar_color) }))}
          label={`Split: ${everyone.map((id) => `${nameOf(id, ME, people)} ${money(owed(id), currency)}`).join(", ")}`}
        />
      </div>
      {everyone.map((id, index) => (
        <div key={id} class={index === 0 ? "plain" : undefined}>
          <Row
            title={nameOf(id, ME, people)}
            subtitle={joined(paid.has(id) && `Paid ${money(paid.get(id)!, currency)}`, shareDetail(shares.get(id), currency))}
            leading={<Avatar name={people.get(id)?.name ?? ""} color={people.get(id)?.avatar_color} />}
            trailing={<span class="row-amount">{money(owed(id), currency)}</span>}
          />
        </div>
      ))}
    </Card>
  );
}

function shareDetail(share: Share | undefined, currency: string): string | null {
  if (share?.percent_bp != null) return `${share.percent_bp / 100}%`;
  if (share?.weight != null) return share.weight === 1 ? "1 share" : `${share.weight} shares`;
  if (!share?.adjustment_minor) return null;
  return `Adjusted ${share.adjustment_minor > 0 ? "+" : ""}${money(share.adjustment_minor, currency)}`;
}

function expenseMessage(expense: Expense, people: People): string {
  const name = (id: string) => people.get(id)?.name ?? "Someone";
  const cost = (minor: number) => money(minor, expense.currency);
  return [
    `${expense.description}: ${cost(expense.total_minor)} (${friendlyDate(expense.date)})`,
    `Paid by ${expense.payers.map((payer) => `${name(payer.user_id)} ${cost(payer.paid_minor)}`).join(", ")}`,
    `${splitModes[expense.split_mode]}: ${expense.shares.map((share) => `${name(share.user_id)} ${cost(share.owed_minor)}`).join(", ")}`,
  ].join("\n");
}
