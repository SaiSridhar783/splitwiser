/** Where today's exchange rates come from: free, updated once a day, and in return for a link. */
export const RATES_BY = { name: "Exchange Rate API", url: "https://www.exchangerate-api.com" };

/** Units of each currency for one US dollar. */
export async function todaysRates(): Promise<Record<string, number>> {
  try {
    const reply = await (await fetch("https://open.er-api.com/v6/latest/USD")).json();
    if (reply.result === "success") return reply.rates;
  } catch {
    // Said below, whatever it was.
  }
  throw new Error("Could not get today's rates. Check your internet and try again.");
}
