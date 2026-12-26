# Splitwiser

Android app for splitting shared costs. Kotlin/Compose UI over a pure-Rust engine that owns all data
and all money maths. Everything lives in one JSON file on the phone and works offline. Groups the user
chooses to share are also kept in Cloud Firestore, so that others can use them from their own phones.

## Layout

| Path | What it is |
| --- | --- |
| `rust-core/` | Domain engine: splits, debts, recurrence, budgets, quick add, storage. One JSON command in, one JSON response out. |
| `rust-core/CONTRACT.md` | The command and DTO contract. Update it with every engine API change. |
| `rust-ffi/` | JNI and C wrapper around the core. |
| `app/src/main/kotlin/com/splitwiseclone/bridge/` | Kotlin side of the contract: DTOs, `SplitwiseEngine`, `RustJniEngine`. |
| `app/.../cloud/` | Shared groups: `GroupSync` carries records between the engine and `GroupCloud` (Firestore, Google sign-in). |
| `firestore.rules` | Who may read and write online. Has to be published by hand in the Firebase console. |
| `app/.../ui/<area>/` | One package per area: `share`, `home`, `groups`, `friends`, `expenses`, `settle`, `plan` (budgets, recurring), `insights`, `activity`, `settings`. Screen and view model side by side. |
| `app/.../ui/components/` | Shared building blocks. Look here before writing a new one. |
| `app/.../ui/theme/` | Colours, type, shapes. |
| `app/.../platform/` | Android services: app lock, sharing, payments, receipts, reminders. |

## Rules that keep it correct

- Money is `Long`/`i64` minor units everywhere. Never use floats for amounts; only FX rates are floats.
- The engine is the only place that computes balances, splits or debts. The UI formats and displays.
- To clear a balance with a friend use `settleFriend`, not one ungrouped `recordSettlement`: the
  latter zeroes the friend's total while their groups still show the debt.
- All merging of shared groups happens in `rust-core/src/share.rs`. Kotlin only moves records; it never
  looks inside `body` or decides which version wins.
- Anything new that a person might want kept private must stay out of `current_records` in `share.rs`.
  `private_details_stay_on_the_phone` tests this.
- After any edit, screens call `onDataChanged`; that is also what sends shared changes.
- The engine runs one command at a time (`COMMANDS` in `lib.rs`). Without that, a sync during a save
  loses data.
- State changes go through `persist_or_rollback` or `change`, so a failed write never leaves memory and disk apart.
- New fields on persisted structs need `#[serde(default)]`, or older files and backups stop opening.
- Adding an engine command touches: `models.rs` (enum + DTOs), `service.rs`, `CONTRACT.md`,
  `EngineModels.kt`, `SplitwiseEngine.kt`, `RustJniEngine.kt`, `FakeSplitwiseEngine.kt`.

## UI conventions

- Colour means direction of money: green is coming to you, coral is what you owe. Everything else is
  neutral ink. Do not use green or coral for decoration, buttons or categories.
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

```powershell
cargo test --workspace                     # engine tests
cargo build -p splitwise-ffi               # engine for this computer, needed by ScreenRenderTest
.\gradlew.bat :app:testDebugUnitTest       # view models, DTOs, and the whole app on the JVM
.\rust-ffi\build-android.ps1               # engine for Android, into app/src/main/jniLibs
.\gradlew.bat :app:assembleDebug           # APK (run the line above first)
```

Sharing needs `app/google-services.json` from the Firebase console (gitignored). It must have been
downloaded after Google sign-in was turned on and the signing key's SHA-1 was added, or it has no web
client ID. Without the file the app builds and simply does not offer sharing.

`assembleBeta` makes the APK to hand to friends: minified, same application ID as debug. All APKs people
install must be signed with the same key, or Android refuses the update and Google sign-in fails.

`GroupSyncTest` runs several real engines against `PretendServer`, which follows the same rules as
`firestore.rules`. Keep the two in step. `ScreenRenderTest` drives the real screens against the real engine and saves a picture of each to
`app/build/screens`. Look at those after any UI change. It is skipped if the host engine is not built.
A dialog containing a text field never goes idle under Robolectric; capture it with `shootFormDialog`.
Text inside `BalanceText` and the floating buttons is exposed as a content description, not as text.

On Windows, very deep checkout paths break the MSVC linker; set `CARGO_TARGET_DIR` to a short path.
The test build reads the same variable. Toolchain setup is in `docs/ENVIRONMENT_AND_BUILD.md`.

## Known limits

- Only shared groups are online. Friends outside groups, budgets, recurring rules and receipt photos stay
  on the phone; the JSON backup is the way to move them.
- Whoever has a group's code can read and change it. There is no way yet to change a code or lock
  someone out.
- When two people edit the same expense, the later edit replaces the earlier one as a whole.
- `join_group_by_invite` and `Group.invite_code` are leftovers from before sharing and are not used.
- Exchange rates are typed in by the user; the defaults are approximate.
- Backups do not include receipt photos.
- Release builds need a signing config before they can be distributed.
