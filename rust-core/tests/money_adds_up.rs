//! Makes up groups full of random expenses, edits, deletions and payments, works out every balance
//! again here in the simplest way possible, and compares. Nothing in this file uses the engine's maths.

use serde_json::{json, Value};
use splitwise_core_engine::{execute_in, SplitwiseService};
use std::collections::BTreeMap;

/// Always the same numbers, so that a failure can be repeated.
struct Dice(u64);
impl Dice {
    fn below(&mut self, limit: i64) -> i64 {
        self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        ((self.0 >> 33) % limit as u64) as i64
    }
    fn between(&mut self, low: i64, high: i64) -> i64 {
        low + self.below(high - low + 1)
    }
    /// Cuts a total into random parts, some of them possibly nothing.
    fn cut(&mut self, total: i64, parts: usize) -> Vec<i64> {
        let mut cuts: Vec<i64> = (1..parts).map(|_| self.between(0, total)).collect();
        cuts.extend([0, total]);
        cuts.sort();
        cuts.windows(2).map(|pair| pair[1] - pair[0]).collect()
    }
    fn some_of(&mut self, all: &[String]) -> Vec<String> {
        let mut chosen: Vec<String> = all.iter().filter(|_| self.below(3) > 0).cloned().collect();
        if chosen.is_empty() {
            chosen.push(all[self.below(all.len() as i64) as usize].clone());
        }
        chosen
    }
}

fn call(engine: &mut SplitwiseService, cmd: &str, payload: Value) -> Value {
    let request = if payload.is_null() { json!({ "cmd": cmd }) } else { json!({ "cmd": cmd, "payload": payload }) };
    let answer: Value = serde_json::from_str(&execute_in(engine, &request.to_string())).expect("json");
    assert_eq!(answer["ok"], true, "{request}\n{}", answer["error"]);
    answer["data"].clone()
}

/// What an expense should cost each person before rounding, and how far rounding may move it.
struct Fair {
    split: Value,
    total: i64,
    each: BTreeMap<String, f64>,
    slack: f64,
}

fn random_split(dice: &mut Dice, members: &[String]) -> Fair {
    let people = dice.some_of(members);
    let n = people.len();
    let total = if dice.below(8) == 0 { dice.between(1, 9) } else { dice.between(1, 5_000_000) };
    let zip = |amounts: Vec<f64>| people.iter().cloned().zip(amounts).collect::<BTreeMap<_, _>>();
    let items = |name: &str, values: &[i64]| -> Vec<Value> {
        people.iter().zip(values).map(|(id, value)| json!({ "user_id": id, name: value })).collect()
    };
    match dice.below(6) {
        0 => Fair {
            split: json!({ "mode": "equal", "participant_ids": people }),
            total, each: zip(vec![total as f64 / n as f64; n]), slack: 1.0,
        },
        1 => {
            let parts = dice.cut(total, n);
            Fair {
                split: json!({ "mode": "exact", "items": items("amount_minor", &parts) }),
                total, each: zip(parts.iter().map(|part| *part as f64).collect()), slack: 0.0,
            }
        }
        2 => {
            let parts = dice.cut(10_000, n);
            Fair {
                split: json!({ "mode": "percent", "items": items("percent_bp", &parts) }),
                total, each: zip(parts.iter().map(|bp| total as f64 * *bp as f64 / 10_000.0).collect()), slack: 1.0,
            }
        }
        3 => {
            let mut weights: Vec<i64> = (0..n).map(|_| dice.between(0, 7)).collect();
            weights[0] += 1;
            let all: i64 = weights.iter().sum();
            Fair {
                split: json!({ "mode": "shares", "items": items("weight", &weights) }),
                total, each: zip(weights.iter().map(|w| total as f64 * *w as f64 / all as f64).collect()), slack: 1.0,
            }
        }
        4 => {
            // Small enough that nobody ends up below nothing.
            let room = total / (2 * n as i64);
            let extra: Vec<i64> = (0..n).map(|_| dice.between(-room / 2, room)).collect();
            let base = (total - extra.iter().sum::<i64>()) as f64 / n as f64;
            Fair {
                split: json!({ "mode": "adjustment", "items": items("adjustment_minor", &extra) }),
                total, each: zip(extra.iter().map(|e| base + *e as f64).collect()), slack: 1.0,
            }
        }
        _ => {
            let lines: Vec<(i64, Vec<String>)> =
                (0..dice.between(1, 6)).map(|_| (dice.between(1, 400_000), dice.some_of(members))).collect();
            let food: i64 = lines.iter().map(|line| line.0).sum();
            let (tax, tip, discount) = (dice.between(0, food / 5), dice.between(0, food / 5), dice.between(0, food / 2));
            let mut each = BTreeMap::new();
            for (amount, who) in &lines {
                for id in who {
                    *each.entry(id.clone()).or_insert(0.0) += *amount as f64 / who.len() as f64;
                }
            }
            let total = food + tax + tip - discount;
            each.values_mut().for_each(|cost| *cost *= total as f64 / food as f64);
            let receipt: Vec<Value> = lines.iter().enumerate()
                .map(|(i, (amount, who))| json!({ "name": format!("Item {i}"), "amount_minor": amount, "assigned_user_ids": who }))
                .collect();
            Fair {
                split: json!({ "mode": "itemized", "receipt": {
                    "items": receipt, "tax_minor": tax, "tip_minor": tip, "discount_minor": discount
                } }),
                // Every line, and then tax, tip and discount, is rounded to a whole unit by itself.
                total, each, slack: lines.len() as f64 * 1.5 + 3.0,
            }
        }
    }
}

type Nets = BTreeMap<(String, String), i64>;

#[derive(Clone)]
struct Entry { id: String, currency: String, month: String, moves: Vec<(String, i64)>, deleted: bool }

fn nets_of<'a>(entries: impl Iterator<Item = &'a Entry>) -> Nets {
    let mut nets = Nets::new();
    for entry in entries.filter(|entry| !entry.deleted) {
        for (id, amount) in &entry.moves {
            *nets.entry((id.clone(), entry.currency.clone())).or_insert(0) += amount;
        }
    }
    nets.retain(|_, net| *net != 0);
    nets
}

fn engine_nets(detail: &Value) -> Nets {
    detail["member_balances"].as_array().expect("balances").iter()
        .map(|b| ((text(&b["user_id"]), text(&b["currency"])), b["net_minor"].as_i64().expect("net")))
        .filter(|(_, net)| *net != 0)
        .collect()
}

/// Paying every debt in the list has to leave everybody at exactly nothing.
fn assert_clears(debts: &Value, nets: &Nets, what: &str) {
    let mut left = nets.clone();
    for debt in debts.as_array().expect("debts") {
        let (currency, amount) = (text(&debt["currency"]), debt["amount_minor"].as_i64().expect("amount"));
        assert!(amount > 0, "{what}: {debt}");
        *left.entry((text(&debt["from_user_id"]), currency.clone())).or_insert(0) += amount;
        *left.entry((text(&debt["to_user_id"]), currency)).or_insert(0) -= amount;
    }
    assert!(left.values().all(|net| *net == 0), "{what} leave {left:?}");
}

fn text(value: &Value) -> String {
    value.as_str().expect("text").to_string()
}

fn check(engine: &mut SplitwiseService, group: &str, entries: &[Entry]) {
    let nets = nets_of(entries.iter());
    let detail = call(engine, "get_group_detail", json!({ "id": group }));
    assert_eq!(engine_nets(&detail), nets, "balances");
    for currency in ["INR", "JPY", "KWD"] {
        assert_eq!(nets.iter().filter(|((_, c), _)| c == currency).map(|(_, net)| net).sum::<i64>(), 0);
    }
    assert_clears(&detail["raw_debts"], &nets, "raw debts");
    assert_clears(&detail["simplified_debts"], &nets, "simplified debts");
    assert_clears(&detail["active_debts"], &nets, "active debts");

    // The totals page: all time is your balance, and the months add up to it.
    let mine = |currency: &str| nets.get(&("u_self".to_string(), currency.to_string())).copied().unwrap_or(0);
    let mut by_month: BTreeMap<String, i64> = BTreeMap::new();
    let mut months: Vec<&String> = entries.iter().map(|entry| &entry.month).collect();
    months.sort();
    months.dedup();
    for month in months {
        for totals in call(engine, "get_group_totals", json!({ "id": group, "month": month })).as_array().expect("totals") {
            *by_month.entry(text(&totals["currency"])).or_insert(0) += totals["balance_change_minor"].as_i64().expect("change");
        }
    }
    for totals in call(engine, "get_group_totals", json!({ "id": group })).as_array().expect("totals") {
        let currency = text(&totals["currency"]);
        assert_eq!(totals["balance_change_minor"], mine(&currency), "totals");
        assert_eq!(by_month[&currency], mine(&currency), "months");
        let sum = |what: &str| totals["members"].as_array().expect("members").iter().map(|m| m[what].as_i64().expect(what)).sum::<i64>();
        assert_eq!(totals["spent_minor"], sum("paid_minor"));
        assert_eq!(totals["spent_minor"], sum("share_minor"));
    }

    // What friends owe you, added up, is your balance too. So is the line in the list of groups.
    let mut friends: BTreeMap<String, i64> = BTreeMap::new();
    for friend in call(engine, "list_friends", Value::Null).as_array().expect("friends") {
        for balance in friend["balances_by_currency"].as_array().expect("balances") {
            *friends.entry(text(&balance["currency"])).or_insert(0) += balance["amount_minor"].as_i64().expect("amount");
        }
    }
    let listed = call(engine, "list_groups", json!({}));
    for currency in ["INR", "JPY", "KWD"] {
        assert_eq!(friends.get(currency).copied().unwrap_or(0), mine(currency), "friends in {currency}");
        let shown = listed[0]["your_balances_by_currency"].as_array().expect("yours").iter()
            .find(|b| b["currency"] == currency).map_or(0, |b| b["amount_minor"].as_i64().expect("amount"));
        assert_eq!(shown, mine(currency), "group list in {currency}");
        let debts: i64 = listed[0]["your_debts"].as_array().expect("debts").iter().filter(|d| d["currency"] == currency)
            .map(|d| d["amount_minor"].as_i64().expect("amount") * if d["to_user_id"] == "u_self" { 1 } else { -1 }).sum();
        assert_eq!(debts, mine(currency), "your debts in {currency}");
    }
}

/// 120 groups in four parts, which run at the same time.
#[test]
fn balances_are_right_whatever_happens_1() {
    balances_are_right(0..30);
}
#[test]
fn balances_are_right_whatever_happens_2() {
    balances_are_right(30..60);
}
#[test]
fn balances_are_right_whatever_happens_3() {
    balances_are_right(60..90);
}
#[test]
fn balances_are_right_whatever_happens_4() {
    balances_are_right(90..120);
}

fn balances_are_right(seeds: std::ops::Range<u64>) {
    let mut expenses_checked = 0;
    for seed in seeds {
        let mut dice = Dice(seed * 7919 + 1);
        let mut engine = SplitwiseService::in_memory(None).expect("engine");
        let mut members = vec!["u_self".to_string()];
        for i in 0..dice.between(1, 6) {
            members.push(text(&call(&mut engine, "add_friend", json!({ "name": format!("Friend {i}") }))["id"]));
        }
        let group = text(&call(&mut engine, "create_group", json!({
            "name": "Trip", "group_type": "trip", "member_ids": members, "simplify_debts": dice.below(2) == 0
        }))["id"]);
        let mut entries: Vec<Entry> = Vec::new();
        for step in 0..40 {
            let currency = ["INR", "INR", "JPY", "KWD"][dice.below(4) as usize];
            let month = format!("2026-{:02}", dice.between(1, 12));
            let date = format!("{month}-{:02}", dice.between(1, 28));
            let old = (!entries.is_empty()).then(|| dice.below(entries.len() as i64) as usize);
            match (dice.below(10), old) {
                (0, Some(at)) if entries[at].id.starts_with("exp") => {
                    let cmd = if entries[at].deleted { "restore_expense" } else { "delete_expense" };
                    call(&mut engine, cmd, json!({ "id": entries[at].id }));
                    entries[at].deleted = !entries[at].deleted;
                }
                (1, Some(at)) if !entries[at].id.starts_with("exp") && !entries[at].deleted => {
                    call(&mut engine, "delete_settlement", json!({ "id": entries[at].id }));
                    entries[at].deleted = true;
                }
                (2, _) => {
                    let from = dice.below(members.len() as i64) as usize;
                    let to = (from + dice.between(1, members.len() as i64 - 1) as usize) % members.len();
                    let amount = dice.between(1, 900_000);
                    let paid = call(&mut engine, "record_settlement", json!({
                        "group_id": group, "from_user_id": members[from], "to_user_id": members[to], "amount_minor": amount,
                        "currency": currency, "payment_method": "upi", "date": date
                    }));
                    let moves = vec![(members[from].clone(), amount), (members[to].clone(), -amount)];
                    entries.push(Entry { id: text(&paid["id"]), currency: currency.to_string(), month, moves, deleted: false });
                }
                (choice, old) => {
                    let fair = random_split(&mut dice, &members);
                    let who = dice.some_of(&members);
                    let payers: Vec<(String, i64)> = who.iter().cloned().zip(dice.cut(fair.total, who.len()))
                        .filter(|(_, paid)| *paid > 0).collect();
                    let mut request = json!({
                        "group_id": group, "description": format!("Expense {step}"), "total_minor": fair.total, "currency": currency,
                        "category": "dining", "date": date, "split_input": fair.split,
                        "payers": payers.iter().map(|(id, paid)| json!({ "user_id": id, "paid_minor": paid })).collect::<Vec<_>>()
                    });
                    // Sometimes this changes an expense that is already there instead.
                    let changed = old.filter(|at| choice == 3 && entries[*at].id.starts_with("exp") && !entries[*at].deleted);
                    let saved = if let Some(at) = changed {
                        request["id"] = json!(entries[at].id);
                        call(&mut engine, "update_expense", request)
                    } else {
                        call(&mut engine, "add_expense", request)
                    };
                    let shares: Vec<(String, i64)> = saved["shares"].as_array().expect("shares").iter()
                        .map(|s| (text(&s["user_id"]), s["owed_minor"].as_i64().expect("owed"))).collect();
                    assert_eq!(shares.iter().map(|s| s.1).sum::<i64>(), fair.total, "shares add up to the total: {saved}");
                    for (id, share) in &shares {
                        let ideal = fair.each.get(id).copied().unwrap_or(0.0);
                        assert!(*share >= 0 && (*share as f64 - ideal).abs() <= fair.slack + 1e-6, "{id}: {share}, fair is {ideal}: {saved}");
                    }
                    for (id, ideal) in &fair.each {
                        assert!(*ideal <= fair.slack || shares.iter().any(|s| s.0 == *id), "{id} is missing: {saved}");
                    }
                    let moves = payers.into_iter().chain(shares.into_iter().map(|(id, share)| (id, -share))).collect();
                    let entry = Entry { id: text(&saved["id"]), currency: currency.to_string(), month, moves, deleted: false };
                    match changed {
                        Some(at) => entries[at] = entry,
                        None => entries.push(entry),
                    }
                    expenses_checked += 1;
                }
            }
            if step % 8 == 7 {
                check(&mut engine, &group, &entries);
            }
        }

        // Nothing changes when the data is saved and opened again, or restored from a backup.
        let mut reopened = SplitwiseService::in_memory(Some(&engine.state_json().expect("state"))).expect("reopened");
        check(&mut reopened, &group, &entries);
        let backup = call(&mut engine, "export_backup_json", Value::Null);
        let mut restored = SplitwiseService::in_memory(None).expect("engine");
        call(&mut restored, "import_backup_json", json!({ "json_content": backup["content"] }));
        check(&mut restored, &group, &entries);

        // Once every suggested payment is made, nobody owes anything.
        for debt in call(&mut engine, "get_group_detail", json!({ "id": group }))["active_debts"].as_array().expect("debts") {
            call(&mut engine, "record_settlement", json!({
                "group_id": group, "from_user_id": debt["from_user_id"], "to_user_id": debt["to_user_id"],
                "amount_minor": debt["amount_minor"], "currency": debt["currency"], "payment_method": "cash", "date": "2026-12-27"
            }));
        }
        let settled = call(&mut engine, "get_group_detail", json!({ "id": group }));
        assert_eq!(engine_nets(&settled), Nets::new(), "after settling up");
    }
    println!("{expenses_checked} expenses");
    assert!(expenses_checked > 800, "{expenses_checked}");
}

/// Keeps the newest version of each record, as `firestore.rules` does.
#[derive(Default)]
struct Server { clock: i64, records: BTreeMap<String, (i64, Value)> }

impl Server {
    /// One exchange. True when something moved in either direction.
    fn sync(&mut self, phone: &mut SplitwiseService, group: &str) -> bool {
        let mut stored = Vec::new();
        let changes = call(phone, "shared_changes", json!({ "group_id": group }));
        for record in changes.as_array().expect("changes") {
            let id = text(&record["id"]);
            if self.records.get(&id).is_none_or(|(_, old)| old["version"].as_i64() < record["version"].as_i64()) {
                self.clock += 1;
                self.records.insert(id, (self.clock, record.clone()));
                stored.push(json!({ "id": record["id"], "version": record["version"] }));
            }
        }
        call(phone, "mark_shared_pushed", json!({ "group_id": group, "records": stored }));
        let cursor = call(phone, "list_shared_groups", Value::Null)[0]["cursor_ms"].as_i64().expect("cursor");
        let fresh: Vec<&Value> = self.records.values().filter(|(at, _)| *at > cursor).map(|(_, record)| record).collect();
        let applied = call(phone, "apply_shared_records", json!({ "group_id": group, "records": fresh, "cursor_ms": self.clock }));
        !stored.is_empty() || applied["changed"] == true
    }
}

/// The group as one phone sees it, with everybody under the name they have online.
fn seen_by(phone: &mut SplitwiseService, group: &str) -> (Nets, BTreeMap<String, Value>) {
    let me = text(&call(phone, "list_shared_groups", Value::Null)[0]["self_member_id"]);
    let online = |value: &Value| if value == "u_self" { me.clone() } else { text(value) };
    let detail = call(phone, "get_group_detail", json!({ "id": group }));
    let nets: Nets = engine_nets(&detail).into_iter().map(|((id, currency), net)| ((online(&json!(id)), currency), net)).collect();
    assert_clears(&detail["active_debts"], &engine_nets(&detail), "debts");
    let mut expenses = BTreeMap::new();
    let mut again = Nets::new();
    for expense in detail["expenses"].as_array().expect("expenses") {
        let part = |list: &str, amount: &str| -> BTreeMap<String, i64> {
            expense[list].as_array().expect("list").iter()
                .map(|entry| (online(&entry["user_id"]), entry[amount].as_i64().expect("amount"))).filter(|(_, a)| *a != 0).collect()
        };
        let (paid, owed) = (part("payers", "paid_minor"), part("shares", "owed_minor"));
        let currency = text(&expense["currency"]);
        assert_eq!(expense["total_minor"], paid.values().sum::<i64>());
        assert_eq!(expense["total_minor"], owed.values().sum::<i64>());
        for (id, amount) in &paid {
            *again.entry((id.clone(), currency.clone())).or_insert(0) += amount;
        }
        for (id, amount) in &owed {
            *again.entry((id.clone(), currency.clone())).or_insert(0) -= amount;
        }
        expenses.insert(text(&expense["id"]), json!([expense["description"], expense["total_minor"], currency, paid, owed]));
    }
    for paid in detail["settlements"].as_array().expect("settlements") {
        let (currency, amount) = (text(&paid["currency"]), paid["amount_minor"].as_i64().expect("amount"));
        *again.entry((online(&paid["from_user_id"]), currency.clone())).or_insert(0) += amount;
        *again.entry((online(&paid["to_user_id"]), currency.clone())).or_insert(0) -= amount;
        expenses.insert(text(&paid["id"]), json!([amount, currency, online(&paid["from_user_id"]), online(&paid["to_user_id"])]));
    }
    again.retain(|_, net| *net != 0);
    assert_eq!(nets, again, "balances match the expenses on this phone");
    (nets, expenses)
}

/// Three phones change the same group, mostly without a connection, and have to end up the same.
#[test]
fn phones_agree_after_working_offline() {
    let mut clashes = 0;
    for seed in 0..40 {
        let mut dice = Dice(seed * 104_729 + 3);
        let mut asha = SplitwiseService::in_memory(None).expect("engine");
        call(&mut asha, "update_profile", json!({ "name": "Asha" }));
        let others: Vec<String> = ["Rahul", "Zoe"].iter()
            .map(|name| text(&call(&mut asha, "add_friend", json!({ "name": name }))["id"])).collect();
        let group = text(&call(&mut asha, "create_group", json!({
            "name": "Goa", "group_type": "trip", "member_ids": ["u_self", others[0], others[1]]
        }))["id"]);
        let code = text(&call(&mut asha, "share_group", json!({ "group_id": group }))["code"]);
        let mut server = Server::default();
        server.sync(&mut asha, &group);
        let mut phones = vec![asha];
        for member in &others {
            let mut phone = SplitwiseService::in_memory(None).expect("engine");
            let records: Vec<&Value> = server.records.values().map(|(_, record)| record).collect();
            call(&mut phone, "join_shared_group", json!({
                "code": code, "records": records, "cursor_ms": server.clock, "member_id": member
            }));
            server.sync(&mut phone, &group);
            phones.push(phone);
        }

        for step in 0..60 {
            let phone = &mut phones[dice.below(3) as usize];
            if dice.below(4) == 0 {
                server.sync(phone, &group);
                continue;
            }
            let detail = call(phone, "get_group_detail", json!({ "id": group }));
            let members: Vec<String> = detail["members"].as_array().expect("members").iter().map(|m| text(&m["id"])).collect();
            let all = call(phone, "list_expenses", json!({ "group_id": group, "include_deleted": true }));
            let all = all.as_array().expect("expenses");
            let old = (!all.is_empty()).then(|| all[dice.below(all.len() as i64) as usize].clone());
            match (dice.below(8), old) {
                (0, Some(old)) => {
                    let cmd = if old["is_deleted"] == true { "restore_expense" } else { "delete_expense" };
                    call(phone, cmd, json!({ "id": old["id"] }));
                }
                (1, _) => {
                    let from = dice.below(3) as usize;
                    let to = (from + dice.between(1, 2) as usize) % 3;
                    call(phone, "record_settlement", json!({
                        "group_id": group, "from_user_id": members[from], "to_user_id": members[to],
                        "amount_minor": dice.between(1, 90_000), "currency": "INR", "payment_method": "upi", "date": "2026-12-20"
                    }));
                }
                (choice, old) => {
                    let fair = random_split(&mut dice, &members);
                    let who = dice.some_of(&members);
                    let payers: Vec<Value> = who.iter().zip(dice.cut(fair.total, who.len())).filter(|(_, paid)| *paid > 0)
                        .map(|(id, paid)| json!({ "user_id": id, "paid_minor": paid })).collect();
                    let mut request = json!({
                        "group_id": group, "description": format!("Expense {step}"), "total_minor": fair.total, "currency": "INR",
                        "category": "dining", "date": "2026-12-20", "split_input": fair.split, "payers": payers
                    });
                    match old.filter(|old| choice < 5 && old["is_deleted"] != true) {
                        Some(old) => {
                            request["id"] = old["id"].clone();
                            call(phone, "update_expense", request);
                        }
                        None => {
                            call(phone, "add_expense", request);
                        }
                    }
                }
            }
            // The apps do this after every edit, connected or not. It is when the edit gets its version, so
            // two phones can now hold different versions of the same expense.
            let waiting = call(phone, "shared_changes", json!({ "group_id": group }));
            clashes += waiting.as_array().expect("changes").iter().filter(|record| {
                server.records.get(&text(&record["id"])).is_some_and(|(_, other)| other["version"].as_i64() > record["version"].as_i64())
            }).count();
        }
        let mut rounds = 0;
        while phones.iter_mut().map(|phone| server.sync(phone, &group)).collect::<Vec<_>>().contains(&true) {
            rounds += 1;
            assert!(rounds < 10, "seed {seed}: the phones never settle down");
        }
        let first = seen_by(&mut phones[0], &group);
        for phone in &mut phones[1..] {
            assert_eq!(seen_by(phone, &group), first, "seed {seed}");
        }
    }
    println!("{clashes} edits lost to a newer one");
    assert!(clashes > 10, "{clashes}");
}
