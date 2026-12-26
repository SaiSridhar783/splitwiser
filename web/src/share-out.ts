import { say } from "./ui.tsx";

/** Opens the phone's share sheet, or copies where there is none. */
export async function shareText(text: string) {
  if (navigator.share) {
    try {
      await navigator.share({ text });
      return;
    } catch (error) {
      if ((error as Error).name === "AbortError") return;
    }
  }
  await copy(text);
}

export async function copy(text: string, done = "Copied. Paste it into a message.") {
  await navigator.clipboard.writeText(text);
  say(done);
}

export function download(filename: string, type: string, content: string) {
  const url = URL.createObjectURL(new Blob([content], { type }));
  Object.assign(document.createElement("a"), { href: url, download: filename }).click();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}
