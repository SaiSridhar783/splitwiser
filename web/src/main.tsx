import { effect } from "@preact/signals";
import { render } from "preact";
import wasm from "../engine/splitwise_wasm_bg.wasm" with { type: "file" };
import { App, Trouble } from "./app.tsx";
import { addDueBills, startEngine, version } from "./engine.ts";
import { watchInstall } from "./install.ts";
import { startRouter } from "./router.ts";
import { resumeSignIn } from "./sign-in.ts";
import { removedFrom, sharingAvailable, syncNow } from "./sync.ts";
import { messageOf, say } from "./ui.tsx";
import "./styles.css";

const page = document.getElementById("app")!;

async function start() {
  watchInstall();
  startRouter();
  await startEngine(fetch(wasm));
  addDueBills();
  page.replaceChildren();
  render(<App />, page);

  // Asks the browser not to clear the data when it runs low on space.
  void navigator.storage?.persist?.();
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState !== "visible") return;
    addDueBills();
    void syncNow();
  });
  if (sharingAvailable) {
    effect(() => {
      void version.value;
      void syncNow();
    });
    effect(() => {
      if (removedFrom.value) say(`You were taken out of ${removedFrom.value}`);
    });
    addEventListener("online", () => void syncNow());
    resumeSignIn().catch((error) => {
      if (navigator.onLine) say(`Could not reach your Google account. ${messageOf(error)}`);
    });
  }
  // Some browsers refuse, for example in private windows. The site then simply needs a connection.
  if ("serviceWorker" in navigator && location.hostname !== "localhost") keepUpToDate().catch(() => {});
}

/** The site is kept on the device to work offline, so a new version waits until it is asked for. */
async function keepUpToDate() {
  const registration = await navigator.serviceWorker.register("/sw.js");
  let reloading = false;
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (reloading) location.reload();
  });
  const offer = () => {
    const waiting = registration.waiting;
    if (!waiting || !navigator.serviceWorker.controller) return;
    say("A new version is ready", {
      label: "Reload",
      run: () => {
        reloading = true;
        waiting.postMessage("activate");
      },
    });
  };
  offer();
  registration.addEventListener("updatefound", () => {
    const next = registration.installing;
    next?.addEventListener("statechange", () => {
      if (next.state === "installed") offer();
    });
  });
}

start().catch((error) => {
  page.replaceChildren();
  render(<Trouble message={messageOf(error)} />, page);
});
