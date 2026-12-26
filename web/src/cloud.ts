import { initializeApp } from "firebase/app";
import {
  getAuth, getRedirectResult, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signInWithRedirect, signOut as leave,
  type User as FirebaseUser,
} from "firebase/auth";
import { initializeFirestore, memoryLocalCache } from "firebase/firestore";
import { deleteAllReceipts } from "./receipts.ts";
import { storeOf } from "./store.ts";
import { account, arrived, connect, firebase, forgetDevice } from "./sync.ts";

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

/** Resumes an earlier sign-in. Returns how many groups there are if the page was just sent back by Google. */
export async function resume(): Promise<number | null> {
  // Waits for the redirect too, so that the account is known before anything asks for it.
  const returned = await getRedirectResult(auth).finally(() => onAuthStateChanged(auth, follow));
  if (!returned) return null;
  follow(returned.user);
  return arrived();
}

/** Returns how many groups there are, or null when the user changed their mind. */
export async function signIn(): Promise<number | null> {
  const google = new GoogleAuthProvider();
  google.setCustomParameters({ prompt: "select_account" });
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
    if (["auth/popup-closed-by-user", "auth/cancelled-popup-request"].includes((error as { code?: string }).code ?? "")) return null;
    throw error;
  }
}

export async function signOut() {
  forgetDevice();
  await deleteAllReceipts();
  await leave(auth);
}
