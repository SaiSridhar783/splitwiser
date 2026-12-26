import { useEffect, useState } from "preact/hooks";
import { useQuery } from "../engine.ts";
import type { IconName } from "../icons.tsx";
import { copy, shareText } from "../share-out.ts";
import { signIn } from "../sign-in.ts";
import { account, needsName, sharedGroups, shareGroup, sharingAvailable, stopSharing, syncStatus } from "../sync.ts";
import type { Group, User } from "../types.ts";
import { Button, Card, Chevron, Dialog, ErrorBanner, Field, Row, Tile, useAttempt } from "../ui.tsx";

export const formatCode = (code: string) => code.match(/.{1,6}/g)!.join("-");

/** Works for people with the Android app as well: it finds the code anywhere in the message. */
export const inviteMessage = (group: string, code: string, site = location.origin) =>
  [
    `Join "${group}" on Splitwiser so we can all add expenses.`,
    "",
    `Open this on any phone or computer: ${site}/#/join/${formatCode(code)}`,
    "",
    'Have the Android app? Open Groups, tap "Join with a code" and paste this whole message.',
  ].join("\n");

/** Remembers which group was being shared while Google has the page. */
const RESUME = "splitwiser.sharing";

/** Says whether a group is online, and opens the way to get others into it. */
export function SharingCard({ group }: { group: Group }) {
  const [open, setOpen] = useState(false);
  const signedIn = account.value !== null;
  useEffect(() => {
    if (!signedIn || sessionStorage.getItem(RESUME) !== group.id) return;
    sessionStorage.removeItem(RESUME);
    setOpen(true);
  }, [signedIn, group.id]);
  if (!sharingAvailable) return null;

  const info = sharedGroups.value.get(group.id);
  const status = signedIn ? syncStatus.value[group.id] : "signed-out";
  const [subtitle, icon] = ((): [string, IconName] => {
    if (!info) return ["Everyone adds expenses from their own phone", "group_add"];
    if (status === "saving") return ["Saving online", "cloud_sync"];
    if (status === "signed-out") return ["Not syncing. Sign in with Google in Account.", "cloud_off"];
    if (status === "offline") return ["No connection. Your changes are sent once you are back online.", "cloud_off"];
    return ["Saved online", "cloud_done"];
  })();
  return (
    <Card>
      <Row
        title={!info ? "Invite others" : info.joined_count === 1 ? "Shared, nobody has joined yet" : `Shared, on ${info.joined_count} phones`}
        subtitle={<span class="wrap">{subtitle}</span>} onClick={() => setOpen(true)} leading={<Tile icon={icon} />} trailing={<Chevron />}
      />
      {open && (info
        ? <InviteDialog group={group} code={info.code} onClose={() => setOpen(false)} />
        : <StartSharing group={group} onClose={() => setOpen(false)} />)}
    </Card>
  );
}

function StartSharing({ group, onClose }: { group: Group; onClose: () => void }) {
  const me = useQuery<User>("get_profile");
  const user = account.value;
  // Google normally supplies the name.
  const askName = user !== null && !user.name && needsName(me);
  const [name, setName] = useState("");
  const { error, busy, attempt } = useAttempt();
  const go = () =>
    attempt(async () => {
      if (!account.value) {
        sessionStorage.setItem(RESUME, group.id);
        if (!(await signIn())) return;
        sessionStorage.removeItem(RESUME);
      }
      // This turns into the invitation by itself once the group is shared.
      await shareGroup(group.id, name.trim() || null);
    });
  return (
    <Dialog title={`Share "${group.name}"?`} onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={go} disabled={busy || (askName && !name.trim())}>
          {busy ? "One moment" : user ? "Share group" : "Continue with Google"}
        </Button>
      </>
    }>
      <p>
        This group is saved online, and everyone you invite can see and change it. Your other groups stay in this browser.
      </p>
      {askName && <Field label="Your name, for the others" value={name} onInput={setName} autocapitalize="words" />}
      <ErrorBanner message={error} />
    </Dialog>
  );
}

function InviteDialog({ group, code, onClose }: { group: Group; code: string; onClose: () => void }) {
  const [copied, setCopied] = useState(false);
  const message = inviteMessage(group.name, code);
  return (
    <Dialog title={`Invite to "${group.name}"`} onClose={onClose} buttons={
      <button type="button" class="text-button" onClick={onClose}>Done</button>
    }>
      <div class="code">{formatCode(code)}</div>
      <p>Anyone with this code can see and change the group, so only send it to people in it.</p>
      <Button icon="send" onClick={() => shareText(message)}>Send invitation</Button>
      <Button secondary icon="content_copy" onClick={() => copy(message).then(() => setCopied(true))}>
        {copied ? "Copied" : "Copy invitation"}
      </Button>
      <button type="button" class="text-button danger" onClick={() => { onClose(); stopSharing(group.id); }}>
        Stop syncing in this browser
      </button>
    </Dialog>
  );
}
