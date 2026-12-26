/** Builds the site and puts it online. Needs `bunx firebase-tools login` once. */
import { $ } from "bun";
import { resolve } from "node:path";

const root = resolve(import.meta.dir, "../..");
const { project_info } = await Bun.file(`${root}/app/google-services.json`).json();

await $`bun run build`.cwd(`${root}/web`);
await $`bunx firebase-tools deploy --only hosting --project ${project_info.project_id}`.cwd(root);
