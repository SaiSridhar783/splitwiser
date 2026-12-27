import { say } from "./ui.tsx";

/** Firebase is large and only accounts need it, so it loads after the first page is on screen. */
const loading = () => import("./cloud.ts");

const cameBack = (groups: number) =>
  say(groups === 0 ? "Signed in" : `Signed in. You have ${groups === 1 ? "1 group" : `${groups} groups`}.`);

export async function resumeSignIn() {
  const result = await (await loading()).resume();
  if (typeof result === "string") say(result);
  else if (result !== null) cameBack(result);
}

/** True once signed in. False when the user changed their mind, or the page is on its way to Google. */
export async function signIn(): Promise<boolean> {
  const groups = await (await loading()).signIn();
  if (groups === null) return false;
  cameBack(groups);
  return true;
}

export const signOut = async () => (await loading()).signOut();

/** True once the account is gone. False when the user changed their mind, or the page is on its way to Google. */
export const deleteAccount = async () => (await loading()).deleteAccount();
