import type { Batch, Cloud } from "../src/sync.ts";
import type { SharedRecord } from "../src/types.ts";

/** Follows the same rules as firestore.rules, in memory. Keep the two in step. */
export class PretendServer {
  offline = false;
  private groups = new Map<string, Map<string, SharedRecord & { at: number }>>();
  private members = new Map<string, Map<string, string>>();
  private listeners = new Set<{ code: string; send: () => void; lost: () => void }>();
  private clock = 1_000;

  recordsOf = (code: string) => [...(this.groups.get(code)?.values() ?? [])];
  groupsOf = (account: string) => [...(this.members.get(account)?.keys() ?? [])];

  goOffline() {
    this.offline = true;
    for (const listener of [...this.listeners]) {
      this.listeners.delete(listener);
      listener.lost();
    }
  }

  private async reach() {
    await Promise.resolve();
    if (this.offline) throw new Error("No connection.");
  }

  private batch(code: string, after: number): Batch {
    const found = this.recordsOf(code).filter((record) => record.at > after);
    return {
      records: found.map(({ at: _, ...record }) => record),
      cursor: Math.max(after, ...found.map((record) => record.at)),
    };
  }

  as(account: string): Cloud {
    const mine = this.members.get(account) ?? new Map<string, string>();
    this.members.set(account, mine);
    return {
      push: async (code, records) => {
        await this.reach();
        const group = this.groups.get(code) ?? new Map();
        this.groups.set(code, group);
        const stored = records.filter((record) => record.version > (group.get(record.id)?.version ?? 0));
        for (const record of stored) group.set(record.id, { ...record, at: ++this.clock });
        for (const listener of this.listeners) if (listener.code === code) listener.send();
        return stored;
      },
      fetch: async (code) => {
        await this.reach();
        return this.batch(code, 0);
      },
      listen: (code, cursor, onBatch, onLost) => {
        if (this.offline) {
          queueMicrotask(onLost);
          return () => {};
        }
        let seen = cursor;
        const listener = {
          code,
          send: () => {
            const batch = this.batch(code, seen);
            seen = batch.cursor;
            onBatch(batch);
          },
          lost: onLost,
        };
        this.listeners.add(listener);
        queueMicrotask(listener.send);
        return () => void this.listeners.delete(listener);
      },
      remember: async (code, member) => {
        await this.reach();
        mine.set(code, member);
      },
      forget: async (code) => {
        await this.reach();
        mine.delete(code);
      },
      remembered: async () => {
        await this.reach();
        return [...mine].map(([code, member]) => ({ code, member }));
      },
    };
  }
}
