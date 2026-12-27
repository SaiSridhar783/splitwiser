//! One account on several devices, and several accounts on one device, against a pretend server.

use serde_json::{json, Value};
use splitwise_core_engine::{execute_in, SplitwiseService};
use std::collections::{BTreeMap, BTreeSet};

fn call(engine: &mut SplitwiseService, cmd: &str, payload: Value) -> Value {
    let request = if payload.is_null() { json!({ "cmd": cmd }) } else { json!({ "cmd": cmd, "payload": payload }) };
    let answer: Value = serde_json::from_str(&execute_in(engine, &request.to_string())).expect("json");
    assert_eq!(answer["ok"], true, "{request}\n{}", answer["error"]);
    answer["data"].clone()
}

fn list(value: Value) -> Vec<Value> {
    value.as_array().expect("list").clone()
}

fn text(value: &Value) -> String {
    value.as_str().expect("text").to_string()
}

#[derive(Default)]
struct Server {
    clock: i64,
    /// By group code, or by account for what is theirs alone.
    records: BTreeMap<String, BTreeMap<String, (i64, Value)>>,
    /// Which groups an account is in, and as whom.
    groups: BTreeMap<String, BTreeMap<String, String>>,
}

impl Server {
    fn signed_in(&mut self, account: &str) -> SplitwiseService {
        let mut device = SplitwiseService::in_memory(None).expect("engine");
        self.sign_in(&mut device, account);
        device
    }

    fn sign_in(&mut self, device: &mut SplitwiseService, account: &str) {
        call(device, "use_account", json!({ "account_id": account, "name": account, "email": format!("{account}@example.com") }));
        self.sync(device, account);
    }

    /// What the apps do, in the same order. True when anything moved.
    fn sync(&mut self, device: &mut SplitwiseService, account: &str) -> bool {
        let mut moved = false;
        for code in list(call(device, "list_groups_to_leave", Value::Null)) {
            self.groups.entry(account.to_string()).or_default().remove(&text(&code));
            call(device, "mark_group_left", json!({ "code": code }));
            moved = true;
        }
        // Groups that were added or removed on another device.
        let mine = self.groups.entry(account.to_string()).or_default().clone();
        for info in list(call(device, "list_shared_groups", Value::Null)) {
            if info["code"] != "personal" && info["online"] == true && !mine.contains_key(&text(&info["code"])) {
                call(device, "drop_shared_group", json!({ "group_id": info["group_id"] }));
                moved = true;
            }
        }
        let here: BTreeSet<String> = list(call(device, "list_shared_groups", Value::Null)).iter().map(|i| text(&i["code"])).collect();
        for (code, member) in mine.iter().filter(|(code, _)| !here.contains(*code)) {
            let records: Vec<&Value> = self.records[code].values().map(|(_, record)| record).collect();
            let joined = call(device, "join_shared_group", json!({
                "code": code, "records": records, "member_id": member, "cursor_ms": self.clock
            }));
            call(device, "mark_group_online", json!({ "group_id": joined["id"] }));
            moved = true;
        }
        self.pull(device, account, "personal");
        for group in list(call(device, "list_groups", json!({ "include_archived": true }))) {
            call(device, "share_group", json!({ "group_id": group["group"]["id"] }));
        }
        for info in list(call(device, "list_shared_groups", Value::Null)) {
            let (group, code) = (text(&info["group_id"]), text(&info["code"]));
            if info["online"] != true {
                self.groups.entry(account.to_string()).or_default().insert(code.clone(), text(&info["self_member_id"]));
                call(device, "mark_group_online", json!({ "group_id": group }));
            }
            let place = if code == "personal" { account.to_string() } else { code };
            let mut stored = Vec::new();
            for record in list(call(device, "shared_changes", json!({ "group_id": group }))) {
                let known = self.records.entry(place.clone()).or_default();
                if known.get(&text(&record["id"])).is_none_or(|(_, old)| old["version"].as_i64() < record["version"].as_i64()) {
                    self.clock += 1;
                    known.insert(text(&record["id"]), (self.clock, record.clone()));
                    stored.push(json!({ "id": record["id"], "version": record["version"] }));
                }
            }
            moved |= !stored.is_empty();
            call(device, "mark_shared_pushed", json!({ "group_id": group, "records": stored }));
            moved |= self.pull(device, account, &group);
        }
        moved
    }

    fn pull(&mut self, device: &mut SplitwiseService, account: &str, group: &str) -> bool {
        let info = list(call(device, "list_shared_groups", Value::Null)).into_iter().find(|i| i["group_id"] == group).expect("shared");
        let place = if group == "personal" { account.to_string() } else { text(&info["code"]) };
        let cursor = info["cursor_ms"].as_i64().expect("cursor");
        let fresh: Vec<&Value> =
            self.records.entry(place).or_default().values().filter(|(at, _)| *at > cursor).map(|(_, record)| record).collect();
        call(device, "apply_shared_records", json!({ "group_id": group, "records": fresh, "cursor_ms": self.clock }))["changed"] == true
    }

    fn settle(&mut self, devices: &mut [(&mut SplitwiseService, &str)]) {
        for round in 0.. {
            assert!(round < 10, "the devices never settle down");
            if !devices.iter_mut().map(|(device, account)| self.sync(device, account)).collect::<Vec<_>>().contains(&true) {
                return;
            }
        }
    }
}

fn friend(device: &mut SplitwiseService, name: &str) -> String {
    text(&call(device, "add_friend", json!({ "name": name }))["id"])
}

fn group(device: &mut SplitwiseService, name: &str, members: &[&str]) -> String {
    text(&call(device, "create_group", json!({ "name": name, "group_type": "trip", "member_ids": members }))["id"])
}

fn expense(group: Option<&str>, what: &str, total: i64, with: &str) -> Value {
    json!({
        "group_id": group, "description": what, "total_minor": total, "currency": "INR", "category": "dining", "date": "2026-12-20",
        "payers": [{ "user_id": "u_self", "paid_minor": total }],
        "split_input": { "mode": "equal", "participant_ids": ["u_self", with] }
    })
}

fn spend(device: &mut SplitwiseService, group: Option<&str>, what: &str, total: i64, with: &str) -> String {
    text(&call(device, "add_expense", expense(group, what, total, with))["id"])
}

/// Everything a person would notice, apart from the times things were saved.
fn looks_like(device: &mut SplitwiseService) -> Value {
    let boot = call(device, "get_bootstrap", Value::Null);
    let sorted = |mut all: Vec<Value>| {
        all.sort_by_key(|v| v.to_string());
        all
    };
    let expenses = sorted(list(call(device, "list_expenses", json!({ "include_deleted": true }))));
    json!({
        "me": boot["current_user"]["name"], "email": boot["current_user"]["email"], "upi": boot["current_user"]["upi_id"],
        "currency": boot["settings"]["default_currency"], "single": boot["settings"]["single_currency"], "rates": boot["fx_rates"]["rates"],
        "friends": sorted(list(boot["friends"].clone())),
        "groups": sorted(list(call(device, "list_groups", json!({ "include_archived": true }))).iter().map(|g| json!([
            g["group"]["name"], g["group"]["is_archived"], g["your_balances_by_currency"], g["total_spent_by_currency"], g["member_count"]
        ])).collect()),
        "expenses": expenses.iter().map(|e| json!([e["id"], e["description"], e["group_id"], e["shares"], e["is_deleted"]])).collect::<Vec<_>>(),
        "payments": sorted(list(call(device, "list_settlements", json!({})))),
        "bills": sorted(list(call(device, "list_recurring", Value::Null))),
        "budgets": sorted(list(call(device, "list_budgets", json!({ "month": "2026-12" })))),
    })
}

fn bill(group: Option<&str>, with: &str) -> Value {
    json!({
        "group_id": group, "description": "Rent", "total_minor": 90_000, "currency": "INR", "category": "rent",
        "payers": [{ "user_id": "u_self", "paid_minor": 90_000 }],
        "split_input": { "mode": "equal", "participant_ids": ["u_self", with] }, "frequency": "monthly", "start_date": "2026-12-01"
    })
}

/// Some of everything an account can hold.
fn filled(server: &mut Server) -> SplitwiseService {
    let mut phone = server.signed_in("asha");
    let rahul = friend(&mut phone, "Rahul");
    let goa = group(&mut phone, "Goa", &["u_self", &rahul]);
    let old = group(&mut phone, "Old flat", &["u_self"]);
    spend(&mut phone, Some(&goa), "Dinner", 80_000, &rahul);
    spend(&mut phone, None, "Taxi", 30_000, &rahul);
    call(&mut phone, "record_settlement", json!({
        "from_user_id": rahul, "to_user_id": "u_self", "amount_minor": 5_000, "currency": "INR", "payment_method": "upi", "date": "2026-12-21"
    }));
    call(&mut phone, "archive_group", json!({ "id": old, "archived": true }));
    call(&mut phone, "create_recurring", bill(Some(&goa), &rahul));
    call(&mut phone, "set_budget", json!({ "amount_minor": 500_000, "currency": "INR" }));
    call(&mut phone, "update_profile", json!({ "upi_id": "asha@bank" }));
    call(&mut phone, "update_settings", json!({ "default_currency": "EUR" }));
    call(&mut phone, "update_settings", json!({ "single_currency": true }));
    call(&mut phone, "set_exchange_rate", json!({ "currency": "INR", "worth": 0.0101 }));
    phone
}

#[test]
fn everything_is_there_after_signing_in_somewhere_else() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    let mut laptop = server.signed_in("asha");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));
    let activity = list(call(&mut laptop, "list_activity", json!({})));
    for what in ["You added \"Dinner\"", "You added \"Taxi\"", "Rahul paid you"] {
        assert!(activity.iter().any(|a| text(&a["summary"]).starts_with(what)), "{what} in {activity:?}");
    }
    assert_eq!(call(&mut laptop, "get_settings", Value::Null)["default_currency"], "EUR");
}

#[test]
fn opening_the_app_again_is_not_an_edit() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    for n in 1..40 {
        // Rates with as many digits as there can be.
        call(&mut phone, "set_exchange_rate", json!({ "currency": "INR", "worth": 0.01 + 1.0 / (7.0 * n as f64) }));
        server.settle(&mut [(&mut phone, "asha")]);
        phone = SplitwiseService::in_memory(Some(&phone.state_json().expect("state"))).expect("engine");
        assert_eq!(call(&mut phone, "shared_changes", json!({ "group_id": "personal" })), json!([]), "after {n} times");
    }
}

#[test]
fn signing_out_empties_the_device_and_signing_in_fills_it_again() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    call(&mut phone, "update_settings", json!({ "theme_mode": "dark" }));
    server.settle(&mut [(&mut phone, "asha")]);
    let before = looks_like(&mut phone);

    call(&mut phone, "sign_out", Value::Null);
    let empty = call(&mut phone, "get_bootstrap", Value::Null);
    assert_eq!((list(empty["friends"].clone()).len(), list(empty["groups"].clone()).len()), (0, 0));
    assert!(list(call(&mut phone, "list_expenses", json!({ "include_deleted": true }))).is_empty());
    assert!(!phone.state_json().expect("state").contains("Rahul"));
    assert_eq!(empty["settings"]["theme_mode"], "dark", "that is about the device, not the account");

    // Somebody else on the same phone gets their own things, and none of Asha's.
    server.sign_in(&mut phone, "zoe");
    assert!(list(call(&mut phone, "list_groups", json!({}))).is_empty());
    spend_with_new_friend(&mut phone);
    server.settle(&mut [(&mut phone, "zoe")]);
    call(&mut phone, "sign_out", Value::Null);

    server.sign_in(&mut phone, "asha");
    server.settle(&mut [(&mut phone, "asha")]);
    assert_eq!(looks_like(&mut phone), before);
}

fn spend_with_new_friend(device: &mut SplitwiseService) {
    let max = friend(device, "Max");
    spend(device, None, "Cinema", 40_000, &max);
}

#[test]
fn what_was_added_before_signing_in_comes_along() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    let mut laptop = SplitwiseService::in_memory(None).expect("engine");
    let sam = friend(&mut laptop, "Sam");
    let ski = group(&mut laptop, "Skiing", &["u_self", &sam]);
    spend(&mut laptop, Some(&ski), "Lift", 60_000, &sam);
    spend_with_new_friend(&mut laptop);
    server.sign_in(&mut laptop, "asha");
    server.settle(&mut [(&mut laptop, "asha"), (&mut phone, "asha")]);
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));
    let seen = looks_like(&mut phone).to_string();
    for what in ["Skiing", "Lift", "Cinema", "Goa", "Taxi", "asha@bank"] {
        assert!(seen.contains(what), "{what} is missing");
    }
}

#[test]
fn the_examples_are_not_saved_to_an_account_but_your_own_things_are() {
    let mut server = Server::default();
    let mut phone = SplitwiseService::in_memory(None).expect("engine");
    call(&mut phone, "load_sample_data", Value::Null);
    let sam = friend(&mut phone, "Sam");
    spend(&mut phone, None, "Cinema", 40_000, &sam);
    spend(&mut phone, None, "Lunch with Alex", 20_000, "u_alex");
    server.sign_in(&mut phone, "asha");
    server.settle(&mut [(&mut phone, "asha")]);
    let boot = call(&mut phone, "get_bootstrap", Value::Null);
    let mut friends: Vec<String> = list(boot["friends"].clone()).iter().map(|f| text(&f["user"]["name"])).collect();
    friends.sort();
    assert_eq!(friends, ["Alex Rivera", "Sam"], "Alex stays because of the lunch");
    assert!(list(boot["groups"].clone()).is_empty());
    assert_eq!(boot["current_user"]["name"], "asha");
    assert_eq!(boot["settings"]["default_currency"], "INR");
    let expenses = list(call(&mut phone, "list_expenses", json!({ "include_deleted": true })));
    assert_eq!(expenses.len(), 2);
    assert!(list(call(&mut phone, "list_recurring", Value::Null)).is_empty());
    assert!(list(call(&mut phone, "list_budgets", json!({ "month": "2026-12" }))).is_empty());
    assert!(list(call(&mut phone, "list_activity", json!({}))).iter().all(|a| !text(&a["summary"]).contains("Goa")));
}

#[test]
fn removals_reach_the_other_device() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    let mut laptop = server.signed_in("asha");
    let max = friend(&mut phone, "Max");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    assert!(looks_like(&mut laptop).to_string().contains("Max"));

    call(&mut phone, "remove_friend", json!({ "id": max }));
    let budget = list(call(&mut phone, "list_budgets", json!({ "month": "2026-12" })))[0]["budget"]["id"].clone();
    call(&mut phone, "delete_budget", json!({ "id": budget }));
    let goa = list(call(&mut phone, "list_groups", json!({})))[0].clone();
    let debt = list(call(&mut phone, "get_simplified_debts", json!({ "group_id": goa["group"]["id"] })))[0].clone();
    call(&mut phone, "record_settlement", json!({
        "group_id": goa["group"]["id"], "from_user_id": debt["from_user_id"], "to_user_id": debt["to_user_id"],
        "amount_minor": debt["amount_minor"], "currency": "INR", "payment_method": "upi", "date": "2026-12-22"
    }));
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);

    // Deleting the group takes it out of the account.
    call(&mut phone, "delete_group", json!({ "id": goa["group"]["id"] }));
    server.settle(&mut [(&mut laptop, "asha"), (&mut phone, "asha")]);
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));
    let seen = looks_like(&mut laptop);
    assert!(!seen.to_string().contains("Max") && !seen["groups"].to_string().contains("Goa"));
    assert_eq!(list(seen["bills"].clone()).len(), 1, "the bill outlives its group on both");
    assert!(list(seen["budgets"].clone()).is_empty());
}

#[test]
fn a_bill_that_comes_due_on_two_devices_is_one_expense() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    let mut laptop = server.signed_in("asha");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    for device in [&mut phone, &mut laptop] {
        call(device, "generate_due_recurring", json!({ "today_date": "2027-02-02" }));
    }
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    let rents = |device: &mut SplitwiseService| {
        list(call(device, "list_expenses", json!({ "include_deleted": true }))).iter().filter(|e| e["description"] == "Rent").count()
    };
    assert_eq!((rents(&mut phone), rents(&mut laptop)), (3, 3));
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));
}

#[test]
fn an_expense_can_move_to_another_group() {
    let mut server = Server::default();
    let mut asha = server.signed_in("asha");
    let rahul = friend(&mut asha, "Rahul");
    let goa = group(&mut asha, "Goa", &["u_self", &rahul]);
    let flat = group(&mut asha, "Flat", &["u_self", &rahul]);
    let dinner = spend(&mut asha, Some(&goa), "Dinner", 80_000, &rahul);
    server.settle(&mut [(&mut asha, "asha")]);
    // Rahul is in both groups.
    let codes: Vec<String> = server.groups["asha"].keys().cloned().collect();
    for code in codes {
        server.groups.entry("rahul".to_string()).or_default().insert(code, rahul.clone());
    }
    let mut other = server.signed_in("rahul");
    server.settle(&mut [(&mut asha, "asha"), (&mut other, "rahul")]);

    let mut request = expense(Some(&flat), "Dinner", 80_000, &rahul);
    request["id"] = json!(dinner);
    let moved = call(&mut asha, "update_expense", request);
    assert_ne!(moved["id"], json!(dinner));
    server.settle(&mut [(&mut asha, "asha"), (&mut other, "rahul")]);
    let owes = |device: &mut SplitwiseService, id: &str| {
        let detail = call(device, "get_group_detail", json!({ "id": id }));
        list(detail["member_balances"].clone()).iter().filter(|b| b["user_id"] == "u_self").map(|b| b["net_minor"].as_i64().expect("net")).sum::<i64>()
    };
    assert_eq!((owes(&mut asha, &goa), owes(&mut asha, &flat)), (0, 40_000));
    assert_eq!((owes(&mut other, &goa), owes(&mut other, &flat)), (0, -40_000));
}

#[test]
fn coming_back_to_a_deleted_group_does_not_lose_or_double_anything() {
    let mut server = Server::default();
    let mut phone = server.signed_in("asha");
    let rahul = friend(&mut phone, "Rahul");
    let goa = group(&mut phone, "Goa", &["u_self", &rahul]);
    spend(&mut phone, Some(&goa), "Dinner", 80_000, &rahul);
    call(&mut phone, "record_settlement", json!({
        "group_id": goa, "from_user_id": rahul, "to_user_id": "u_self",
        "amount_minor": 40_000, "currency": "INR", "payment_method": "upi", "date": "2026-12-22"
    }));
    server.settle(&mut [(&mut phone, "asha")]);
    let mut laptop = server.signed_in("asha");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    let (code, me) = server.groups["asha"].iter().next().map(|(code, me)| (code.clone(), me.clone())).expect("a group");

    call(&mut phone, "delete_group", json!({ "id": goa }));
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    assert!(list(call(&mut laptop, "list_groups", json!({}))).is_empty());
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));

    // Somebody sends them the link again, and there is something new in the group.
    server.groups.get_mut("asha").expect("asha").insert(code, me);
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha")]);
    let mut tablet = server.signed_in("asha");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha"), (&mut tablet, "asha")]);
    for device in [&mut phone, &mut laptop, &mut tablet] {
        let detail = call(device, "get_group_detail", json!({ "id": goa }));
        assert_eq!((list(detail["expenses"].clone()).len(), list(detail["settlements"].clone()).len()), (1, 1));
        assert_eq!(list(call(device, "list_expenses", json!({ "include_deleted": true }))).len(), 1);
        assert_eq!(list(call(device, "list_settlements", json!({}))).len(), 1);
    }
}

#[test]
fn a_backup_goes_to_whoever_signs_in_next() {
    let mut server = Server::default();
    let mut phone = filled(&mut server);
    server.settle(&mut [(&mut phone, "asha")]);
    let backup = call(&mut phone, "export_backup_json", Value::Null)["content"].clone();
    let mut other = SplitwiseService::in_memory(None).expect("engine");
    call(&mut other, "import_backup_json", json!({ "json_content": backup }));
    server.sign_in(&mut other, "zoe");
    server.settle(&mut [(&mut other, "zoe"), (&mut phone, "asha")]);
    let seen = looks_like(&mut other).to_string();
    assert!(seen.contains("Taxi") && !seen.contains("Goa"), "her own things, but not a group she is not in");

    // And back into the account it came from, nothing is there twice.
    let before = looks_like(&mut phone);
    let mut again = SplitwiseService::in_memory(None).expect("engine");
    call(&mut again, "import_backup_json", json!({ "json_content": backup }));
    server.sign_in(&mut again, "asha");
    server.settle(&mut [(&mut again, "asha"), (&mut phone, "asha")]);
    assert_eq!(looks_like(&mut again), before);
    assert_eq!(looks_like(&mut phone), before);
}

/// Two devices of one account and a friend, all working offline and syncing now and then.
#[test]
fn devices_agree_after_working_offline() {
    let mut server = Server::default();
    let mut phone = server.signed_in("asha");
    let mut laptop = server.signed_in("asha");
    let rahul = friend(&mut phone, "Rahul");
    let goa = group(&mut phone, "Goa", &["u_self", &rahul]);
    server.settle(&mut [(&mut phone, "asha")]);
    let code = server.groups["asha"].keys().next().expect("code").clone();
    server.groups.entry("rahul".to_string()).or_default().insert(code, rahul.clone());
    let mut other = server.signed_in("rahul");
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha"), (&mut other, "rahul")]);

    let mut dice: u64 = 42;
    let mut roll = |sides: u64| {
        dice = dice.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        (dice >> 33) % sides
    };
    for step in 0..250 {
        let who = roll(3);
        let (device, account) = match who {
            0 => (&mut phone, "asha"),
            1 => (&mut laptop, "asha"),
            _ => (&mut other, "rahul"),
        };
        let with = list(call(device, "get_group_detail", json!({ "id": goa }))["members"].clone()).iter()
            .map(|m| text(&m["id"])).find(|id| id != "u_self").expect("the other one");
        let all = list(call(device, "list_expenses", json!({ "include_deleted": true })));
        match roll(7) {
            0 => {
                server.sync(device, account);
            }
            1 | 2 if !all.is_empty() => {
                let old = &all[roll(all.len() as u64) as usize];
                let cmd = if old["is_deleted"] == true { "restore_expense" } else { "delete_expense" };
                call(device, cmd, json!({ "id": old["id"] }));
            }
            3 if all.iter().any(|e| e["is_deleted"] == false) => {
                let old = all.iter().find(|e| e["is_deleted"] == false).expect("one");
                // Every so often it moves between the group and "no group" as well.
                let to = if roll(4) == 0 { None } else { old["group_id"].as_str() };
                let mut request = expense(to, "Changed", 1_000 + step, &with);
                request["id"] = old["id"].clone();
                call(device, "update_expense", request);
            }
            choice => {
                spend(device, (choice > 4).then_some(goa.as_str()), &format!("Expense {step}"), 10_001 + step, &with);
            }
        }
    }
    server.settle(&mut [(&mut phone, "asha"), (&mut laptop, "asha"), (&mut other, "rahul")]);
    assert_eq!(looks_like(&mut laptop), looks_like(&mut phone));
    let nets = |device: &mut SplitwiseService| list(call(device, "list_groups", json!({})))[0]["your_converted_net_minor"].as_i64().expect("net");
    assert_eq!(nets(&mut phone), -nets(&mut other));
}
