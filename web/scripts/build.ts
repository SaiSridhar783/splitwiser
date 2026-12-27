/** Puts the finished site in web/dist. With --serve it also shows it on http://localhost:4173 and rebuilds on changes. */
import { watch } from "node:fs";
import { cp, mkdir, readdir, rm } from "node:fs/promises";
import { join, resolve } from "node:path";

const web = resolve(import.meta.dir, "..");
const dist = join(web, "dist");

/** The same project as the Android app. Without the file the site works, but does not offer sharing. */
async function firebase() {
  const file = Bun.file(join(web, "../app/google-services.json"));
  if (!(await file.exists())) return null;
  const { project_info, client } = await file.json();
  return { projectId: project_info.project_id, apiKey: client[0].api_key[0].current_key };
}

async function build() {
  const result = await Bun.build({
    entrypoints: [join(web, "src/main.tsx")],
    target: "browser",
    minify: true,
    splitting: true,
    publicPath: "/",
    naming: { entry: "[name]-[hash].[ext]", chunk: "[name]-[hash].[ext]", asset: "[name]-[hash].[ext]" },
    define: { __FIREBASE__: JSON.stringify(await firebase()), "process.env.NODE_ENV": '"production"' },
  });
  await rm(dist, { recursive: true, force: true });
  await mkdir(dist, { recursive: true });
  const names = result.outputs.map((output) => output.path.replace(/^\.?[\\/]/, ""));
  await Promise.all(result.outputs.map((output, index) => Bun.write(join(dist, names[index]!), output)));
  await cp(join(web, "public"), dist, { recursive: true });

  const script = result.outputs.findIndex((output) => output.kind === "entry-point" && output.path.endsWith(".js"));
  const style = names.find((name) => name.endsWith(".css"));
  const html = (await Bun.file(join(web, "src/index.html")).text()).replace(
    "<!-- built files -->",
    `<link rel="stylesheet" href="/${style}">\n<script type="module" src="/${names[script]}"></script>`,
  );
  await Bun.write(join(dist, "index.html"), html);

  const files = ["/", ...(await readdir(dist)).filter((name) => name !== "index.html" && !name.startsWith(".")).map((name) => `/${name}`)].sort();
  // Pages such as privacy.html keep their name when they change, so what is in the files counts as well.
  const contents = await Promise.all(files.slice(1).map((name) => Bun.file(join(dist, name)).text()));
  const version = Bun.hash(html + files.join() + contents.join()).toString(36);
  const worker = (await Bun.file(join(web, "src/sw.js")).text())
    .replace("const FILES = [];", `const FILES = ${JSON.stringify(files)};`)
    .replace("splitwiser-BUILD", `splitwiser-${version}`);
  await Bun.write(join(dist, "sw.js"), worker);
  const size = result.outputs.reduce((sum, output) => sum + output.size, 0);
  console.log(`Built ${files.length} files, ${Math.round(size / 1024)} KB`);
}

await build();

if (process.argv.includes("--serve")) {
  Bun.serve({
    port: 4173,
    async fetch(request) {
      const { pathname } = new URL(request.url);
      const file = Bun.file(join(dist, ["/", "/join"].includes(pathname) ? "index.html" : pathname));
      return (await file.exists()) ? new Response(file, { headers: { "Cache-Control": "no-store" } }) : new Response("Not found", { status: 404 });
    },
  });
  let waiting: ReturnType<typeof setTimeout> | undefined;
  watch(join(web, "src"), { recursive: true }, () => {
    clearTimeout(waiting);
    waiting = setTimeout(() => build().catch(console.error), 100);
  });
  console.log("http://localhost:4173");
}
