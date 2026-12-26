import { useRef, useState } from "preact/hooks";
import { symbolOf } from "../format.ts";
import type { CurrencyInfo } from "../types.ts";
import { Chip, CurrencyChips } from "../ui.tsx";

/** Large amount with its currency beside it; tapping the currency opens the list underneath. */
export function AmountField({ amount, onAmount, currency, onCurrency, currencies, readOnly, caption, autofocus }: {
  amount: string;
  onAmount: (amount: string) => void;
  currency: string;
  onCurrency: (currency: string) => void;
  currencies: CurrencyInfo[];
  readOnly?: boolean;
  caption?: string;
  autofocus?: boolean;
}) {
  const [choosing, setChoosing] = useState(false);
  const focused = useRef(false);
  return (
    <div class="amount-field">
      {/* Long amounts step down a size instead of running off the screen. */}
      <div class={amount.length <= 8 ? "amount-line" : "amount-line long"}>
        <Chip onClick={() => setChoosing(!choosing)} trailing="expand_more">{currency}</Chip>
        <label class="amount-input">
          {symbolOf(currency).trim()}
          <input
            inputMode="decimal" aria-label="Amount" placeholder="0" autocomplete="off" value={amount} readOnly={readOnly}
            ref={(input) => { if (input && autofocus && !focused.current) { focused.current = true; input.focus(); } }}
            style={{ "--chars": `${Math.max(1, amount.length) + 0.3}ch` }}
            onInput={(event) => onAmount(event.currentTarget.value)}
          />
        </label>
      </div>
      {caption && <div class="muted small">{caption}</div>}
      {choosing && (
        <CurrencyChips
          currencies={currencies} selected={currency}
          onSelect={(code) => {
            onCurrency(code);
            setChoosing(false);
          }}
        />
      )}
    </div>
  );
}
