import type { ComponentChildren } from "preact";
import { useMemo } from "preact/hooks";
import { useQuery } from "../engine.ts";
import { firstName, friendlyDate, joined, money, nameOf, type People, shortMonth } from "../format.ts";
import { categories } from "../icons.tsx";
import { ME } from "../draft.ts";
import type { Bootstrap, Category, Expense, Settlement, User } from "../types.ts";
import { Balance, IconButton, Row, Tile } from "../ui.tsx";
import { paymentMethods } from "./settle.tsx";

export { ME } from "../draft.ts";

/** You and your friends by id, plus anyone in `extra`, such as group members who are not friends. */
export function usePeople(extra: User[] = []): People {
  const { current_user, friends } = useQuery<Bootstrap>("get_bootstrap");
  return useMemo(
    () => new Map([...extra, ...friends.map((friend) => friend.user), current_user].map((user) => [user.id, user])),
    [current_user, friends, extra],
  );
}

/** What an expense means for you: above zero when others owe you. */
export const netFor = (expense: Expense, id: string) =>
  expense.payers.filter((payer) => payer.user_id === id).reduce((sum, payer) => sum + payer.paid_minor, 0) -
  expense.shares.filter((share) => share.user_id === id).reduce((sum, share) => sum + share.owed_minor, 0);

function payerSummary(expense: Expense, people: People): string {
  const who = expense.payers.length === 1
    ? firstName(nameOf(expense.payers[0]!.user_id, ME, people))
    : `${expense.payers.length} people`;
  return `${who} paid ${money(expense.total_minor, expense.currency)}`;
}

export const tileOf = (category: Category) => ({ icon: categories[category].icon, color: categories[category].color });

const Day = ({ date }: { date: string }) => (
  <span class="day"><small>{shortMonth(date)}</small>{Number(date.slice(8))}</span>
);

/** An expense in any list: what it was, who paid, and what it means for you. */
export function ExpenseRow({ expense, people, dated, context = dated ? undefined : friendlyDate(expense.date), onRestore }: {
  expense: Expense;
  people: People;
  /** Puts the day in front, for a list that is already divided by month. */
  dated?: boolean;
  context?: string;
  onRestore?: () => void;
}) {
  const involved = expense.shares.some((share) => share.user_id === ME);
  const row = (
    <Row
      title={expense.description}
      struck={expense.is_deleted}
      // The amount goes first: if the line runs out of room, a group name can be cut but money cannot.
      subtitle={joined(expense.is_deleted ? "Deleted" : payerSummary(expense, people), context)}
      href={`/expense/${expense.id}`}
      leading={<>{dated && <Day date={expense.date} />}<Tile {...tileOf(expense.category)} /></>}
      trailing={!expense.is_deleted && (
        <Balance
          minor={netFor(expense, ME)} currency={expense.currency} positive="you lent" negative="you borrowed"
          zero={involved ? "even" : "not involved"}
        />
      )}
    />
  );
  if (!expense.is_deleted || !onRestore) return row;
  return (
    <div class="row-with-action">
      {row}
      <IconButton icon="restore_from_trash" label={`Restore ${expense.description}`} onClick={onRestore} />
    </div>
  );
}

export function SettlementRow({ settlement, people, dated, onClick, trailing }: {
  settlement: Settlement;
  people: People;
  dated?: boolean;
  onClick?: () => void;
  trailing?: ComponentChildren;
}) {
  const from = nameOf(settlement.from_user_id, ME, people);
  const to = nameOf(settlement.to_user_id, ME, people);
  return (
    <Row
      title={`${from} paid ${to === "You" ? "you" : to}`}
      struck={settlement.is_deleted}
      subtitle={joined(
        !dated && friendlyDate(settlement.date), paymentMethods[settlement.payment_method], settlement.note,
      )}
      onClick={onClick}
      leading={<>{dated && <Day date={settlement.date} />}<Tile icon="payments" color="#0E8F73" /></>}
      trailing={trailing ?? <span class="row-amount">{money(settlement.amount_minor, settlement.currency)}</span>}
    />
  );
}
