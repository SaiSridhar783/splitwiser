import { signal } from "@preact/signals";

/** Addresses look like #/groups/g_1?tab=balances, so any file host can serve the site. */
export interface Route { path: string[]; query: URLSearchParams }

function read(): Route {
  const [path = "", query = ""] = location.hash.slice(1).split("?");
  return { path: path.split("/").filter(Boolean).map(decodeURIComponent), query: new URLSearchParams(query) };
}

export const route = signal<Route>(read());

// How deep into the app this page is, so that Back never leaves it, and where each page was scrolled to.
let depth: number = history.state?.depth ?? 0;
const scrolled = new Map<number, number>();

export function startRouter() {
  history.scrollRestoration = "manual";
  // An invitation link, /join#CODE, has to be a real address for the Android app to open it.
  const invited = location.pathname === "/join" && !location.hash.startsWith("#/");
  history.replaceState({ depth }, "", invited ? `/#/join/${location.hash.slice(1)}` : undefined);
  route.value = read();
  let left = 0;
  addEventListener("scroll", () => (left = scrollY), { passive: true });
  addEventListener("popstate", () => {
    scrolled.set(depth, left);
    if (history.state?.depth === undefined) {
      depth += 1;
      scrolled.delete(depth);
      history.replaceState({ depth }, "");
    } else {
      depth = history.state.depth;
    }
    route.value = read();
    // Once the new page is drawn.
    requestAnimationFrame(() => scrollTo(0, scrolled.get(depth) ?? 0));
  });
}

export function go(to: string) {
  location.hash = to;
}

/** Goes somewhere without leaving the current page behind for the Back button. */
export function goInstead(to: string) {
  history.replaceState({ depth }, "", `#${to}`);
  route.value = read();
  scrollTo(0, 0);
}

export function back() {
  if (depth > 0) history.back();
  else goInstead("/");
}

/** Builds a query string, leaving out what is not set. */
export function link(path: string, query: Record<string, string | number | null | undefined>): string {
  const set = Object.entries(query).filter(([, value]) => value != null).map(([key, value]) => [key, String(value)]);
  return set.length ? `${path}?${new URLSearchParams(set)}` : path;
}
