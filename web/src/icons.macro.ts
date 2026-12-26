import { readFileSync } from "node:fs";

/** Runs while building: copies just the icons that are used into the page. */
export function icons(...names: string[]): Record<string, string> {
  return Object.fromEntries(names.map((name) => {
    const file = new URL(`../node_modules/@material-design-icons/svg/filled/${name}.svg`, import.meta.url);
    return [name, readFileSync(file, "utf8").replace(/^<svg[^>]*>|<\/svg>\s*$/g, "")];
  }));
}
