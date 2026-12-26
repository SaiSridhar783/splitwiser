import { useRef, useState } from "preact/hooks";
import { addDueBills, run, useQuery } from "../engine.ts";
import { currencyLabel } from "../format.ts";
import { Icon, type IconName } from "../icons.tsx";
import { deleteAllReceipts } from "../receipts.ts";
import { download, shareText } from "../share-out.ts";
import { signIn, signOut } from "../sign-in.ts";
import { account, overallStatus, sharingAvailable, unsaved } from "../sync.ts";
import type { Bootstrap, ExportFile, ThemeMode, User } from "../types.ts";
import {
  Avatar, Button, Card, Chevron, Choices, Confirm, Dialog, ErrorBanner, Field, Page, PersonFields, personForm, Row, say, Section,
  Tile, useAttempt,
} from "../ui.tsx";
import { InstallCard } from "./install-card.tsx";
import { savingState } from "./sharing.tsx";

type Open = "profile" | "sign-out" | "currency" | "rates" | "sample" | "erase" | "really-erase" | { restore: string } | null;

export function Account() {
  const { current_user: me, settings } = useQuery<Bootstrap>("get_bootstrap");
  const { version } = useQuery<{ version: string }>("ping");
  const [open, setOpen] = useState<Open>(null);
  const file = useRef<HTMLInputElement>(null);
  const { error, busy, attempt, dismiss } = useAttempt();
  const user = account.value;
  const close = () => setOpen(null);

  const backup = () => run<ExportFile>("export_backup_json");
  const saveBackup = () =>
    attempt(() => {
      const { filename, mime_type, content } = backup();
      download(filename, mime_type, content);
    });
  const shareBackup = () =>
    attempt(async () => {
      const { filename, mime_type, content } = backup();
      const files = [new File([content], filename, { type: mime_type })];
      if (!navigator.canShare?.({ files })) return download(filename, mime_type, content);
      await navigator.share({ files }).catch((problem) => {
        if (problem.name !== "AbortError") throw problem;
      });
    });
  const replace = (cmd: string, payload?: object) => {
    close();
    void attempt(async () => {
      run(cmd, payload);
      addDueBills();
      await deleteAllReceipts();
      say(cmd === "import_backup_json" ? "Backup restored" : cmd === "load_sample_data" ? "Sample data loaded" : "Everything was erased");
    });
  };

  return (
    <Page title="Account" tab>
      <ErrorBanner message={error} onDismiss={dismiss} />
      <Card>
        <Row
          title={me.name} subtitle={me.email || me.phone || me.upi_id || "Add your name and contact details"}
          leading={<Avatar name={me.name} color={me.avatar_color} size={56} />} trailing={<Icon name="edit" />}
          onClick={() => setOpen("profile")}
        />
      </Card>
      {sharingAvailable && (
        <Card>
          {user
            ? (
              <Row
                title={savingState[overallStatus.value][0]} subtitle={user.email} leading={<Tile icon={savingState[overallStatus.value][1]} />}
                trailing={<button type="button" class="text-button" onClick={() => setOpen("sign-out")}>Sign out</button>}
              />
            )
            : (
              <Row
                title={busy ? "One moment" : "Sign in with Google"} subtitle={<span class="wrap">Saves everything to your account, so it is there on any phone or browser</span>}
                leading={<Tile icon="account_circle" />} trailing={<Chevron />} onClick={() => attempt(signIn)}
              />
            )}
        </Card>
      )}
      <InstallCard />
      <Section title="Money">
        <Card>
          <Setting icon="pie_chart" title="Budgets" href="/budgets" />
          <Setting icon="repeat" title="Recurring bills" href="/recurring" />
          <Setting icon="insights" title="Insights" href="/insights" />
          <Setting
            icon="payments" title="Main currency" subtitle={`Totals are shown in ${currencyLabel(settings.default_currency)}`}
            onClick={() => setOpen("currency")}
          />
          <Setting icon="currency_exchange" title="Exchange rates" subtitle="Set by you, not updated online" onClick={() => setOpen("rates")} />
        </Card>
      </Section>
      <Section title="App">
        <Card padded>
          <div class="row-title" style="margin-bottom:10px">Appearance</div>
          <Choices<ThemeMode>
            options={[{ value: "system", label: "Automatic" }, { value: "light", label: "Light" }, { value: "dark", label: "Dark" }]}
            selected={settings.theme_mode} onSelect={(theme_mode) => attempt(() => run("update_settings", { theme_mode }))}
          />
        </Card>
      </Section>
      <Section title="Your data">
        <Card>
          <Setting icon="file_download" title="Save a backup" subtitle="Everything except receipt photos" onClick={saveBackup} />
          <Setting icon="share" title="Share a backup" onClick={shareBackup} />
          {!user && (
            <>
              <Setting icon="file_upload" title="Restore a backup" subtitle="Replaces what is in this browser" onClick={() => file.current?.click()} />
              <Setting icon="science" title="Load sample data" subtitle="Replaces what is in this browser" onClick={() => setOpen("sample")} />
              <Row title="Erase everything" danger leading={<Tile icon="delete_forever" danger />} onClick={() => setOpen("erase")} />
            </>
          )}
        </Card>
        <Card>
          <Setting
            icon="ios_share" title="Send the app to a friend" subtitle="Shares the link to this site"
            onClick={() => shareText(`Split costs with me on Splitwiser: ${location.origin}`)}
          />
        </Card>
      </Section>
      <p class="page-note">
        Splitwiser for the web, engine {version}. {user
          ? "Everything is saved to your account, except receipt photos. Only people you invite can see a group."
          : "Everything stays in this browser until you sign in."}
      </p>
      <input
        ref={file} type="file" accept="application/json,.json" hidden
        onChange={async (event) => {
          const input = event.currentTarget;
          const text = await input.files?.[0]?.text();
          input.value = "";
          if (text) setOpen({ restore: text });
        }}
      />

      {open === "profile" && <ProfileDialog user={me} onClose={close} />}
      {open === "currency" && <CurrencyDialog onClose={close} />}
      {open === "rates" && <RatesDialog onClose={close} />}
      {open === "sign-out" && (
        <Confirm
          title="Sign out?" confirm="Sign out" onClose={close}
          message={unsaved()
            ? "Some changes are not saved online yet. If you sign out now, they are lost. Check your connection and wait a moment to keep them."
            : "Your groups and expenses leave this browser, and come back when you sign in again. Receipt photos are only kept here, so they are deleted."}
          onConfirm={() => {
            close();
            void attempt(async () => {
              await signOut();
              say("Signed out");
            });
          }}
        />
      )}
      {open === "sample" && (
        <Confirm
          title="Load sample data?" confirm="Replace my data" onClose={close} onConfirm={() => replace("load_sample_data")}
          message="Everything in this browser is replaced with example friends, groups and expenses. Save a backup first if you want to keep your own."
        />
      )}
      {open && typeof open === "object" && (
        <Confirm
          title="Restore this backup?" confirm="Restore" onClose={close}
          message="Everything in this browser is replaced with what is in the backup."
          onConfirm={() => replace("import_backup_json", { json_content: open.restore })}
        />
      )}
      {open === "erase" && (
        <Confirm
          title="Erase everything?" confirm="Continue" onClose={close} onConfirm={() => setOpen("really-erase")}
          message="Every friend, group, expense and payment in this browser is deleted, and it cannot be undone. Save a backup first if you might need it."
        />
      )}
      {open === "really-erase" && <EraseDialog onClose={close} onErase={() => replace("reset_all_data")} />}
    </Page>
  );
}

const Setting = ({ icon, ...row }: { icon: IconName; title: string; subtitle?: string; href?: string; onClick?: () => void }) => (
  <Row {...row} leading={<Tile icon={icon} />} trailing={<Chevron />} />
);

function ProfileDialog({ user, onClose }: { user: User; onClose: () => void }) {
  const [form, setForm] = useState(personForm(user));
  const { error, attempt } = useAttempt();
  const save = () =>
    attempt(() => {
      run("update_profile", { ...form, name: form.name.trim() });
      onClose();
    });
  return (
    <Dialog title="Your profile" onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={save} disabled={!form.name.trim()}>Save</Button>
      </>
    }>
      <ErrorBanner message={error} />
      <PersonFields form={form} onChange={setForm} />
    </Dialog>
  );
}

function CurrencyDialog({ onClose }: { onClose: () => void }) {
  const { currencies, settings } = useQuery<Bootstrap>("get_bootstrap");
  const choose = (default_currency: string) => {
    run("update_settings", { default_currency });
    onClose();
  };
  return (
    <Dialog title="Main currency" onClose={onClose} buttons={<button type="button" class="text-button" onClick={onClose}>Close</button>}>
      <div class="flush">
        {currencies.map((currency) => (
          <Row
            key={currency.code} title={currency.code} subtitle={currency.name} onClick={() => choose(currency.code)}
            leading={<b class="symbol">{currency.symbol}</b>}
            trailing={currency.code === settings.default_currency && <span aria-label="Selected"><Icon name="check" /></span>}
          />
        ))}
      </div>
    </Dialog>
  );
}

function RatesDialog({ onClose }: { onClose: () => void }) {
  const { currencies, fx_rates } = useQuery<Bootstrap>("get_bootstrap");
  const [typed, setTyped] = useState<Record<string, string>>({});
  const { error, attempt } = useAttempt();
  const codes = [...new Set([...Object.keys(fx_rates.rates), ...currencies.map((currency) => currency.code)])].sort();
  const save = () =>
    attempt(() => {
      for (const [currency, text] of Object.entries(typed)) {
        const rate = Number(text);
        if (!(rate > 0)) throw new Error(`Enter a rate above 0 for ${currency}.`);
        run("update_fx_rate", { currency, rate_per_usd: rate });
      }
      onClose();
    });
  return (
    <Dialog title="Exchange rates" onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button onClick={save} disabled={Object.keys(typed).length === 0}>Save</Button>
      </>
    }>
      <p>How much of each currency equals 1 US dollar. Used only to add up totals across currencies.</p>
      <ErrorBanner message={error} />
      {codes.filter((code) => code !== "USD").map((code) => (
        <label key={code} class="pick">
          <b class="symbol">{code}</b>
          <span />
          <span class="small-input wide">
            <input
              aria-label={`${code} for 1 US dollar`} inputMode="decimal" value={typed[code] ?? String(fx_rates.rates[code] ?? "")}
              onInput={(event) => setTyped({ ...typed, [code]: event.currentTarget.value })}
            />
          </span>
        </label>
      ))}
    </Dialog>
  );
}

function EraseDialog({ onErase, onClose }: { onErase: () => void; onClose: () => void }) {
  const [typed, setTyped] = useState("");
  return (
    <Dialog title="Are you sure?" onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button danger onClick={onErase} disabled={typed.trim() !== "RESET"}>Erase everything</Button>
      </>
    }>
      <p>Type RESET to erase everything in this browser.</p>
      <Field label="RESET" value={typed} onInput={setTyped} quiet autocapitalize="characters" />
    </Dialog>
  );
}
