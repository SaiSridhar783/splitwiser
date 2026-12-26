import { say } from "./ui.tsx";

/** Firebase is large and only sharing needs it, so it loads after the first page is on screen. */
const loading = () => import("./cloud.ts");

const cameBack = (groups: number) =>
  say(groups === 0 ? "Signed in" : groups === 1 ? "Signed in. 1 group is back." : `Signed in. ${groups} groups are back.`);

export async function resumeSignIn() {
  const groups = await (await loading()).resume();
  if (groups !== null) cameBack(groups);
}

/** True once signed in. False when the user changed their mind, or the page is on its way to Google. */
export async function signIn(): Promise<boolean> {
  const groups = await (await loading()).signIn();
  if (groups === null) return false;
  cameBack(groups);
  return true;
}

export const signOut = async () => (await loading()).signOut();
