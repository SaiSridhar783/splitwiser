import { initializeApp } from "firebase/app";
import {
  deleteUser, getAuth, getRedirectResult, GoogleAuthProvider, onAuthStateChanged, OperationType, reauthenticateWithPopup, reauthenticateWithRedirect,
  signInWithPopup, signInWithRedirect, signOut as leave, type User as FirebaseUser,
} from "firebase/auth";
import { initializeFirestore, memoryLocalCache } from "firebase/firestore";
import { deleteAllReceipts } from "./receipts.ts";
import { storeOf } from "./store.ts";
import { account, arrived, connect, eraseAccount, firebase, forgetDevice } from "./sync.ts";
import { messageOf } from "./ui.tsx";

/** Google sign-in. */

const authDomain = `${firebase!.projectId}.firebaseapp.com`;
const app = initializeApp({ ...firebase!, authDomain });
const auth = getAuth(app);
// The engine already keeps everything, so Firestore's own disk cache is off.
const db = initializeFirestore(app, { localCache: memoryLocalCache() });

function follow(user: FirebaseUser | null) {
  if (user?.uid === account.peek()?.id) return;
  connect(user && storeOf(db, user.uid), user && { id: user.uid, name: user.displayName, email: user.email });
}

/** Remembers what the page was sent to Google for. */
const DELETING = "splitwiser.deleting";

/** Resumes an earlier sign-in. If the page was just sent back by Google, returns how many groups there are, or what to say. */
export async function resume(): Promise<number | string | null> {
  const deleting = sessionStorage.getItem(DELETING) !== null;
  sessionStorage.removeItem(DELETING);
  try {
    // Waits for the redirect too, so that the account is known before anything asks for it.
    const returned = await getRedirectResult(auth).finally(() => onAuthStateChanged(auth, follow));
    if (!returned) return null;
    follow(returned.user);
    // Only an answer to that very question deletes anything. The note may be left from a time the page never got to Google.
    if (!deleting || returned.operationType !== OperationType.REAUTHENTICATE) return await arrived();
    await finishDeleting(returned.user);
    return "Your account is deleted";
  } catch (error) {
    if (deleting) return messageOf(asDeleting(error));
    throw error;
  }
}

/** Returns how many groups there are, or null when the user changed their mind. */
export async function signIn(): Promise<number | null> {
  const google = askForAccount();
  // On its own address the page can go to Google and come back, which also works from an iPhone's Home
  // Screen. Anywhere else, browsers only allow a separate window.
  if (location.hostname === authDomain) {
    await signInWithRedirect(auth, google);
    return null;
  }
  try {
    follow((await signInWithPopup(auth, google)).user);
    return await arrived();
  } catch (error) {
    if (changedMind(error)) return null;
    throw error;
  }
}

function askForAccount() {
  const google = new GoogleAuthProvider();
  google.setCustomParameters({ prompt: "select_account" });
  return google;
}

const codeOf = (error: unknown) => (error as { code?: string }).code ?? "";
const changedMind = (error: unknown) => ["auth/popup-closed-by-user", "auth/cancelled-popup-request"].includes(codeOf(error));

/** Firebase only deletes an account right after signing in, so Google asks once more who it is. */
export async function deleteAccount(): Promise<boolean> {
  const user = auth.currentUser;
  if (!user) throw new Error("Sign in with Google first.");
  if (location.hostname === authDomain) {
    sessionStorage.setItem(DELETING, "yes");
    try {
      await reauthenticateWithRedirect(user, askForAccount());
    } catch (error) {
      sessionStorage.removeItem(DELETING);
      throw asDeleting(error);
    }
    return false;
  }
  try {
    await finishDeleting((await reauthenticateWithPopup(user, askForAccount())).user);
    return true;
  } catch (error) {
    if (changedMind(error)) return false;
    throw asDeleting(error);
  }
}

async function finishDeleting(user: FirebaseUser) {
  await eraseAccount(() => deleteUser(user));
  forgetDevice();
  await deleteAllReceipts();
}

/** Firebase's own messages are written for programmers. */
function asDeleting(error: unknown): unknown {
  if (codeOf(error) === "auth/user-mismatch") return new Error("That was a different Google account, so nothing was deleted.");
  return codeOf(error).startsWith("auth/") ? new Error("Your account could not be deleted. Check your internet and try again.") : error;
}

export async function signOut() {
  forgetDevice();
  await deleteAllReceipts();
  await leave(auth);
}
