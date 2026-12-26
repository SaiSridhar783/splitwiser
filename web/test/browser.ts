/** What the engine needs from a browser, for tests. */
import { startEngine } from "../src/engine.ts";

class MemoryStorage {
  private items = new Map<string, string>();
  getItem = (key: string) => this.items.get(key) ?? null;
  setItem = (key: string, value: string) => void this.items.set(key, value);
  removeItem = (key: string) => void this.items.delete(key);
  clear = () => this.items.clear();
}

export async function freshEngine() {
  globalThis.localStorage = new MemoryStorage() as unknown as Storage;
  await startEngine(await Bun.file(new URL("../engine/splitwise_wasm_bg.wasm", import.meta.url)).arrayBuffer());
}
