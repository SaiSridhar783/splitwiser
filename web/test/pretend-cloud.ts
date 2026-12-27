import { type Batch, type Cloud, NotAllowed, PERSONAL } from "../src/sync.ts";
import type { SharedRecord } from "../src/types.ts";

/** Follows the same rules as firestore.rules, in memory. Keep the two in step; `rules.live.ts` checks the real ones. */
export class PretendServer {
  offline = false;
  /** Counts what would be billed. */
  writes = 0;
  /** By group code, or by account for what is theirs alone. */
  private records = new Map<string, Map<string, SharedRecord & { at: number }>>();
  private groups = new Map<string, { invite: string | null; people: Map<string, string | null>; claims: Map<string, string> }>();
  private invites = new Map<string, string>();
  private accounts = new Map<string, Map<string, string>>();
  private listeners = new Set<{ place: string; send: () => void; lost: () => void }>();
  private clock = 1_000;

  recordsOf = (place: string) => [...(this.records.get(place)?.values() ?? [])];
  groupsOf = (account: string) => [...(this.accounts.get(account)?.keys() ?? [])];
  peopleIn = (code: string) => [...(this.groups.get(code)?.people.keys() ?? [])];

  /** A group from before groups had people: only records, and a code that whoever had it could use. */
  addOld(account: string, code: string, member: string, records: SharedRecord[]) {
    this.records.set(code, new Map(records.map((record) => [record.id, { ...record, at: ++this.clock }])));
    this.mine(account).set(code, member);
  }

  goOffline() {
    this.offline = true;
    for (const listener of [...this.listeners]) {
      this.listeners.delete(listener);
      listener.lost();
    }
  }

  private mine(account: string) {
    const groups = this.accounts.get(account) ?? new Map<string, string>();
    this.accounts.set(account, groups);
    return groups;
  }

  private batch(place: string, after: number): Batch {
    const found = this.recordsOf(place).filter((record) => record.at > after);
    return {
      records: found.map(({ at: _, ...record }) => record),
      cursor: Math.max(after, ...found.map((record) => record.at)),
    };
  }

  private tell(place: string) {
    for (const listener of [...this.listeners]) if (listener.place === place) listener.send();
  }

  private listenTo(place: string, send: () => void, lost: () => void) {
    if (this.offline) {
      queueMicrotask(lost);
      return () => {};
    }
    const listener = { place, send, lost };
    this.listeners.add(listener);
    queueMicrotask(() => this.listeners.has(listener) && send());
    return () => void this.listeners.delete(listener);
  }

  as(account: string): Cloud {
    const mine = this.mine(account);
    const isIn = (code: string) => this.groups.get(code)?.people.has(account) ?? false;
    const placeOf = (code: string) => (code === PERSONAL ? `account ${account}` : code);
    const reach = async (code?: string) => {
      await Promise.resolve();
      if (this.offline) throw new Error("No connection.");
      if (code !== undefined && code !== PERSONAL && !isIn(code)) throw new NotAllowed();
    };
    /** Opening a link lets someone look. Only those who have joined can change anything. */
    const reachJoined = async (code: string) => {
      await reach(code);
      if (code !== PERSONAL && this.groups.get(code)!.people.get(account) == null) throw new NotAllowed();
    };
    const isTaken = (code: string, member: string) => {
      const { claims, people } = this.groups.get(code)!;
      const holder = claims.get(member);
      return holder !== undefined && holder !== account && people.get(holder) === member;
    };
    /** Whoever has joined decides on their own details. All that others can say is that they are taken out. */
    const mayStore = (code: string, next: SharedRecord, old?: SharedRecord) => {
      if (code === PERSONAL || next.kind !== "member" || next.id === `member:${this.groups.get(code)!.people.get(account)}`) return true;
      const saysJoined = (record?: SharedRecord) => record !== undefined && JSON.parse(record.body).joined === true;
      const withoutRemoval = (record: SharedRecord) => JSON.stringify({ ...JSON.parse(record.body), removed: true });
      return old && saysJoined(old) ? withoutRemoval(old) === withoutRemoval(next) : !saysJoined(next);
    };
    const groupsChanged = () => this.tell(`groups of ${account}`);
    const setInvite = (code: string, invite: string | null) => {
      const group = this.groups.get(code)!;
      if (group.invite) this.invites.delete(group.invite);
      if (invite) this.invites.set(invite, code);
      group.invite = invite;
      for (const [who, as] of group.people) if (as === null && who !== account) group.people.delete(who);
    };
    const leave = (code: string) => {
      const group = this.groups.get(code);
      group?.people.delete(account);
      if (group && [...group.people.values()].every((member) => member === null)) {
        if (group.invite) this.invites.delete(group.invite);
        this.groups.delete(code);
        this.records.delete(code);
      }
      mine.delete(code);
    };
    return {
      push: async (code, records) => {
        await reachJoined(code);
        const known = this.records.get(placeOf(code)) ?? new Map();
        this.records.set(placeOf(code), known);
        const stored = records.filter((record) => record.version > (known.get(record.id)?.version ?? 0));
        if (!stored.every((record) => mayStore(code, record, known.get(record.id)))) throw new NotAllowed();
        for (const record of stored) known.set(record.id, { ...record, at: ++this.clock });
        this.writes += stored.length;
        this.tell(placeOf(code));
        return stored;
      },
      fetch: async (code) => {
        await reach(code);
        return this.batch(placeOf(code), 0);
      },
      listen: (code, cursor, onBatch, onLost) => {
        let seen = cursor;
        return this.listenTo(placeOf(code), () => {
          if (code !== PERSONAL && !isIn(code)) return onLost();
          const batch = this.batch(placeOf(code), seen);
          seen = batch.cursor;
          onBatch(batch);
        }, onLost);
      },
      watchGroups: (onGroups, onLost) => this.listenTo(`groups of ${account}`, () => onGroups(new Map(mine)), onLost),
      open: async (code, member, old) => {
        await reach();
        const group = this.groups.get(code);
        if (group && isTaken(code, member)) throw new NotAllowed();
        if (group?.people.has(account) || (old && this.invites.get(code) === code)) group!.people.set(account, member);
        else if (group) throw new NotAllowed();
        else {
          this.groups.set(code, { invite: old ? code : null, people: new Map([[account, member]]), claims: new Map() });
          if (old) this.invites.set(code, code);
        }
        mine.set(code, member);
        groupsChanged();
      },
      claim: async (code, member) => {
        await reach(code);
        if (!isTaken(code, member)) this.groups.get(code)!.claims.set(member, account);
      },
      isIn: async (code) => {
        await reach();
        return isIn(code);
      },
      leave: async (code) => {
        await reach();
        leave(code);
        groupsChanged();
      },
      erase: async () => {
        await reach();
        for (const code of [...mine.keys()]) leave(code);
        this.records.delete(placeOf(PERSONAL));
        groupsChanged();
      },
      shutOut: async (code, member) => {
        await reachJoined(code);
        const { people } = this.groups.get(code)!;
        const theirs = [...people].filter(([who, as]) => as === member && who !== account);
        for (const [who] of theirs) people.delete(who);
        if (theirs.length === 0) return;
        setInvite(code, null);
        this.tell(code);
      },
      invite: async (code) => {
        await reach(code);
        return this.groups.get(code)!.invite;
      },
      setInvite: async (code, invite) => {
        await reachJoined(code);
        setInvite(code, invite);
      },
      enter: async (invite) => {
        await reach();
        const code = this.invites.get(invite);
        if (code === undefined) return null;
        const { people } = this.groups.get(code)!;
        if (!people.has(account)) people.set(account, null);
        return code;
      },
    };
  }
}
