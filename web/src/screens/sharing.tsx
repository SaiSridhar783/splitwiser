import { useEffect, useState } from "preact/hooks";
import type { IconName } from "../icons.tsx";
import { formatCode, inviteMessage } from "../invite.ts";
import { copy, shareText } from "../share-out.ts";
import { signIn } from "../sign-in.ts";
import { account, cancelInvite, inviteTo, sharedGroups, sharingAvailable, type SyncStatus, syncStatus } from "../sync.ts";
import type { Group } from "../types.ts";
import { Button, Card, Chevron, Dialog, ErrorBanner, Row, Tile, useAttempt } from "../ui.tsx";

/** Remembers which group was being shared while Google has the page. */
const RESUME = "splitwiser.sharing";

/** What to say about how far saving has got. */
export const savingState: Record<SyncStatus | "signed-out", [string, IconName]> = {
  "signed-out": ["Only on this device. Sign in to save it and share it.", "cloud_off"],
  offline: ["No connection. Your changes are saved online once you are back.", "cloud_off"],
  saving: ["Saving online", "cloud_sync"],
  saved: ["Saved online", "cloud_done"],
};

/** Says whether a group is saved online, and opens the way to get others into it. */
export function SharingCard({ group }: { group: Group }) {
  const [open, setOpen] = useState(false);
  const signedIn = account.value !== null;
  useEffect(() => {
    if (!signedIn || sessionStorage.getItem(RESUME) !== group.id) return;
    sessionStorage.removeItem(RESUME);
    setOpen(true);
  }, [signedIn, group.id]);
  if (!sharingAvailable) return null;

  const { joined_count: joined = 1, unread_count: unread = 0 } = sharedGroups.value.get(group.id) ?? {};
  const [saving, icon] = savingState[signedIn ? syncStatus.value[group.id] ?? "saving" : "signed-out"];
  const subtitle = unread > 0 ? "This version cannot show everything in this group, so the balances may be off. Reload to update." : saving;
  return (
    <Card>
      <Row
        title={joined === 1 ? "Invite others" : joined === 2 ? "Shared with 1 other person" : `Shared with ${joined - 1} others`}
        subtitle={<span class="wrap">{subtitle}</span>} onClick={() => setOpen(true)}
        leading={<Tile icon={joined === 1 ? "group_add" : icon} />} trailing={<Chevron />}
      />
      {open && (signedIn
        ? <InviteDialog group={group} onClose={() => setOpen(false)} />
        : <SignInDialog group={group} onClose={() => setOpen(false)} />)}
    </Card>
  );
}

function SignInDialog({ group, onClose }: { group: Group; onClose: () => void }) {
  const { error, busy, attempt } = useAttempt();
  const go = () =>
    attempt(async () => {
      // This turns into the invitation by itself once signed in.
      sessionStorage.setItem(RESUME, group.id);
      await signIn();
    });
  return (
    <Dialog title={`Invite to "${group.name}"`} onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={go} disabled={busy}>{busy ? "One moment" : "Continue with Google"}</Button>
      </>
    }>
      <p>Sign in so the others can see it is you. Your groups are then saved to your account, and only people you invite can see them.</p>
      <ErrorBanner message={error} />
    </Dialog>
  );
}

function InviteDialog({ group, onClose }: { group: Group; onClose: () => void }) {
  const [invite, setInvite] = useState<string | null>(null);
  const [cancelled, setCancelled] = useState(false);
  const [copied, setCopied] = useState(false);
  const { error, busy, attempt, dismiss } = useAttempt();
  const create = () =>
    attempt(async () => {
      dismiss();
      setInvite(await inviteTo(group.id));
      setCancelled(false);
      setCopied(false);
    });
  useEffect(() => void create(), []);
  const cancel = () =>
    attempt(async () => {
      await cancelInvite(group.id);
      setInvite(null);
      setCancelled(true);
    });
  const message = invite && inviteMessage(group.name, invite, location.origin);
  return (
    <Dialog title={`Invite to "${group.name}"`} onClose={onClose} buttons={
      <button type="button" class="text-button" onClick={onClose}>Done</button>
    }>
      <ErrorBanner message={error} />
      {message && (
        <>
          <div class="code">{formatCode(invite)}</div>
          <p>Anyone with this link can join the group, so only send it to people who belong in it.</p>
          <Button icon="send" onClick={() => shareText(message)}>Send invitation</Button>
          <Button secondary icon="content_copy" onClick={() => copy(message).then(() => setCopied(true))}>
            {copied ? "Copied" : "Copy invitation"}
          </Button>
          <button type="button" class="text-button danger" disabled={busy} onClick={cancel}>Cancel this link</button>
        </>
      )}
      {cancelled && <p>The link no longer works. Everyone who already joined is still in the group.</p>}
      {!invite && (cancelled || error) && (
        <Button secondary onClick={create} disabled={busy}>{error ? "Try again" : "Make a new link"}</Button>
      )}
      {!invite && !cancelled && !error && <p class="muted" role="status">Making a link</p>}
    </Dialog>
  );
}
