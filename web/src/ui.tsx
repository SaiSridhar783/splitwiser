import { signal } from "@preact/signals";
import type { ButtonHTMLAttributes, ComponentChildren, InputHTMLAttributes } from "preact";
import { useEffect, useId, useRef, useState } from "preact/hooks";
import { currencyCodes, currencyLabel, friendlyDate, initials, shown } from "./format.ts";
import { Icon, type IconName } from "./icons.tsx";
import { back } from "./router.ts";
import type { CurrencyAmount, CurrencyInfo, User } from "./types.ts";

type Children = { children?: ComponentChildren };

// Pages

export function Page({ title, tab, close, actions, footer, children }: Children & {
  title: string;
  /** One of the four main pages: a large title and no Back button. */
  tab?: boolean;
  close?: boolean;
  actions?: ComponentChildren;
  footer?: ComponentChildren;
}) {
  useEffect(() => {
    document.title = title === "Groups" ? "Splitwiser" : `${title} · Splitwiser`;
  }, [title]);
  return (
    <>
      <header class={tab ? "top large" : "top"}>
        {!tab && <IconButton icon={close ? "close" : "arrow_back"} label={close ? "Close" : "Back"} onClick={back} />}
        <h1>{title}</h1>
        {actions}
      </header>
      <div class={footer ? "content with-footer" : "content"}>{children}</div>
      {footer && <footer class="footer">{footer}</footer>}
    </>
  );
}

export function Section({ title, action, children }: Children & {
  title: string;
  action?: { label: string; href?: string; onClick?: () => void } | null;
}) {
  return (
    <section>
      <div class="section-head">
        <h2>{title}</h2>
        {action && (action.href
          ? <a class="text-button" href={`#${action.href}`}>{action.label}</a>
          : <button type="button" class="text-button" onClick={action.onClick}>{action.label}</button>)}
      </div>
      {children}
    </section>
  );
}

export const Card = ({ children, padded }: Children & { padded?: boolean }) => (
  <div class={padded ? "card padded" : "card"}>{children}</div>
);

// Rows

export function Row({ title, subtitle, leading, trailing, href, onClick, struck, danger }: {
  title: ComponentChildren;
  subtitle?: ComponentChildren;
  leading?: ComponentChildren;
  trailing?: ComponentChildren;
  href?: string;
  onClick?: () => void;
  struck?: boolean;
  danger?: boolean;
}) {
  const inside = (
    <>
      {leading}
      <span class="row-text">
        <span class={struck ? "row-title struck" : danger ? "row-title danger" : "row-title"}>{title}</span>
        {subtitle && <span class="row-subtitle">{subtitle}</span>}
      </span>
      {trailing}
    </>
  );
  if (href) return <a class="row" href={`#${href}`}>{inside}</a>;
  if (onClick) return <button type="button" class="row" onClick={onClick}>{inside}</button>;
  return <div class="row">{inside}</div>;
}

export const Chevron = () => <span class="faint"><Icon name="keyboard_arrow_right" /></span>;

/** With a colour it is lightly tinted, or `solid` for something that should stand out. */
export const Tile = ({ icon, size = 40, danger, color, solid }: {
  icon: IconName;
  size?: number;
  danger?: boolean;
  color?: string;
  solid?: boolean;
}) => (
  <span
    class={`tile${danger ? " danger" : ""}${color ? (solid ? " solid" : " tinted") : ""}`}
    style={{ width: `${size}px`, height: `${size}px`, borderRadius: `${size * 0.3}px`, "--tile": color }}
  >
    <Icon name={icon} size={size / 2} />
  </span>
);

export function SwitchRow({ title, subtitle, checked, onChange }: {
  title: string;
  subtitle?: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <label class="row">
      <span class="row-text">
        <span class="row-title">{title}</span>
        {subtitle && <span class="row-subtitle wrap">{subtitle}</span>}
      </span>
      <input
        type="checkbox" role="switch" class="switch" checked={checked}
        onChange={(event) => onChange(event.currentTarget.checked)}
      />
    </label>
  );
}

// People and money

export const PALETTE = ["#1CC29F", "#0F766E", "#FF652F", "#2563EB", "#7C3AED", "#DB2777", "#D97706", "#475569"];

export const personColor = (hex: string | null | undefined) => (/^#[0-9a-f]{6}$/i.test(hex ?? "") ? hex! : "#6B7774");

function luminance(hex: string): number {
  const [red = 0, green = 0, blue = 0] = [1, 3, 5].map((at) => {
    const part = parseInt(hex.slice(at, at + 2), 16) / 255;
    return part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

/** Silent to screen readers: the name is always written next to it. */
export function Avatar({ name, color, size = 40 }: { name: string; color?: string | null; size?: number }) {
  const background = personColor(color);
  return (
    <span
      class="avatar" aria-hidden="true"
      style={{
        width: `${size}px`, height: `${size}px`, fontSize: `${size * 0.36}px`, background,
        color: luminance(background) > 0.24 ? "#10201C" : "#FFFFFF",
      }}
    >
      {initials(name)}
    </span>
  );
}

export function Balance({ minor, currency, positive = "owes you", negative = "you owe", zero = "settled up", approximate, large }: {
  minor: number;
  currency: string;
  positive?: string;
  negative?: string;
  zero?: string;
  approximate?: boolean;
  large?: boolean;
}) {
  const tone = minor > 0 ? "owed" : "owe";
  return (
    <span class={large ? "balance large" : "balance"}>
      {minor !== 0 && (
        <span class={`amount ${tone}`}>{shown({ currency, amount_minor: minor, approximate })}</span>
      )}
      <span class={minor === 0 && large ? "balance-headline" : "balance-label"}>
        {minor > 0 ? positive : minor < 0 ? negative : zero}
      </span>
    </span>
  );
}

/** One line per amount; "settled up" when nothing is open. */
export function Balances({ balances, fallback, ...labels }: {
  balances: CurrencyAmount[];
  fallback: string;
  positive?: string;
  negative?: string;
  zero?: string;
  large?: boolean;
}) {
  const open = balances.filter((balance) => balance.amount_minor !== 0);
  if (balances.some((balance) => balance.approximate)) labels.zero = "about even";
  return (
    <span class="balances">
      {(open.length ? open : [{ currency: fallback, amount_minor: 0, approximate: false }]).map((balance) => (
        <Balance
          key={balance.currency} minor={balance.amount_minor} currency={balance.currency} approximate={balance.approximate}
          {...labels}
        />
      ))}
    </span>
  );
}

/** A balance for a list row. Several currencies are added up at the saved exchange rates. */
export function RowBalance({ balances, converted, display, positive }: {
  balances: CurrencyAmount[];
  converted: number;
  display: string;
  positive?: string;
}) {
  const open = balances.filter((balance) => balance.amount_minor !== 0);
  if (open.length > 1) {
    return <Balance minor={converted} currency={display} positive={positive} zero="about even" approximate />;
  }
  return <Balances balances={balances} fallback={display} positive={positive} />;
}

/** Explains the ≈ of a {@link RowBalance}. */
export function currencyNote(balances: CurrencyAmount[]): string | null {
  const open = balances.filter((balance) => balance.amount_minor !== 0).length;
  return open > 1 ? `${open} currencies` : null;
}

/** An amount divided into its parts. The same people are always listed beside it, so it never relies on colour. */
export function SplitBar({ parts, label }: { parts: { id: string; amount: number; color: string }[]; label: string }) {
  return (
    <div class="split-bar" role="img" aria-label={label}>
      {parts.filter((part) => part.amount > 0).map((part) => (
        <span key={part.id} style={{ flexGrow: part.amount, background: part.color }} />
      ))}
    </div>
  );
}

export const Meter = ({ fraction, tone }: { fraction: number; tone: "ink" | "warning" | "owe" }) => (
  <div class="meter" aria-hidden="true"><span class={tone} style={{ width: `${Math.min(1, Math.max(0, fraction)) * 100}%` }} /></div>
);

// Controls

export function Button({ children, icon, secondary, settle, danger, ...rest }: Children & {
  icon?: IconName;
  secondary?: boolean;
  /** Orange: for paying what is owed. */
  settle?: boolean;
  danger?: boolean;
} & ButtonHTMLAttributes) {
  return (
    <button type="button" {...rest} class={`button${secondary ? " secondary" : ""}${settle ? " settle" : ""}${danger ? " danger" : ""}`}>
      {icon && <Icon name={icon} size={18} />}
      <span>{children}</span>
    </button>
  );
}

export function IconButton({ icon, label, href, onClick, disabled, type = "button" }: {
  icon: IconName;
  label: string;
  href?: string;
  onClick?: () => void;
  disabled?: boolean;
  type?: "button" | "submit";
}) {
  if (href) return <a class="icon-button" href={`#${href}`} aria-label={label} title={label}><Icon name={icon} /></a>;
  return (
    <button type={type} class="icon-button" aria-label={label} title={label} onClick={onClick} disabled={disabled}>
      <Icon name={icon} />
    </button>
  );
}

export function Chip({ children, selected = false, onClick, icon, leading, trailing }: Children & {
  selected?: boolean;
  onClick: () => void;
  icon?: IconName;
  leading?: ComponentChildren;
  trailing?: IconName;
}) {
  return (
    <button type="button" class="chip" aria-pressed={selected} onClick={onClick}>
      {leading ?? (icon && <Icon name={icon} size={17} />)}
      {children}
      {trailing && <Icon name={trailing} size={18} />}
    </button>
  );
}

export const Chips = ({ children, scroll }: Children & { scroll?: boolean }) => (
  <div class={scroll ? "chips scroll" : "chips"}>{children}</div>
);

/** One chip per choice, exactly one of them chosen. */
export function Choices<T extends string>({ options, selected, onSelect, scroll }: {
  options: { value: T; label: string; icon?: IconName }[];
  selected: T;
  onSelect: (value: T) => void;
  scroll?: boolean;
}) {
  return (
    <Chips scroll={scroll}>
      {options.map(({ value, label, icon }) => (
        <Chip key={value} selected={value === selected} icon={icon} onClick={() => onSelect(value)}>{label}</Chip>
      ))}
    </Chips>
  );
}

export function CurrencyChips({ currencies, selected, onSelect }: {
  currencies: CurrencyInfo[];
  selected: string;
  onSelect: (code: string) => void;
}) {
  // The order stays put while the row is on screen, or the chips would jump under the finger.
  const [first] = useState(selected);
  const options = currencyCodes(currencies, first).map((code) => ({ value: code, label: currencyLabel(code) }));
  return <Choices options={options} selected={selected} onSelect={onSelect} scroll />;
}

type FieldProps = {
  label: string;
  value: string;
  onInput: (value: string) => void;
  /** Sits directly on the page instead of inside a card. */
  onPage?: boolean;
  /** Shows the label only until something is typed, like a search box. */
  quiet?: boolean;
  prefix?: string;
  suffix?: string;
  leading?: IconName;
  trailing?: ComponentChildren;
  type?: "text" | "email" | "tel" | "search";
} & Pick<InputHTMLAttributes, "inputMode" | "autocapitalize" | "enterkeyhint" | "autofocus">;

export function Field({ label, value, onInput, onPage, quiet, prefix, suffix, leading, trailing, type = "text", ...rest }: FieldProps) {
  const id = useId();
  return (
    <div class={`field${onPage ? " on-page" : ""}${quiet ? " quiet" : ""}${prefix ? " has-prefix" : ""}`}>
      {leading && <span class="field-leading"><Icon name={leading} /></span>}
      {prefix && <span class="field-affix">{prefix}</span>}
      <div class="field-main">
        <input
          autocomplete="off" {...({ type, ...rest } as InputHTMLAttributes)} id={id} value={value} placeholder=" "
          onInput={(event) => onInput(event.currentTarget.value)}
        />
        <label for={id}>{label}</label>
      </div>
      {suffix && <span class="field-affix">{suffix}</span>}
      {trailing}
    </div>
  );
}

export function TextArea({ label, value, onInput, onPage, autofocus }: Pick<FieldProps, "label" | "value" | "onInput" | "onPage" | "autofocus">) {
  const id = useId();
  return (
    <div class={onPage ? "field area on-page" : "field area"}>
      <div class="field-main">
        <textarea id={id} rows={3} autofocus={autofocus} value={value} placeholder=" " onInput={(event) => onInput(event.currentTarget.value)} />
        <label for={id}>{label}</label>
      </div>
    </div>
  );
}

/** Shows the date in words and opens the browser's own calendar. */
export function DateField({ label, value, onChange }: { label: string; value: string; onChange: (day: string) => void }) {
  const input = useRef<HTMLInputElement>(null);
  return (
    <label class="field date" onClick={() => input.current?.showPicker?.()}>
      <span class="field-main">
        <span class="date-value">{value ? friendlyDate(value) : "Any"}</span>
        <span class="date-label">{label}</span>
      </span>
      <Icon name="calendar_today" size={20} />
      <input ref={input} type="date" value={value} onChange={(event) => onChange(event.currentTarget.value)} />
    </label>
  );
}

/** Type a name and add it. The field clears and keeps the focus, so several people can follow quickly. */
export function AddPerson({ onAdd, disabled }: { onAdd: (name: string) => void; disabled?: boolean }) {
  const [name, setName] = useState("");
  const submit = (event: Event) => {
    event.preventDefault();
    if (disabled || !name.trim()) return;
    onAdd(name.trim());
    setName("");
  };
  return (
    <form onSubmit={submit}>
      <Field
        label="Add someone by name" value={name} onInput={setName} autocapitalize="words" enterkeyhint="done"
        trailing={<IconButton icon="person_add" label="Add this person" type="submit" disabled={disabled || !name.trim()} />}
      />
    </form>
  );
}

// Messages

const toast = signal<{ text: string; action?: { label: string; run: () => void } } | null>(null);
let toastTimer: ReturnType<typeof setTimeout> | undefined;

export function say(text: string, action?: { label: string; run: () => void }) {
  clearTimeout(toastTimer);
  toast.value = { text, action };
  toastTimer = setTimeout(() => (toast.value = null), action ? 8000 : 4000);
}

export function Toast() {
  const current = toast.value;
  return (
    <div class="toast-area" role="status">
      {current && (
        <div class="toast">
          <span>{current.text}</span>
          {current.action && (
            <button type="button" onClick={() => { toast.value = null; current.action!.run(); }}>{current.action.label}</button>
          )}
        </div>
      )}
    </div>
  );
}

export const messageOf = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** Runs something the user asked for and keeps what went wrong for an {@link ErrorBanner}. */
export function useAttempt() {
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const attempt = async (action: () => unknown) => {
    setError(null);
    setBusy(true);
    try {
      await action();
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
    }
  };
  return { error, busy, attempt, dismiss: () => setError(null), fail: setError };
}

export function ErrorBanner({ message, onDismiss }: { message: string | null; onDismiss?: () => void }) {
  if (!message) return null;
  return (
    <div class="error" role="alert">
      <Icon name="error_outline" size={20} />
      <span>{message}</span>
      {onDismiss && <IconButton icon="close" label="Dismiss error" onClick={onDismiss} />}
    </div>
  );
}

export function Notice({ children, onDismiss }: Children & { onDismiss?: () => void }) {
  return (
    <div class="notice" role="status">
      <span>{children}</span>
      {onDismiss && <IconButton icon="close" label="Dismiss" onClick={onDismiss} />}
    </div>
  );
}

export function Empty({ icon, title, subtitle, action }: {
  icon: IconName;
  title: string;
  subtitle: string;
  action?: { label: string; onClick: () => void };
}) {
  return (
    <div class="empty">
      <Tile icon={icon} size={60} />
      <h2>{title}</h2>
      <p>{subtitle}</p>
      {action && <Button onClick={action.onClick}>{action.label}</Button>}
    </div>
  );
}

// Dialogs and menus

export function Dialog({ title, onClose, buttons, children }: Children & {
  title: string;
  onClose: () => void;
  buttons?: ComponentChildren;
}) {
  const element = useRef<HTMLDialogElement>(null);
  useEffect(() => element.current?.showModal(), []);
  return (
    <dialog
      ref={element} aria-label={title}
      onCancel={(event) => { event.preventDefault(); onClose(); }}
      onMouseDown={(event) => { if (event.target === element.current) onClose(); }}
    >
      <div class="dialog">
        <h2>{title}</h2>
        <div class="dialog-body">{children}</div>
        <div class="dialog-buttons">{buttons}</div>
      </div>
    </dialog>
  );
}

export function Confirm({ title, message, confirm = "Delete", onConfirm, onClose }: {
  title: string;
  message: string;
  confirm?: string;
  onConfirm: () => void;
  onClose: () => void;
}) {
  return (
    <Dialog title={title} onClose={onClose} buttons={
      <>
        <button type="button" class="text-button" onClick={onClose}>Cancel</button>
        <Button danger onClick={onConfirm}>{confirm}</Button>
      </>
    }>
      <p>{message}</p>
    </Dialog>
  );
}

export function Menu({ label = "More options", items }: { label?: string; items: { label: string; onClick: () => void; danger?: boolean }[] }) {
  const [open, setOpen] = useState(false);
  return (
    <div class="menu" onKeyDown={(event) => { if (event.key === "Escape") setOpen(false); }}>
      <button
        type="button" class="icon-button" aria-label={label} title={label} aria-haspopup="menu" aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <Icon name="more_vert" />
      </button>
      {open && (
        <>
          <div class="menu-away" onClick={() => setOpen(false)} />
          <div class="menu-items" role="menu">
            {items.map((item) => (
              <button
                key={item.label} type="button" role="menuitem" class={item.danger ? "danger" : ""}
                onClick={() => { setOpen(false); item.onClick(); }}
              >
                {item.label}
              </button>
            ))}
          </div>
        </>
      )}
    </div>
  );
}

// Editing a person

export interface PersonForm { name: string; email: string; phone: string; upi_id: string; avatar_color: string }

export const personForm = (user?: User, color = PALETTE[0]!): PersonForm => ({
  name: user?.name ?? "",
  email: user?.email ?? "",
  phone: user?.phone ?? "",
  upi_id: user?.upi_id ?? "",
  avatar_color: user?.avatar_color || color,
});

export function PersonFields({ form, onChange }: { form: PersonForm; onChange: (form: PersonForm) => void }) {
  const set = (key: keyof PersonForm) => (value: string) => onChange({ ...form, [key]: value });
  // Keep a colour picked elsewhere available instead of silently replacing it.
  const colors = [...new Set([form.avatar_color, ...PALETTE].map((color) => color.toUpperCase()))].sort();
  return (
    <>
      <Field label="Name" value={form.name} onInput={set("name")} autocapitalize="words" />
      <Field label="Email (optional)" value={form.email} onInput={set("email")} type="email" />
      <Field label="Phone (optional)" value={form.phone} onInput={set("phone")} type="tel" />
      <Field label="UPI ID (optional)" value={form.upi_id} onInput={set("upi_id")} inputMode="email" autocapitalize="none" />
      <div class="swatches" role="radiogroup" aria-label="Colour">
        {colors.map((color) => (
          <button
            key={color} type="button" role="radio" aria-checked={color === form.avatar_color.toUpperCase()}
            aria-label={`Colour ${color}`} onClick={() => set("avatar_color")(color)}
          >
            <span style={{ background: personColor(color) }} />
          </button>
        ))}
      </div>
    </>
  );
}
