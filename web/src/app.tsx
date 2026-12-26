import { Component, type ComponentChildren } from "preact";
import { useEffect } from "preact/hooks";
import { savedState, useQuery } from "./engine.ts";
import { Icon, type IconName } from "./icons.tsx";
import { route } from "./router.ts";
import { Account } from "./screens/account.tsx";
import { ActivityFeed } from "./screens/activity.tsx";
import { AddExpenseButton } from "./screens/add-button.tsx";
import { Budgets } from "./screens/budgets.tsx";
import { ExpenseForm } from "./screens/expense-form.tsx";
import { ExpensePage } from "./screens/expense.tsx";
import { FriendPage, Friends } from "./screens/friends.tsx";
import { Gone } from "./screens/gone.tsx";
import { GroupPage } from "./screens/group.tsx";
import { Groups } from "./screens/groups.tsx";
import { Insights } from "./screens/insights.tsx";
import { Join } from "./screens/join.tsx";
import { Recurring } from "./screens/recurring.tsx";
import { Search } from "./screens/search.tsx";
import { Settle } from "./screens/settle.tsx";
import { download } from "./share-out.ts";
import type { Settings } from "./types.ts";
import { Button, Toast } from "./ui.tsx";

const tabs: { path: string; label: string; icon: IconName; adds?: boolean }[] = [
  { path: "", label: "Groups", icon: "groups", adds: true },
  { path: "friends", label: "Friends", icon: "people", adds: true },
  { path: "activity", label: "Activity", icon: "history" },
  { path: "account", label: "Account", icon: "account_circle" },
];

export function App() {
  useTheme();
  const { path: [first = "", ...rest], query } = route.value;
  // Groups is the first page, with or without its name in the address.
  const path = first === "groups" && rest.length === 0 ? [] : [first, ...rest].filter(Boolean);
  const tab = path.length <= 1 ? tabs.find((entry) => entry.path === (path[0] ?? "")) : undefined;
  const address = `${path.join("/")}?${path[0] === "groups" ? "" : query}`;
  return (
    <div class={tab ? "has-tabs" : ""}>
      <div class="shell"><main key={address}><Failsafe key={address}><Screen path={path} query={query} /></Failsafe></main></div>
      {tab?.adds && <AddExpenseButton />}
      {tab && (
        <nav class="tabs" aria-label="Main">
          {tabs.map(({ path: to, label, icon }) => (
            <a key={to} href={`#/${to}`} aria-current={tab.path === to ? "page" : undefined}>
              <span><Icon name={icon} /></span>{label}
            </a>
          ))}
        </nav>
      )}
      <Toast />
    </div>
  );
}

function Screen({ path: [area = "", id, action], query }: { path: string[]; query: URLSearchParams }) {
  switch (area) {
    case "": return <Groups />;
    case "groups": return <GroupPage id={id!} />;
    case "friends": return id ? <FriendPage id={id} /> : <Friends />;
    case "activity": return <ActivityFeed />;
    case "account": return <Account />;
    case "budgets": return <Budgets />;
    case "recurring": return <Recurring />;
    case "insights": return <Insights start={query} />;
    case "search": return <Search start={query} />;
    case "settle": return <Settle query={query} />;
    case "join": return <Join code={id} />;
    case "expense":
      if (id === "new") return <ExpenseForm expenseId={null} query={query} />;
      if (id) return action === "edit" ? <ExpenseForm expenseId={id} query={query} /> : <ExpensePage id={id} />;
  }
  return <Gone title="Not found" what="This page" />;
}

function useTheme() {
  const { theme_mode: mode } = useQuery<Settings>("get_settings");
  useEffect(() => {
    const system = matchMedia("(prefers-color-scheme: dark)");
    const apply = () => {
      const dark = mode === "dark" || (mode === "system" && system.matches);
      document.documentElement.dataset.theme = dark ? "dark" : "light";
      document.querySelector('meta[name="theme-color"]')?.setAttribute("content", dark ? "#0d1211" : "#f4f6f5");
      // For the page that shows before the engine has started.
      localStorage.setItem("splitwiser.theme", mode);
    };
    apply();
    system.addEventListener("change", apply);
    return () => system.removeEventListener("change", apply);
  }, [mode]);
}

/** Something broke. The data is still in the browser, so make sure it can be taken out. */
export function Trouble({ message }: { message: string }) {
  const state = savedState();
  return (
    <div class="empty">
      <h2>Splitwiser could not open this</h2>
      <p>{message}</p>
      <Button onClick={() => location.reload()}>Try again</Button>
      {state && (
        <button type="button" class="text-button" onClick={() => download("splitwiser_rescued.json", "application/json", state)}>
          Save my data to a file
        </button>
      )}
    </div>
  );
}

class Failsafe extends Component<{ children: ComponentChildren }, { message?: string }> {
  static getDerivedStateFromError = (error: Error) => ({ message: error.message });
  render() {
    return this.state.message === undefined ? this.props.children : <Trouble message={this.state.message} />;
  }
}
