/** Compiles the Rust engine for the browser into web/engine. Run it again whenever the engine changes. */
import { $ } from "bun";
import { resolve } from "node:path";

const root = resolve(import.meta.dir, "../..");
const target = resolve(root, Bun.env.CARGO_TARGET_DIR ?? "target");

await $`cargo build -p splitwise-wasm --release --target wasm32-unknown-unknown`.cwd(root);
await $`wasm-bindgen --target web --out-dir web/engine ${target}/wasm32-unknown-unknown/release/splitwise_wasm.wasm`.cwd(root);
