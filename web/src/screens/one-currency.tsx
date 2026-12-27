import { run, useQuery } from "../engine.ts";
import { currencyLabel } from "../format.ts";
import type { CurrencyAmount, Settings } from "../types.ts";
import { say } from "../ui.tsx";

/** Switches between one amount in the main currency and one for each. Only there when that makes a difference. */
export function OneCurrencyButton({ balances }: { balances: CurrencyAmount[] }) {
  const { default_currency: main, single_currency: on } = useQuery<Settings>("get_settings");
  const mixed = balances.some((balance) => balance.approximate || (balance.currency !== main && balance.amount_minor !== 0));
  if (!mixed) return null;
  const change = () => {
    run("update_settings", { single_currency: !on });
    if (!on) say("Uses the exchange rates in Account");
  };
  return (
    <button type="button" class="text-button inline" onClick={change}>
      {on ? "Show each currency" : `Show all in ${currencyLabel(main)}`}
    </button>
  );
}
