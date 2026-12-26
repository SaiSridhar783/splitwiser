import { useEffect, useState } from "preact/hooks";
import { useQuery } from "../engine.ts";
import { peopleCount } from "../format.ts";
import { goInstead } from "../router.ts";
import { signIn } from "../sign-in.ts";
import { account, codeIn, type Found, findGroup, joinGroup, needsName } from "../sync.ts";
import type { User } from "../types.ts";
import { Avatar, Button, Card, ErrorBanner, Field, messageOf, Page, Section, TextArea, useAttempt } from "../ui.tsx";

export function Join({ code }: { code: string | undefined }) {
  return <Page title="Join a group">{account.value ? <Finder start={code ?? ""} /> : <SignInFirst />}</Page>;
}

function SignInFirst() {
  const { error, busy, attempt } = useAttempt();
  return (
    <Card>
      <div class="form">
        <p>Sign in so the others can see it is you, and so your groups come back if you change phones.</p>
        <Button onClick={() => attempt(signIn)} disabled={busy}>{busy ? "One moment" : "Continue with Google"}</Button>
        <ErrorBanner message={error} />
      </div>
    </Card>
  );
}

const SOMEONE_NEW = "new";

function Finder({ start }: { start: string }) {
  const me = useQuery<User>("get_profile");
  const [text, setText] = useState(start);
  const [found, setFound] = useState<Found | null>(null);
  const [member, setMember] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [searching, setSearching] = useState(false);
  const [tries, setTries] = useState(0);
  const { error, attempt, dismiss, fail } = useAttempt();

  // Looks the group up as soon as there is a code in the text; no button to press.
  const code = codeIn(text);
  useEffect(() => {
    setFound(null);
    setMember(null);
    dismiss();
    if (!code) return;
    let current = true;
    setSearching(true);
    findGroup(code)
      .then((group) => {
        if (!current) return;
        setFound(group);
        setMember(group.preview.suggested_member_id);
      }, (problem) => current && fail(messageOf(problem)))
      .finally(() => current && setSearching(false));
    return () => {
      current = false;
    };
  }, [code, tries]);

  const preview = found?.preview;
  const askName = member === SOMEONE_NEW && needsName(me);
  const join = () =>
    attempt(() => {
      const group = joinGroup(found!, member === SOMEONE_NEW ? null : member, name.trim() || null);
      goInstead(`/groups/${group.id}`);
    });

  return (
    <>
      <TextArea label="Paste the invitation or its code" value={text} onInput={setText} onPage />
      <div style="height:12px" />
      <ErrorBanner message={error} />
      {error && !found && <Button secondary onClick={() => setTries(tries + 1)}>Try again</Button>}
      {!text.trim() && (
        <p class="page-note">Ask someone in the group to open it, tap "Invite others" and send you the message.</p>
      )}
      {searching && <p class="page-note" role="status">Looking for the group</p>}
      {preview && (
        <div class="found">
          <h2>{preview.name}</h2>
          <p class="muted">
            {preview.already_joined
              ? "You are already in this group."
              : preview.members.length === 1 ? "1 person so far" : peopleCount(preview.members.length)}
          </p>
        </div>
      )}
      {preview?.already_joined && (
        <Button onClick={() => goInstead(`/groups/${preview.group_id}`)}>Open group</Button>
      )}
      {preview && !preview.already_joined && (
        <>
          <Section title="Which one is you?">
            <Card>
              {[...preview.members, { id: SOMEONE_NEW, name: "I am not on the list", avatar_color: "", joined: false }].map((person) => (
                <label key={person.id} class="row">
                  {person.id !== SOMEONE_NEW && <Avatar name={person.name} color={person.avatar_color} />}
                  <span class="row-text">
                    <span class="row-title">{person.name}</span>
                    {person.joined && <span class="row-subtitle">Already joined from a phone</span>}
                    {person.id === SOMEONE_NEW && <span class="row-subtitle">Adds you to the group</span>}
                  </span>
                  <input type="radio" class="radio" name="member" checked={member === person.id} onChange={() => setMember(person.id)} />
                </label>
              ))}
            </Card>
          </Section>
          <div class="stack" style="margin-top:12px">
            {askName && <Field label="Your name" value={name} onInput={setName} onPage autocapitalize="words" />}
            <Button onClick={join} disabled={!member || (askName && !name.trim())}>Join group</Button>
          </div>
        </>
      )}
    </>
  );
}
