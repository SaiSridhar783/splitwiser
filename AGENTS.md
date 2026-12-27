# Splitwiser

Android app and website for splitting shared costs. Both are a thin UI over one pure-Rust engine that
owns all data and all money maths. Everything lives in one JSON document on the device and works offline.
Once somebody signs in with Google, all of it is also kept in Cloud Firestore under their account: it shows up on
every device they sign in on, and leaves a device when they sign out. Groups can be shared with others through a
link. iPhones use the website, added to the Home Screen.

## Layout

| Path | What it is |
| --- | --- |
| `rust-core/` | Domain engine: splits, debts, recurrence, budgets, quick add, storage. One JSON command in, one JSON response out. |
| `rust-core/CONTRACT.md` | The command and DTO contract. Update it with every engine API change. |
| `rust-ffi/` | JNI and C wrapper around the core. |
| `rust-wasm/` | The core for the browser. It keeps the state in memory; the page saves it. |
| `web/` | The website: Preact and TypeScript, built with Bun. `src/engine.ts` runs commands and saves to localStorage, `src/sync.ts`, `src/store.ts` and `src/cloud.ts` mirror the Android `cloud/` package, `src/draft.ts` is the expense form's logic, `src/screens/` has one file per page, `src/ui.tsx` the shared pieces. |
| `web/public/privacy.html`, `terms.html` | The privacy policy and terms, plain pages that work without the app. Both apps link to them from Account. |
| `firebase.json` | How the website is hosted. |
| `README.md`, `LICENSE` | For visitors of the GitHub page. All rights are reserved: do not add an open-source licence, or GPL code, which would force one. |
| `app/src/main/kotlin/com/splitwiseclone/bridge/` | Kotlin side of the contract: DTOs, `SplitwiseEngine`, `RustJniEngine`. |
| `app/.../cloud/` | `GroupSync` carries records between the engine and the account's `AccountStore` (`FirestoreStore`); `GroupCloud` is Google sign-in. |
| `firestore.rules` | Who may read and write online. Test with `bun run test:rules`, publish as described under Setup. |
| `app/.../ui/<area>/` | One package per area: `share`, `groups` (the first screen), `friends`, `expenses`, `settle`, `plan` (budgets, recurring), `insights`, `activity`, `settings`. Screen and view model side by side. |
| `app/.../ui/components/` | Shared building blocks. Look here before writing a new one. |
| `app/.../ui/theme/` | Colours, type, shapes. |
| `app/.../platform/` | Android services: app lock, sharing, payments, receipts, reminders. |

## Rules that keep it correct

- Money is `Long`/`i64` minor units everywhere. Never use floats for amounts; only FX rates are floats.
- The engine is the only place that computes balances, splits or debts. The UI formats and displays.
- Balances can be shown in one currency (`one_currency.rs`). That is for looking at only: an amount marked `approximate`
  is never paid, recorded or sent to anyone. Settle with `active_debts` and `balances_by_currency`.
- To clear a balance with a friend use `settleFriend`, not one ungrouped `recordSettlement`: the
  latter zeroes the friend's total while their groups still show the debt.
- All merging happens in `rust-core/src/share.rs`. The apps only move records; they never decide which version
  wins, and look inside `body` only to see that a member was removed.
- What is in no group (friends, single costs, recurring bills, budgets, the profile) is one more set of records,
  called `personal`, which only the account itself can read. Anything new that people would want on their other
  devices goes into `personal_records` in `share.rs`; anything private must stay out of `current_records`, which
  everyone in a group sees. `private_details_stay_on_the_phone` tests this.
- Every detail has one owner. Someone who has joined a group decides on their own name and colour there, and the
  account's own record of them does not count as an edit (`owned_elsewhere`). Without that, two devices overwrite
  each other for ever.
- Access goes by account. `groups/{code}/people/{uid}` is what lets someone in; a link holds a separate invite code
  that can be cancelled. Removing a member deletes their entry before the removal is sent. The last person to leave
  a group deletes it from the server.
- Opening a link lets someone look; changing anything takes having joined, which is a `member` in that entry.
- Whoever has joined decides on their own name, UPI ID and colour, and `firestore.rules` holds everyone to it: others can
  only change `removed` in that record, so a removal must carry the rest exactly as it was. The rules compare the JSON
  text, so a new field in `MemberBody` needs everyone on the new version first. `groups/{code}/members/{member}` says
  which account a member is (`claim`), so that nobody can become somebody who is there.
- What a device cannot read in a group is kept in `SharedGroup.unread` and tried again whenever the engine starts. The
  group page says so, because the balances are off until then.
- Deleting an account needs a fresh Google sign-in, sends the last changes, stops syncing, and only then deletes. What
  the account shares with others stays with them, without the UPI ID. On the website only Google's answer to that very
  question (`REAUTHENTICATE`) deletes anything.
- A device new to an account fetches first and sends afterwards, or it would overwrite the account with nothing.
- Work done for an account must not land after signing out: in Kotlin, change the engine through `change(session)`;
  in TypeScript, check `server === cloud` after every wait.
- The privacy policy says exactly what is stored, where, who sees it and which services are contacted. A change to any
  of that, such as a new service, permission or field shared with a group, needs the policy and its date changed too.
- After any edit, screens call `onDataChanged`; that is also what sends changes.
- The engine runs one command at a time (`COMMANDS` in `lib.rs`). Without that, a sync during a save
  loses data.
- State changes go through `persist_or_rollback` or `change`, so a failed write never leaves memory and disk apart.
- New fields on persisted structs need `#[serde(default)]`, or older files and backups stop opening.
- App lock closes whenever the app leaves the screen (`MainActivity.onStop`). Whether it is open is kept only in memory, in
  `AppLockManager.isUnlocked`; anything saved with the screen would let people in after Android closed the app.
- Adding an engine command touches: `models.rs` (enum + DTOs), `service.rs`, `CONTRACT.md`,
  `EngineModels.kt`, `SplitwiseEngine.kt`, `RustJniEngine.kt`, `FakeSplitwiseEngine.kt`.

- Engine errors are shown to people as they are, so they are written for them: "₹50.00 left to split",
  never field names or minor units.
- Firestore turns requests down at once until it has reconnected, for example when a link brings the app back
  from the background. Read through `reconnecting` (both apps), which keeps asking, and never show Firestore's
  own messages.
- The website and the Android app show the same things in the same words. Change both, or say why not.
- `web/src/sw.js` answers every address with the app, except files in `dist` that have an address of their own. A device keeps
  all of them until the version that `build.ts` works out from their contents changes.
- In the browser another tab can change the data. `run()` in `web/src/engine.ts` checks for that before
  every command; never keep engine results around outside `useQuery`.

## UI conventions

- The things people do every time are open on the page and take one tap. No accordions. Only what most
  expenses do without (repeats, a note, a receipt) waits behind a chip.
- After saving, people return to where they were, with a short message that can take them to the result.
- The app opens on Groups: the overall balance, quick add, then every group in a large row with who owes
  whom. There is no separate Home.
- Amounts are green when the money comes to you and orange when you owe it. Buttons and selected choices use
  the brand green; only settling up is orange. Groups and categories have colours of their own: a group's
  comes from its id (`groupColor`, `GroupBadge`), so it is the same for everyone. Keep the lists in
  `web/src/icons.tsx` and the Android `CategoryBadge.kt` and `GroupsListScreen.kt` the same.
- Direction is always written in words as well ("owes you", "you owe"), never colour alone.
- `SplitBar` shows one amount divided between people in their own avatar colours, always next to a
  list of the same people.
- Lists are `ListCard` + `ListRow`, or `cardItems` inside a `LazyColumn`. Fields are `AppTextField`,
  titles are `AppTopBar`. Chips are `ChoiceChip`: in `ChipFlow` (wraps) for a short fixed set, in
  `ChipRow` (scrolls) only for filters and long lists, where the start of the row is enough.
- Dates go through `friendlyDate`; raw ISO dates are not shown.
- The logo is a coin cut in two with the halves slid along the cut (also an S). `docs/splitwiser-logo.svg`
  is the source; keep the launcher, themed and notification drawables in step with it.
- From 600dp wide, tabs move to a side rail and content is capped at 720dp.
- Copy is plain and says what happens. Buttons name the action ("Remove payment", not "OK").

## Commands

Website, from `web/`:

```powershell
bun install
bun run engine      # compile the engine for the browser; needs `cargo install wasm-bindgen-cli`, same version as in Cargo.lock
bun run dev         # http://localhost:4173, rebuilds on changes
bun test            # money, expense form, and sync against a pretend server, all with the real engine
bun run check       # types
bun run test:rules  # firestore.rules and store.ts in Google's emulator; needs Java
bun run deploy      # build and put online; needs `bunx firebase-tools login` once
```

Engine and Android:

```powershell
cargo test --workspace                     # engine tests
cargo build -p splitwise-ffi               # engine for this computer, needed by ScreenRenderTest
.\gradlew.bat :app:testDebugUnitTest       # view models, DTOs, and the whole app on the JVM
.\rust-ffi\build-android.ps1               # engine for Android, into app/src/main/jniLibs
.\gradlew.bat :app:assembleDebug           # APK (run the line above first)
```

Accounts and sharing need `app/google-services.json` from the Firebase console (gitignored). It must have been
downloaded after Google sign-in was turned on and the signing key's SHA-1 was added, or it has no web
client ID. Without the file the app builds and simply does not offer signing in.

New versions of the app go on GitHub as a release, tagged `v<version>` on the commit the APK was built from. The file has to
be called `Splitwiser.apk`: the README links to that name in the latest release.

`assembleBeta` makes the APK to hand to friends: minified, same application ID as debug. All APKs people
install must be signed with the same key, or Android refuses the update and Google sign-in fails.

Invitations are links: `https://<project>.firebaseapp.com/join#<code>`. Android opens them in the app
because `web/public/.well-known/assetlinks.json` names its signing certificate; a different key needs its
SHA-256 there. The site has to stay on `firebaseapp.com`: Google sign-in is set up for that address only.

`rust-core/tests/money_adds_up.rs` makes up thousands of expenses and works every balance out again without
the engine's code, for one device and for three that edit offline. It must never import engine maths, and a new
way to split or pay has to be added there too.

`rust-core/tests/accounts.rs` has several devices of one account, and several accounts on one device, working
offline and syncing now and then; whatever they do, they have to end up the same.

`GroupSyncTest` runs several real engines against `PretendServer`, which follows the same rules as
`firestore.rules`. Keep the two in step, along with `web/test/pretend-cloud.ts`. The real rules are tested in
`web/test/rules.live.ts`. `ScreenRenderTest` drives the real screens against the real engine and saves a picture of each to
`app/build/screens`. Look at those after any UI change. It is skipped if the host engine is not built.
A dialog containing a text field never goes idle under Robolectric; capture it with `shootFormDialog`.
Text inside `BalanceText` and the floating buttons is exposed as a content description, not as text.

On Windows, very deep checkout paths break the MSVC linker; set `CARGO_TARGET_DIR` to a short path.
The test build reads the same variable.

## Setup

Toolchain: JDK 17, Android SDK 35 with NDK r27 or newer (set `ANDROID_HOME` and `ANDROID_NDK_HOME`), Rust with the targets
`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android` and `wasm32-unknown-unknown`, `cargo-ndk`, Bun, and
on Windows the MSVC C++ build tools. Pass `-Platform 26` to `build-android.ps1`, the lowest Android version of the app.

Firebase, only for accounts and sharing:

1. Create a project on the free Spark plan in the [Firebase console](https://console.firebase.google.com) and add an Android
   app with the package name `com.splitwiseclone.debug`.
2. Turn on Google under Authentication, and add the SHA-1 of the signing key in the project settings
   (`keytool -list -v -keystore <keystore>`).
3. Create a Firestore database in production mode and publish the rules:
   `bunx firebase-tools deploy --only firestore:rules --project <project>`.
4. Download `google-services.json` last, into `app/`.

`bun run test:rules` starts Google's emulator with the last version that runs on Java 17. If it stops with "Unable to
establish loopback connection", set `JAVA_TOOL_OPTIONS` to `-Djdk.net.unixdomain.tmpdir=<a short folder>`.

This repository is public. Keep paths, user names and other details of anyone's computer out of it. The compiled engine
contains the paths of the computer that built it, user name included, so set `RUSTFLAGS` to
`--remap-path-prefix=<home folder>=/build` for every engine that goes to the website or into an APK.

## Known limits

- After deleting an account, another device that is still signed in keeps its own copy until someone signs out there.
- Receipt photos are not online. They stay on the device and are deleted when signing out.
- Anyone who has joined a group can change its expenses and payments, make and cancel its link, and take others out or
  delete it. Whoever has the link can join.
- Someone who is taken out can write nothing from that moment, but if the group is open on their screen Firestore
  may take a while to stop showing them changes.
- Version 1.4.0 and older cannot sync any more: the access rules changed with accounts in 1.5.0.
- The website keeps everything in localStorage, about 1.5 KB per expense. Browsers allow a few MB, so it is full
  after some thousand expenses (sooner in Safari). It then refuses to save and says so.
- The website has no app lock and cannot remind you or add recurring bills while it is closed; it catches up
  when opened. On an iPhone, Safari and the Home Screen app each need signing in once.
- When two people edit the same expense, the later edit replaces the earlier one as a whole.
- `join_group_by_invite` and `Group.invite_code` are leftovers from before sharing and are not used.
- Exchange rates change only when somebody taps "Get today's rates" or types their own. They come from
  open.er-api.com, which is free, updates once a day and asks for the link in the dialog.
- Backups do not include receipt photos.
- Release builds need a signing config before they can be distributed.
