# splitwise-core JSON Command & DTO Contract (v1.2.0)

Crate: `splitwise-core` (`lib` name: `splitwise_core_engine`, Rust 2021, pure Rust — no C deps).

## Entrypoints

- `pub fn execute_json(data_dir: &str, request_json: &str) -> String`
- `pub fn engine_version() -> &'static str` (`"1.2.0"`)
- Stateful API: `SplitwiseService::open(data_dir: impl Into<PathBuf>) -> Result<Self, CoreError>`
- Without files, as in the browser: `SplitwiseService::in_memory(state_json: Option<&str>)`. Save `state_json()` whenever `revision()` goes up.
- `pub fn execute_in(service: &mut SplitwiseService, request_json: &str) -> String` runs a command on a service that is already open.

## Wire Envelopes

### Request
```rust
#[serde(tag = "cmd", content = "payload", rename_all = "snake_case")]
pub enum EngineCommand { ... }
```
- **Unit commands** (no payload): omit `"payload"` entirely, e.g. `{"cmd":"list_friends"}`. (Do NOT send `"payload":{}`.)
- **Payload commands**: include `"payload": { ... }`, e.g. `{"cmd":"add_friend","payload":{"name":"Alex"}}`.

### Response (all `Option` fields serialized explicitly as `null` when absent)
```json
{ "ok": true,  "data": { ... }, "error": null }
{ "ok": false, "data": null,    "error": { "code": "invalid_split", "message": "..." } }
```

### Error Codes
`message` is shown to people as it is, for example `₹50.00 left to split` or `10% left to split`. Never put field names or minor units in it, and never match on its text: use `code`.

- `invalid_json` — malformed JSON, unknown `cmd`, or payload schema mismatch
- `invalid_input` — validation error (blank name, bad date, bad currency, non-positive amount, invalid FX rate)
- `invalid_split` — payers != total, splits != total, percent != 10000 bp, invalid shares/adjustments/itemized receipt
- `not_found` — entity ID not found
- `conflict` — duplicate member, removing current user, removing member/friend with unsettled balances or references
- `storage_error` — disk I/O / atomic rename / corrupt state file error
- `import_error` — invalid backup JSON schema, version, or referential integrity
- `internal_error` — unexpected error (e.g., panic caught in FFI)

## Money, Dates & Units
- **All monetary amounts** are `i64` (`Long` in Kotlin) in **minor units** (e.g. USD `$12.34` = `1234` with `minor_units: 2`; JPY `¥500` = `500` with `minor_units: 0`; KWD `1.250` = `1250` with `minor_units: 3`).
- **Currency codes**: uppercase ISO 4217 3-letter strings (`"USD"`, `"INR"`, `"EUR"`, `"GBP"`, `"JPY"`, `"CAD"`, `"AUD"`, `"SGD"`, `"AED"`, `"CHF"`, `"CNY"`, `"KRW"`, `"MXN"`, `"BRL"`, `"ZAR"`, `"KWD"`, `"BHD"`, `"OMR"`, `"THB"`, `"PHP"`).
- **FX rates**: `BTreeMap<String, f64>` representing **currency units per 1.0 USD** (`"USD": 1.0`). Conversion: `major_usd = major_from / rate_from`, `major_to = major_usd * rate_to`, rounded half-away-from-zero to `to`'s minor units (`f64::round`).
- **Percentages**: `percent_bp: i64` (**basis points**, `10000` = `100.00%`, `1` = `0.01%`).
- **Shares**: `weight: i64` (`>= 0`, sum `> 0`).
- **Adjustments**: `adjustment_minor: i64` (signed delta on top of equal base; remaining `total_minor - sum(adj)` must be `>= 0`; every final share must be `>= 0`).
- **Dates**: `"YYYY-MM-DD"` strings. Timestamps: RFC 3339 UTC strings (`"2026-12-25T10:00:00Z"`).
- **Remainder distribution**: Largest-remainder (Hamilton) using `i128` arithmetic, tie-breaking by `user_id` ascending (for itemized per-line equal split, tie-break rotates by line index `item_idx % n` over sorted `user_id`s). Shares ALWAYS sum strictly to `total_minor`.

## Enums (all serialized as `snake_case` strings)

- `GroupType`: `trip`, `home`, `couple`, `other`
- `SplitMode`: `equal`, `exact`, `percent`, `shares`, `adjustment`, `itemized`
- `ExpenseCategory` (18): `general`, `groceries`, `dining`, `rent`, `utilities`, `internet`, `transportation`, `fuel`, `flight`, `hotel`, `entertainment`, `movies`, `shopping`, `healthcare`, `insurance`, `gifts`, `subscriptions`, `education`
- `PaymentMethod`: `cash`, `upi`, `venmo`, `paypal`, `bank_transfer`, `card`, `other`
- `RecurrenceFrequency`: `daily`, `weekly`, `biweekly`, `monthly`, `yearly`
- `ThemeMode`: `system`, `light`, `dark`
- `ActivityType`: `expense_added`, `expense_updated`, `expense_deleted`, `expense_restored`, `settlement_added`, `settlement_updated`, `settlement_deleted`, `comment_added`, `comment_deleted`, `group_created`, `group_updated`, `group_archived`, `group_deleted`, `member_added`, `member_removed`, `friend_added`, `friend_updated`, `friend_removed`, `recurring_created`, `recurring_updated`, `recurring_deleted`, `recurring_generated`, `data_imported`

## Core DTOs (exact field names & types)

### `User`
```json
{
  "id": "string",
  "name": "string",
  "email": "string | null",
  "phone": "string | null",
  "upi_id": "string | null",
  "avatar_color": "#1CC29F",
  "is_current_user": true,
  "created_at": "RFC3339"
}
```

### `AppSettings`
```json
{
  "default_currency": "USD",
  "theme_mode": "system",
  "app_lock_enabled": false,
  "reminders_enabled": true,
  "reminder_interval_hours": 24,
  "single_currency": false
}
```

### `CurrencyInfo`
```json
{ "code": "USD", "name": "US Dollar", "symbol": "$", "minor_units": 2 }
```

### `FxRatesSnapshot`
```json
{ "base_currency": "USD", "rates": { "USD": 1.0, "INR": 84.0 }, "updated_at": "RFC3339" }
```

### `CurrencyAmount`
```json
{ "currency": "USD", "amount_minor": 1234 }
```

With `single_currency` on, balances in several currencies are shown as one amount in the main currency, converted at the
exchange rates. `CurrencyAmount`, `DebtEdge`, `MemberBalance` and `GroupTotals` then carry `"approximate": true`. This changes
`shown_balances`, `shown_debts`, `member_balances`, `get_group_totals`, and in `GroupSummary` also `your_debts`,
`your_balances_by_currency` and `total_spent_by_currency`. Everything used for settling stays exact: `balances_by_currency`
of a friend, `active_debts`, `raw_debts`, `simplified_debts` and `get_simplified_debts`.

### `Group`
```json
{
  "id": "string",
  "name": "string",
  "group_type": "trip",
  "member_ids": ["u1", "u2"],
  "simplify_debts": true,
  "default_split_mode": "equal",
  "default_currency": "USD",
  "invite_code": "AB12CD34",
  "invite_link": "splitwiseclone://join/AB12CD34",
  "is_archived": false,
  "created_at": "RFC3339",
  "updated_at": "RFC3339"
}
```

### `ExpensePayer`
```json
{ "user_id": "string", "paid_minor": 1000 }
```

### `ExpenseShare`
```json
{
  "user_id": "string",
  "owed_minor": 500,
  "percent_bp": 5000,
  "weight": null,
  "adjustment_minor": null
}
```
(`percent_bp`, `weight`, `adjustment_minor` are `i64 | null`.)

### `SplitInput` (discriminator `"mode"`, `snake_case`)
- `{ "mode": "equal", "participant_ids": ["u1", "u2"] }`
- `{ "mode": "exact", "items": [{ "user_id": "u1", "amount_minor": 600 }, { "user_id": "u2", "amount_minor": 400 }] }`
- `{ "mode": "percent", "items": [{ "user_id": "u1", "percent_bp": 6000 }, { "user_id": "u2", "percent_bp": 4000 }] }`
- `{ "mode": "shares", "items": [{ "user_id": "u1", "weight": 2 }, { "user_id": "u2", "weight": 1 }] }`
- `{ "mode": "adjustment", "items": [{ "user_id": "u1", "adjustment_minor": 200 }, { "user_id": "u2", "adjustment_minor": 0 }] }`
- `{ "mode": "itemized", "receipt": ItemizedReceiptInput }`

### `ItemizedReceiptInput` & `ItemizedLineItemInput`
```json
{
  "items": [
    { "name": "Pasta", "amount_minor": 2400, "quantity": 1, "assigned_user_ids": ["u1", "u2"] }
  ],
  "tax_minor": 240,
  "tip_minor": 360,
  "discount_minor": 0
}
```
(`quantity` defaults to `1` if omitted; `amount_minor` is the line total in minor units.)

### `ItemizedBreakdown`
```json
{
  "subtotal_minor": 2400,
  "tax_minor": 240,
  "tip_minor": 360,
  "discount_minor": 0,
  "total_minor": 3000,
  "per_user": [
    {
      "user_id": "u1",
      "items_minor": 1200,
      "tax_minor": 120,
      "tip_minor": 180,
      "discount_minor": 0,
      "total_minor": 1500
    }
  ]
}
```

### `ExpenseComment`
```json
{ "id": "string", "author_id": "string", "body": "string", "created_at": "RFC3339" }
```

### `Expense`
```json
{
  "id": "string",
  "group_id": "string | null",
  "description": "string",
  "total_minor": 3000,
  "currency": "USD",
  "category": "dining",
  "date": "2026-12-25",
  "notes": "string",
  "receipt_uri": "string | null",
  "payers": [{ "user_id": "u1", "paid_minor": 3000 }],
  "split_mode": "equal",
  "shares": [{ "user_id": "u1", "owed_minor": 1500, "percent_bp": null, "weight": null, "adjustment_minor": null }],
  "itemized": "ItemizedReceiptInput | null",
  "comments": [],
  "recurring_rule_id": "string | null",
  "created_by": "u1",
  "created_at": "RFC3339",
  "updated_at": "RFC3339",
  "is_deleted": false,
  "deleted_at": null
}
```

### `Settlement`
```json
{
  "id": "string",
  "group_id": "string | null",
  "from_user_id": "u2",
  "to_user_id": "u1",
  "amount_minor": 1500,
  "currency": "USD",
  "payment_method": "upi",
  "date": "2026-12-25",
  "note": "Dinner settle up",
  "created_at": "RFC3339",
  "updated_at": "RFC3339",
  "is_deleted": false,
  "deleted_at": null
}
```

### `RecurringRule`
```json
{
  "id": "string",
  "group_id": "string | null",
  "description": "Monthly Rent",
  "total_minor": 180000,
  "currency": "USD",
  "category": "rent",
  "notes": "",
  "payers": [{ "user_id": "u1", "paid_minor": 180000 }],
  "split_input": { "mode": "equal", "participant_ids": ["u1", "u2"] },
  "frequency": "monthly",
  "start_date": "2026-01-31",
  "anchor_day": 31,
  "next_due_date": "2026-02-28",
  "end_date": null,
  "active": true,
  "last_generated_date": "2026-01-31",
  "created_by": "u1",
  "created_at": "RFC3339",
  "updated_at": "RFC3339"
}
```

### `DebtEdge`
```json
{
  "from_user_id": "u2",
  "to_user_id": "u1",
  "currency": "USD",
  "amount_minor": 1500,
  "group_id": "string | null"
}
```

### `MemberBalance`
```json
{
  "user_id": "u1",
  "currency": "USD",
  "net_minor": 1500,
  "paid_minor": 3000,
  "owed_minor": 1500
}
```
Sign convention: positive `net_minor` = owed TO this user (creditor); negative = this user owes (debtor).
For friend balances (relative to current user): positive `net_minor` = friend owes YOU; negative = YOU owe friend.

### `FriendSummary`
```json
{
  "user": User,
  "balances_by_currency": [{ "currency": "USD", "amount_minor": 1500 }],
  "shown_balances": [{ "currency": "INR", "amount_minor": 139425, "approximate": true }],
  "converted_net_minor": 1500,
  "display_currency": "USD",
  "shared_group_count": 1
}
```

### `FriendDetail`
```json
{
  "user": User,
  "balances_by_currency": [{ "currency": "USD", "amount_minor": 1500 }],
  "shown_balances": [{ "currency": "INR", "amount_minor": 139425, "approximate": true }],
  "converted_net_minor": 1500,
  "display_currency": "USD",
  "shared_groups": [GroupSummary],
  "direct_expenses": [Expense],
  "shared_expenses": [Expense],
  "settlements": [Settlement]
}
```

### `GroupSummary`
```json
{
  "group": Group,
  "member_count": 3,
  "total_spent_by_currency": [{ "currency": "USD", "amount_minor": 10000 }],
  "your_balances_by_currency": [{ "currency": "USD", "amount_minor": 2500 }],
  "your_converted_net_minor": 2500,
  "display_currency": "USD",
  "expense_count": 4,
  "your_debts": [DebtEdge]
}
```
`your_debts` holds the debts you are part of, largest first, simplified if the group is.

### `GroupTotals`
```json
{
  "currency": "INR",
  "spent_minor": 130000,
  "you_paid_minor": 100000,
  "your_share_minor": 65000,
  "payments_made_minor": 0,
  "payments_received_minor": 20000,
  "balance_change_minor": 15000,
  "members": [{ "user_id": "u_self", "paid_minor": 100000, "share_minor": 65000 }]
}
```
`balance_change_minor` is paid - share + payments made - payments received.

### `GroupDetail`
```json
{
  "group": Group,
  "members": [User],
  "member_balances": [MemberBalance],
  "total_spent_by_currency": [CurrencyAmount],
  "converted_total_minor": 10000,
  "display_currency": "USD",
  "raw_debts": [DebtEdge],
  "simplified_debts": [DebtEdge],
  "active_debts": [DebtEdge],
  "shown_debts": [DebtEdge],
  "expenses": [Expense],
  "settlements": [Settlement]
}
```

### `BalancesSummary`
```json
{
  "display_currency": "USD",
  "total_you_are_owed_minor": 5000,
  "total_you_owe_minor": 2000,
  "net_converted_minor": 3000,
  "by_currency": [{ "currency": "USD", "amount_minor": 3000 }],
  "friend_balances": [FriendSummary],
  "group_balances": [GroupSummary],
  "simplified_suggestions": [DebtEdge]
}
```

### `ActivityItem`
```json
{
  "id": "string",
  "activity_type": "expense_added",
  "timestamp": "RFC3339",
  "actor_id": "u1",
  "group_id": "string | null",
  "expense_id": "string | null",
  "settlement_id": "string | null",
  "summary": "You added \"Dinner\" ($30.00)",
  "currency": "USD | null",
  "user_net_impact_minor": "1500 | null"
}
```

### `InsightsResponse`
```json
{
  "currency": "USD",
  "monthly_trend": [{ "month": "2026-12", "total_spent_minor": 12000, "your_share_minor": 5000, "you_paid_minor": 7000 }],
  "category_breakdown": [{ "category": "dining", "total_minor": 5000, "your_share_minor": 2500, "percentage_bp": 4167, "expense_count": 2 }],
  "member_totals": [{ "user_id": "u1", "name": "You", "paid_minor": 7000, "owed_minor": 5000, "net_minor": 2000 }],
  "group_totals": [{ "group_id": "g1 | null", "name": "Goa Trip", "total_minor": 12000, "your_share_minor": 4000, "expense_count": 3 }],
  "total_spent_minor": 12000,
  "your_total_share_minor": 5000,
  "your_total_paid_minor": 7000,
  "expense_count": 3
}
```

### `BootstrapData`
```json
{
  "current_user": User,
  "settings": AppSettings,
  "currencies": [CurrencyInfo],
  "fx_rates": FxRatesSnapshot,
  "friends": [FriendSummary],
  "groups": [GroupSummary],
  "balances": BalancesSummary
}
```

### `ExportFileResponse`
```json
{ "filename": "splitwise_export.csv", "mime_type": "text/csv", "content": "..." }
```

### `SplitPreviewResponse`
```json
{
  "total_minor": 3000,
  "currency": "USD",
  "split_mode": "itemized",
  "payers": [ExpensePayer],
  "shares": [ExpenseShare],
  "itemized_breakdown": ItemizedBreakdown
}
```

### `GenerateRecurringResponse`
```json
{
  "generated_expenses": [Expense],
  "updated_rules": [RecurringRule]
}
```

### `ConvertAmountResponse`
```json
{
  "from_currency": "USD",
  "to_currency": "INR",
  "from_amount_minor": 1000,
  "to_amount_minor": 84000,
  "rate_used": 84.0
}
```

### `UpiUriResponse`
```json
{ "uri": "upi://pay?pa=friend%40upi&pn=Alex&am=15.00&cu=INR&tn=Settle+up" }
```

### `DeleteAck`
```json
{ "deleted": true, "id": "string" }
```

### `DeleteCommentAck`
```json
{ "deleted": true, "expense_id": "string", "comment_id": "string" }
```

### `Budget` & `BudgetStatus`
```json
{ "id": "string", "category": "dining | null", "amount_minor": 12000, "currency": "USD", "created_at": "RFC3339", "updated_at": "RFC3339" }
```
`category: null` covers all spending. There is at most one budget per category.
```json
{ "budget": Budget, "month": "2026-12", "spent_minor": 7000, "remaining_minor": 5000, "used_bp": 5833 }
```
`spent_minor` is **your own share** of that month's expenses, converted to the budget's currency. `remaining_minor` goes negative and `used_bp` passes `10000` once you are over. Lists are sorted with the overall budget first, then by `used_bp` descending.

### `QuickAddDraft`
```json
{
  "description": "Dinner",
  "amount_minor": "120050 | null",
  "currency": "INR",
  "category": "dining",
  "date": "2026-12-25",
  "group_id": "string | null",
  "participant_ids": ["u_self", "u_alex"],
  "payer_id": "u_self",
  "unmatched_names": ["Zoe"]
}
```
Nothing is saved: the app shows the draft for checking first. `unmatched_names` lists people who are not friends, whose first name is shared by two friends, or who are not in the named group.

### `CategorySuggestion`
```json
{ "category": "dining | null" }
```

### `QrCodeResponse`
```json
{ "size": 33, "modules": "1110..." }
```
`modules` holds `size * size` characters row by row, `1` = dark. The quiet zone (4 modules on every side) is left to the renderer.

### Accounts and shared groups: `SharedRecord`, `SharedGroupInfo`, `SharedGroupPreview`
```json
{ "id": "exp_...", "kind": "group | member | person | expense | settlement | rule | budget | profile", "version": 1766766000000, "by": "u_...", "body": "{...}" }
```
A group is a set of these on a server, under its 24-letter `code`. What belongs to the account alone is another set, with `personal` as its group id and code: friends, expenses and payments in no group, recurring rules, budgets and the profile. In there you are `u_self`, and a `body` of `null` means the thing was removed. `body` is engine JSON that nothing else needs to read. Record ids are `group`, `member:<id>`, `person:<id>`, `rule:<id>`, `budget:<id>`, `profile`, or the expense or payment id. The higher `version` wins.
```json
{ "group_id": "g_...", "code": "...", "self_member_id": "u_...", "cursor_ms": 0, "joined_count": 2, "online": true, "unread_count": 0 }
{ "group_id": "g_...", "name": "Goa", "members": [{ "id": "u_...", "name": "Asha", "avatar_color": "#...", "joined": true }], "already_joined": false, "suggested_member_id": "string | null" }
```
Rules the engine keeps:
- In a group, `u_self` never leaves the device. It is swapped for `self_member_id` on the way out and back on the way in.
- Emails, phone numbers, receipt photos, recurring rules, budgets and other groups are never included in a group. Names, UPI IDs and avatar colours are.
- Incoming records are checked like a restored backup. A bad one is skipped, and none can touch data outside its group.
- A skipped record of a group may come from a newer version of the app. It is kept in `SharedGroup.unread` and tried again whenever the engine starts; `unread_count` says how many there are.
- Someone who has joined decides on their own name, UPI ID and colour. Theirs win over a change made here, whatever the versions.
- Nothing is lost offline: edits stay pending until `mark_shared_pushed`, and keep the version they got when first noticed.

## Complete Command Table

| `cmd` | `payload` | `data` |
|---|---|---|
| `ping` | *(omit)* | `{ "version": String, "status": "ok" }` |
| `get_bootstrap` | *(omit)* | `BootstrapData` |
| `load_sample_data` | *(omit)* | `BootstrapData` |
| `reset_all_data` | *(omit)* | `BootstrapData` |
| `get_profile` | *(omit)* | `User` |
| `update_profile` | `{ name?, email?, phone?, upi_id?, avatar_color? }` | `User` |
| `get_settings` | *(omit)* | `AppSettings` |
| `update_settings` | `{ default_currency?, theme_mode?, app_lock_enabled?, reminders_enabled?, reminder_interval_hours?, single_currency? }` | `AppSettings` |
| `list_currencies` | *(omit)* | `Vec<CurrencyInfo>` |
| `get_fx_rates` | *(omit)* | `FxRatesSnapshot` |
| `list_exchange_rates` | *(omit)* | `Vec<{ currency, name, worth }>`: what one unit of every other currency is worth in the main one |
| `set_exchange_rate` | `{ currency, worth }` | The same list. The worth of all other currencies stays as it is |
| `set_live_rates` | `{ rates: { code: units per US dollar } }` | The same list. Refused as a whole unless every supported currency is there |
| `convert_amount` | `{ amount_minor, from_currency, to_currency }` | `ConvertAmountResponse` |
| `list_friends` | *(omit)* | `Vec<FriendSummary>` |
| `get_friend_detail` | `{ id }` | `FriendDetail` |
| `add_friend` | `{ name, email?, phone?, upi_id?, avatar_color? }` | `User` |
| `update_friend` | `{ id, name?, email?, phone?, upi_id?, avatar_color? }` | `User` |
| `remove_friend` | `{ id }` | `DeleteAck` |
| `list_groups` | `{ include_archived?: bool }` | `Vec<GroupSummary>` |
| `get_group_detail` | `{ id }` | `GroupDetail` |
| `get_group_totals` | `{ id, month?: "YYYY-MM" }` | `Vec<GroupTotals>`, one per currency, or one in all with `single_currency`; everything since the start without `month` |
| `create_group` | `{ name, group_type, member_ids, simplify_debts?: bool, default_split_mode?: SplitMode, default_currency?: String }` | `Group` |
| `update_group` | `{ id, name?, group_type?, simplify_debts?, default_split_mode?, default_currency? }` | `Group` |
| `archive_group` | `{ id, archived: bool }` | `Group` |
| `delete_group` | `{ id }` | `DeleteAck` |
| `add_group_member` | `{ group_id, user_id }` | `Group` |
| `remove_group_member` | `{ group_id, user_id }` | `Group` |
| `regenerate_invite_code` | `{ id }` | `Group` |
| `join_group_by_invite` | `{ invite_code }` | `Group` |
| `preview_split` | `{ total_minor, currency, payers: [ExpensePayer], split_input: SplitInput }` | `SplitPreviewResponse` |
| `preview_itemized` | `ItemizedReceiptInput` | `ItemizedBreakdown` |
| `add_expense` | `CreateExpenseRequest` (`group_id?, description, total_minor, currency, category, date, notes?, receipt_uri?, payers, split_input`) | `Expense` |
| `update_expense` | `UpdateExpenseRequest` (`id, group_id?, description, total_minor, currency, category, date, notes?, receipt_uri?, payers, split_input`) | `Expense` |
| `get_expense` | `{ id }` | `Expense` |
| `delete_expense` | `{ id }` | `Expense` (soft-deleted tombstone) |
| `restore_expense` | `{ id }` | `Expense` |
| `list_expenses` | `SearchExpensesRequest` (all optional: `query?, group_id?, friend_id?, category?, currency?, start_date?, end_date?, min_amount_minor?, max_amount_minor?, include_deleted?: bool`) | `Vec<Expense>` |
| `search_expenses` | `SearchExpensesRequest` | `Vec<Expense>` |
| `add_comment` | `{ expense_id, body, author_id? }` | `ExpenseComment` |
| `delete_comment` | `{ expense_id, comment_id }` | `DeleteCommentAck` |
| `list_recurring` | *(omit)* | `Vec<RecurringRule>` |
| `create_recurring` | `{ group_id?, description, total_minor, currency, category, notes?, payers, split_input, frequency, start_date, end_date? }` | `RecurringRule` |
| `update_recurring` | `{ id, description?, total_minor?, currency?, category?, notes?, payers?, split_input?, frequency?, next_due_date?, end_date?, active? }` | `RecurringRule` |
| `delete_recurring` | `{ id }` | `DeleteAck` |
| `generate_due_recurring` | `{ today_date }` | `GenerateRecurringResponse`. A bill's id comes from its rule and date, so two devices add the same one |
| `get_balances_summary` | *(omit)* | `BalancesSummary` |
| `get_simplified_debts` | `{ group_id?, force_simplify?: bool }` | `Vec<DebtEdge>` |
| `build_upi_uri` | `{ payee_upi_id, payee_name, amount_minor, currency?, note? }` | `UpiUriResponse` |
| `record_settlement` | `{ group_id?, from_user_id, to_user_id, amount_minor, currency, payment_method, date, note? }` | `Settlement` |
| `update_settlement` | `{ id, group_id?, from_user_id?, to_user_id?, amount_minor?, currency?, payment_method?, date?, note? }` | `Settlement` |
| `delete_settlement` | `{ id }` | `DeleteAck` |
| `list_settlements` | `{ group_id?, friend_id?, include_deleted?: bool }` | `Vec<Settlement>` |
| `settle_friend` | `{ friend_id, payment_method, date, note? }` | `Vec<Settlement>` |
| `build_qr` | `{ text }` | `QrCodeResponse` |
| `share_group` | `{ group_id, your_name? }` | `SharedGroupInfo` (`invalid_input` while the profile has no real name) |
| `use_account` | `{ account_id, name?, email? }` | `{ changed: bool }`. Everything on the device belongs to this account from now on. Sample data goes, what was added signed out comes along, and what belonged to another account is taken off the device |
| `sign_out` | *(none)* | `{ changed: true }`. Empties the device, apart from settings about the device itself |
| `new_code` | *(none)* | `{ code }`, for an invite |
| `mark_group_online` | `{ group_id }` | `{ changed: false }`. The server knows the group, and that you are in it |
| `drop_shared_group` | `{ group_id }` | `DeleteAck`. Takes the group and what is in it off this device only |
| `list_groups_to_leave` | *(none)* | `Vec<string>`: codes of groups deleted here that the account has not left yet |
| `mark_group_left` | `{ code }` | `{ changed: false }` |
| `list_shared_groups` | *(none)* | `Vec<SharedGroupInfo>` |
| `shared_changes` | `{ group_id }` | `Vec<SharedRecord>` to send |
| `mark_shared_pushed` | `{ group_id, records: [{ id, version }] }` | `{ changed: false }` |
| `apply_shared_records` | `{ group_id, records, cursor_ms }` | `{ changed: bool }` |
| `preview_shared_group` | `{ records }` | `SharedGroupPreview` (saves nothing). `suggested_member_id` is the member you probably are, for example because your name matches |
| `join_shared_group` | `{ code, records, member_id?, your_name?, cursor_ms }` | `Group` (`conflict` if it is already on this phone) |
| `find_share_code` | `{ text }` | `{ code: string \| null }` |
| `parse_quick_add` | `{ text, today_date }` | `QuickAddDraft` |
| `suggest_category` | `{ description }` | `CategorySuggestion` |
| `list_budgets` | `{ month: "YYYY-MM" }` | `Vec<BudgetStatus>` |
| `set_budget` | `{ category?, amount_minor, currency }` | `Budget` (replaces the category's existing budget) |
| `delete_budget` | `{ id }` | `DeleteAck` |
| `list_activity` | `{ group_id?, friend_id?, activity_type?, query?, limit?: usize }` | `Vec<ActivityItem>` |
| `get_insights` | `{ group_id?, currency?, start_date?, end_date? }` | `InsightsResponse` |
| `export_csv` | `{ group_id?, include_deleted?: bool }` | `ExportFileResponse` |
| `export_backup_json` | *(omit)* | `ExportFileResponse` |
| `import_backup_json` | `{ json_content }` | `BootstrapData` |

Note on `settle_friend`: a friend's balance is the sum of what is open in each group plus the non-group ledger. A single `record_settlement` without a `group_id` would zero that sum but leave the groups still showing a debt, so `settle_friend` records one settlement per group and currency, in one atomic write.

Note on compatibility: older state files and backups have no `budgets` (before 1.1.0) or `shared_groups` (before 1.2.0), and no `account_id`, `leaving` or `SharedGroup.online` (before 1.5.0), or `SharedGroup.unread` (before 1.6.2); all default to empty, and `schema_version` stays `1`. New installs default to INR since 1.2.0.

Note on concurrency: `execute_json` runs one command at a time per process, because each one reads and rewrites the state file.

Note on `Update*` optional string fields that can be cleared: `email`, `phone`, `upi_id`, `receipt_uri`, `group_id`, `end_date` — omitted or `null` leaves unchanged; for `update_expense` and `update_settlement` where `group_id` / `receipt_uri` are full replacements, `update_expense` replaces `group_id` and `receipt_uri` directly (`null` = clear), while `update_profile` / `update_friend` treat `null`/absent as keep existing (empty string `""` clears optional string fields like `email`, `phone`, `upi_id`!). This convention is documented so UI dialogs stay simple.

## Sample Request / Response

Request:
```json
{
  "cmd": "add_expense",
  "payload": {
    "group_id": "g_goa",
    "description": "Beachside Dinner",
    "total_minor": 1000,
    "currency": "USD",
    "category": "dining",
    "date": "2026-12-25",
    "notes": "Split three ways",
    "receipt_uri": null,
    "payers": [{ "user_id": "u_self", "paid_minor": 1000 }],
    "split_input": {
      "mode": "equal",
      "participant_ids": ["u_self", "u_alex", "u_maya"]
    }
  }
}
```

Response:
```json
{
  "ok": true,
  "data": {
    "id": "exp_...",
    "group_id": "g_goa",
    "description": "Beachside Dinner",
    "total_minor": 1000,
    "currency": "USD",
    "category": "dining",
    "date": "2026-12-25",
    "notes": "Split three ways",
    "receipt_uri": null,
    "payers": [{ "user_id": "u_self", "paid_minor": 1000 }],
    "split_mode": "equal",
    "shares": [
      { "user_id": "u_alex", "owed_minor": 334, "percent_bp": null, "weight": null, "adjustment_minor": null },
      { "user_id": "u_maya", "owed_minor": 333, "percent_bp": null, "weight": null, "adjustment_minor": null },
      { "user_id": "u_self", "owed_minor": 333, "percent_bp": null, "weight": null, "adjustment_minor": null }
    ],
    "itemized": null,
    "comments": [],
    "recurring_rule_id": null,
    "created_by": "u_self",
    "created_at": "2026-12-25T10:30:00Z",
    "updated_at": "2026-12-25T10:30:00Z",
    "is_deleted": false,
    "deleted_at": null
  },
  "error": null
}
```
