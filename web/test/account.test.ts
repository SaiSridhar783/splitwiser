/** Deleting an account on the website, with a pretend Google. */
import { afterAll, beforeEach, expect, mock, test } from "bun:test";
import type { PretendServer } from "./pretend-cloud.ts";

const page = globalThis as Record<string, any>;
const notes = new Map<string, string>();
const before = { ...page };
Object.assign(page, {
  __FIREBASE__: { apiKey: "x", projectId: "demo" },
  location: { hostname: "demo.firebaseapp.com", hash: "" },
  history: { state: null },
  sessionStorage: {
    getItem: (key: string) => notes.get(key) ?? null,
    setItem: (key: string, value: string) => void notes.set(key, value),
    removeItem: (key: string) => void notes.delete(key),
  },
});
afterAll(() => {
  for (const name of ["__FIREBASE__", "location", "history", "sessionStorage"]) {
    if (name in before) page[name] = before[name];
    else delete page[name];
  }
});

const user = (uid: string) => ({ uid, displayName: uid, email: null });
const OperationType = { SIGN_IN: "signIn", REAUTHENTICATE: "reauthenticate" };
const auth: { currentUser: ReturnType<typeof user> | null } = { currentUser: null };
let deleted: string[] = [];
let answer: { user: ReturnType<typeof user>; operationType: string } | null = null;
let reachable = true;
const toGoogle = async () => {
  if (!reachable) throw Object.assign(new Error("Firebase: Error"), { code: "auth/network-request-failed" });
};
mock.module("firebase/app", () => ({ initializeApp: () => ({}) }));
mock.module("firebase/auth", () => ({
  OperationType, getAuth: () => auth, onAuthStateChanged: () => {}, getRedirectResult: async () => answer,
  GoogleAuthProvider: class { setCustomParameters() {} },
  signInWithRedirect: toGoogle, reauthenticateWithRedirect: toGoogle, signInWithPopup: toGoogle, reauthenticateWithPopup: toGoogle,
  signOut: async () => void (auth.currentUser = null),
  deleteUser: async ({ uid }: { uid: string }) => void deleted.push(uid),
}));
mock.module("firebase/firestore", () => ({ initializeFirestore: () => ({}), memoryLocalCache: () => ({}) }));
mock.module("../src/receipts.ts", () => ({ deleteAllReceipts: async () => {} }));
let server: PretendServer;
mock.module("../src/store.ts", () => ({ storeOf: (_: unknown, uid: string) => server.as(uid) }));

const { deleteAccount, resume, signIn, signOut } = await import("../src/cloud.ts");
const { PretendServer: Server } = await import("./pretend-cloud.ts");
const { freshEngine } = await import("./browser.ts");

/** The page opens again after Google sent it back. */
const comeBack = (uid: string, operationType: string) => {
  auth.currentUser = user(uid);
  answer = { user: auth.currentUser, operationType };
  return resume();
};

beforeEach(async () => {
  server = new Server();
  deleted = [];
  reachable = true;
  notes.clear();
  await signOut().catch(() => {});
  await freshEngine();
});

test("an account is deleted after Google confirmed who it is", async () => {
  await comeBack("asha", OperationType.SIGN_IN);
  await deleteAccount();
  expect(await comeBack("asha", OperationType.REAUTHENTICATE)).toBe("Your account is deleted");
  expect(deleted).toEqual(["asha"]);
});

test("a deletion that never got to Google does not happen at the next sign-in", async () => {
  await comeBack("asha", OperationType.SIGN_IN);
  reachable = false;
  await expect(deleteAccount()).rejects.toThrow("could not be deleted");
  reachable = true;
  await signOut();
  await signIn();
  expect(await comeBack("rohan", OperationType.SIGN_IN)).toBe(0);
  expect(deleted).toEqual([]);
});

test("going back from Google's page and signing in as someone else deletes nobody", async () => {
  await comeBack("asha", OperationType.SIGN_IN);
  // The browser shows the page as it was, without opening it again.
  await deleteAccount();
  await signOut();
  await signIn();
  expect(await comeBack("rohan", OperationType.SIGN_IN)).toBe(0);
  expect(deleted).toEqual([]);
});
