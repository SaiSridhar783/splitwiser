import { Icon } from "../icons.tsx";
import { link } from "../router.ts";

export const AddExpenseButton = ({ query = {} }: { query?: Record<string, string> }) => (
  <a class="fab" href={`#${link("/expense/new", query)}`}><Icon name="add" />Add expense</a>
);
