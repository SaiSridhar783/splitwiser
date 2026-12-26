import { signal } from "@preact/signals";

/** Chrome and Edge offer to install the site themselves; Safari leaves it to the user. */
interface InstallPrompt extends Event { prompt(): Promise<void> }
const offered = signal<InstallPrompt | null>(null);

const nav = typeof navigator === "undefined" ? undefined : (navigator as Navigator & { standalone?: boolean });
const isIphone = /iPhone|iPad|iPod/.test(nav?.userAgent ?? "") || (nav?.platform === "MacIntel" && nav.maxTouchPoints > 1);

export function watchInstall() {
  addEventListener("beforeinstallprompt", (event) => {
    event.preventDefault();
    offered.value = event as InstallPrompt;
  });
  addEventListener("appinstalled", () => (offered.value = null));
}

const installed = () => nav?.standalone === true || matchMedia("(display-mode: standalone)").matches;

/** How this browser can put the app on the Home Screen, or null when it cannot or already has. */
export function howToInstall(): "ask" | "iphone" | null {
  if (installed()) return null;
  if (offered.value) return "ask";
  return isIphone ? "iphone" : null;
}

export async function install() {
  const prompt = offered.value;
  offered.value = null;
  await prompt?.prompt();
}
