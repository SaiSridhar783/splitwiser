<img src="docs/splitwiser-logo.svg" alt="" width="72">

# Splitwiser

Split shared costs with friends, flatmates and travel groups. Splitwiser keeps track of who paid, who owes whom, and the
fewest payments that settle it. It works offline and has no ads.

- **Android:** [download the app](https://github.com/SaiSridhar783/splitwiser/releases/latest/download/Splitwiser.apk) and open the
  file. Your phone asks you to allow installing apps from your browser first.
- **iPhone and computers:** [open Splitwiser](https://splitwiser-382a0.firebaseapp.com) in the browser. On an iPhone, add it
  to the Home Screen.

![Groups, a group's expenses, its totals, and the dark theme](docs/screenshots.png)

## What it does

- **Splits any way you like:** equally, equally with adjustments, by exact amounts, percentages or shares, or item
  by item with tax and tip.
- **Quick add:** type "Dinner 40 with Alex yesterday" and the form is filled in.
- **Groups for everyone:** invite people with a link. Edits made offline are sent once you are back online.
- **Fewer payments:** debts in a group can be combined, then settled in cash, by UPI or another way.
- **20 currencies:** see every balance on its own, or all of them in one currency at today's rates.
- **Planning:** recurring bills, budgets, charts, search and totals for each month.
- **Your data stays yours:** use it without an account, save a backup, or delete your account in the app.

## How it is made

One engine written in Rust does all the money maths, always in whole paise or cents. The Android app (Kotlin and Jetpack
Compose) and the website (TypeScript and Preact) are thin layers on top of it, so both always agree. Accounts and shared
groups use Google sign-in and Cloud Firestore.

| Folder | What is in it |
| --- | --- |
| `rust-core/` | The engine, described in [CONTRACT.md](rust-core/CONTRACT.md) |
| `rust-ffi/`, `rust-wasm/` | The engine for Android and for the browser |
| `app/` | The Android app |
| `web/` | The website |
| `firestore.rules` | Who may read and write online |

## Run it yourself

The website needs [Bun](https://bun.sh), [Rust](https://rustup.rs) and `wasm-bindgen-cli`, in the version that `Cargo.lock` has for
`wasm-bindgen`:

```sh
cd web
bun install
bun run engine
bun run dev        # http://localhost:4173
```

The Android app needs JDK 17, the Android SDK and NDK, and `cargo-ndk`:

```powershell
.\rust-ffi\build-android.ps1
.\gradlew.bat :app:assembleDebug
```

Without your own Firebase project everything works except signing in and sharing. [AGENTS.md](AGENTS.md) has the setup, all
the commands, the tests and the rules the code follows.

## Tests

The engine is tested with thousands of made-up expenses, whose balances are worked out a second time without its code.
Other tests run several devices offline and online, try to break the access rules, and go through the screens of the app.

```sh
cargo test --workspace
cd web && bun test
```

## Privacy, terms and security

Read the [privacy policy](https://splitwiser-382a0.firebaseapp.com/privacy.html) and the
[terms](https://splitwiser-382a0.firebaseapp.com/terms.html). If you find a security problem, please report it
[privately](https://saisridhar.is-a.dev/contact) and not in a public issue.

## Copyright

© 2026 [Sai Sridhar Akula](https://github.com/SaiSridhar783). All rights reserved. You may read the code; using it needs
permission, see [LICENSE](LICENSE). Exchange rates by [Exchange Rate API](https://www.exchangerate-api.com), icons by
Google's Material Design.

Splitwiser is an independent project. It is not connected to or endorsed by Splitwise.
