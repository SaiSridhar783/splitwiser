import { signal } from "@preact/signals";
import { useMemo } from "preact/hooks";
import init, { Engine } from "../engine/splitwise_wasm.js";
import { today } from "./format.ts";

const STATE = "splitwiser.state";
const STAMP = "splitwiser.stamp";

let engine: Engine | undefined;
let stamp: string | null = null;

/** Goes up whenever the data changed, in this tab or another one. Reading it redraws the screen. */
export const version = signal(0);

export class EngineError extends Error {
  constructor(readonly code: string, message: string) {
    super(message);
  }
}

export async function startEngine(wasm: BufferSource | Promise<Response>) {
  await init({ module_or_path: wasm });
  open();
  // Undefined in tests.
  globalThis.window?.addEventListener("storage", (event) => {
    if (event.key === STAMP) version.value++;
  });
}

/** What is saved, for rescuing it when the engine refuses to open it. */
export const savedState = () => localStorage.getItem(STATE);

function open() {
  const next = new Engine(localStorage.getItem(STATE) ?? undefined);
  engine?.free();
  engine = next;
  stamp = localStorage.getItem(STAMP);
}

/** Runs one engine command. Throws an {@link EngineError} with a message meant for the user. */
export function run<T>(cmd: string, payload?: object): T {
  // Another tab may have changed the data since; working on the old copy would undo that.
  if (!engine || localStorage.getItem(STAMP) !== stamp) open();
  const before = engine!.revision;
  const reply = JSON.parse(engine!.execute(JSON.stringify({ cmd, payload })));
  if (engine!.revision !== before) {
    save();
    version.value++;
  }
  if (!reply.ok) throw new EngineError(reply.error.code, reply.error.message);
  return reply.data;
}

function save() {
  try {
    localStorage.setItem(STATE, engine!.state());
    stamp = crypto.randomUUID();
    localStorage.setItem(STAMP, stamp);
  } catch {
    open();
    throw new EngineError("storage_error", "This browser has no room left to save. Nothing was changed.");
  }
}

/** Adds any recurring bills that came due, so that the balances include them. */
export const addDueBills = () => run("generate_due_recurring", { today_date: today() });

/** The answer to a reading command, kept up to date. */
export function useQuery<T>(cmd: string, payload?: object): T {
  const current = version.value;
  return useMemo(() => run<T>(cmd, payload), [current, cmd, JSON.stringify(payload)]);
}

/** Like {@link useQuery}, but null when it no longer exists, for example after someone else deleted it. */
export function useMaybe<T>(cmd: string, payload: object): T | null {
  const current = version.value;
  return useMemo(() => {
    try {
      return run<T>(cmd, payload);
    } catch (error) {
      if (error instanceof EngineError && error.code === "not_found") return null;
      throw error;
    }
  }, [current, cmd, JSON.stringify(payload)]);
}
