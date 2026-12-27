//! Two or three phones and a pretend server, all through the public JSON commands.

use serde_json::{json, Value};
use splitwise_core_engine::execute_json;
use std::cell::RefCell;
use std::collections::BTreeMap;
use std::path::PathBuf;

struct Phone(PathBuf);

impl Phone {
    fn new() -> Self {
        let dir = std::env::temp_dir().join(format!("sw_share_{}", uuid::Uuid::new_v4().simple()));
        std::fs::create_dir_all(&dir).expect("temp dir");
        Phone(dir)
    }
    fn named(name: &str) -> Self {
        let phone = Self::new();
        phone.ok("update_profile", json!({ "name": name }));
        phone
    }
    fn call(&self, cmd: &str, payload: Value) -> Value {
        // Commands without arguments take no payload at all.
        let request = if payload == json!({}) { json!({ "cmd": cmd }) } else { json!({ "cmd": cmd, "payload": payload }) }.to_string();
        serde_json::from_str(&execute_json(self.0.to_str().expect("path"), &request)).expect("json")
    }
    fn ok(&self, cmd: &str, payload: Value) -> Value {
        let res = self.call(cmd, payload);
        assert_eq!(res["ok"], true, "{cmd}: {}", res["error"]);
        res["data"].clone()
    }
    fn state(&self) -> Value {
        serde_json::from_str(&std::fs::read_to_string(self.0.join("splitwise_state.json")).expect("state")).expect("json")
    }
    fn friend(&self, name: &str) -> String {
        self.ok("add_friend", json!({ "name": name }))["id"].as_str().expect("id").to_string()
    }
    fn group(&self, name: &str, members: &[&str]) -> String {
        self.ok("create_group", json!({ "name": name, "group_type": "trip", "member_ids": members, "default_currency": "INR" }))["id"]
            .as_str().expect("id").to_string()
    }
    fn spend(&self, group: &str, what: &str, total: i64, payer: &str, among: &[&str]) -> String {
        self.ok("add_expense", expense(group, what, total, payer, among))["id"].as_str().expect("id").to_string()
    }
    fn expenses(&self, group: &str) -> Vec<Value> {
        self.ok("list_expenses", json!({ "group_id": group, "include_deleted": true })).as_array().expect("list").clone()
    }
    /// Your own balance in the group.
    fn balance(&self, group: &str) -> i64 {
        self.ok("get_group_detail", json!({ "id": group }))["member_balances"].as_array().expect("balances").iter()
            .filter(|b| b["user_id"] == "u_self").map(|b| b["net_minor"].as_i64().expect("net")).sum()
    }
    fn member_names(&self, group: &str) -> Vec<String> {
        let mut names: Vec<String> = self.ok("get_group_detail", json!({ "id": group }))["members"].as_array().expect("members")
            .iter().map(|m| m["name"].as_str().expect("name").to_string()).collect();
        names.sort();
        names
    }
}

impl Drop for Phone {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

fn expense(group: &str, what: &str, total: i64, payer: &str, among: &[&str]) -> Value {
    json!({
        "group_id": group, "description": what, "total_minor": total, "currency": "INR", "category": "dining",
        "date": "2026-12-20", "payers": [{ "user_id": payer, "paid_minor": total }],
        "split_input": { "mode": "equal", "participant_ids": among }
    })
}

/// Keeps the newest version of each record and stamps arrivals, like the real one.
#[derive(Default)]
struct Server(RefCell<(i64, BTreeMap<String, (i64, Value)>)>);

impl Server {
    fn put(&self, record: Value) -> bool {
        let mut inner = self.0.borrow_mut();
        let id = record["id"].as_str().expect("id").to_string();
        if inner.1.get(&id).is_some_and(|(_, old)| old["version"].as_i64() >= record["version"].as_i64()) {
            return false;
        }
        inner.0 += 1;
        let at = inner.0;
        inner.1.insert(id, (at, record));
        true
    }
    fn all(&self) -> (Vec<Value>, i64) {
        let inner = self.0.borrow();
        (inner.1.values().map(|(_, r)| r.clone()).collect(), inner.0)
    }
    fn push(&self, phone: &Phone, group: &str) -> usize {
        let changes = phone.ok("shared_changes", json!({ "group_id": group }));
        let stored: Vec<Value> = changes.as_array().expect("changes").iter().filter(|r| self.put((*r).clone()))
            .map(|r| json!({ "id": r["id"], "version": r["version"] })).collect();
        phone.ok("mark_shared_pushed", json!({ "group_id": group, "records": stored }));
        stored.len()
    }
    fn pull(&self, phone: &Phone, group: &str) -> bool {
        let cursor = phone.ok("list_shared_groups", json!({})).as_array().expect("shared").iter()
            .find(|s| s["group_id"] == group).expect("shared")["cursor_ms"].as_i64().expect("cursor");
        let inner = self.0.borrow();
        let fresh: Vec<Value> = inner.1.values().filter(|(at, _)| *at > cursor).map(|(_, r)| r.clone()).collect();
        phone.ok("apply_shared_records", json!({ "group_id": group, "records": fresh, "cursor_ms": inner.0 }))["changed"] == true
    }
    fn sync(&self, phones: &[&Phone], group: &str) {
        for _ in 0..2 {
            for phone in phones {
                self.push(phone, group);
                self.pull(phone, group);
            }
        }
        for phone in phones {
            assert_eq!(self.push(phone, group), 0, "phones keep sending each other the same thing");
            assert!(!self.pull(phone, group));
        }
    }
    fn join(&self, phone: &Phone, code: &str, who: Value) -> Value {
        let (records, cursor) = self.all();
        let mut payload = json!({ "code": code, "records": records, "cursor_ms": cursor });
        payload.as_object_mut().expect("object").extend(who.as_object().expect("object").clone());
        phone.call("join_shared_group", payload)
    }
}

struct Trip { asha: Phone, rahul: Phone, server: Server, group: String, rahul_id: String, code: String }

/// Asha shares a group with an expense in it, and Rahul joins as the Rahul she had added.
fn trip() -> Trip {
    let asha = Phone::named("Asha");
    let rahul_id = asha.friend("Rahul");
    let group = asha.group("Goa", &["u_self", &rahul_id]);
    asha.spend(&group, "Dinner", 100_000, "u_self", &["u_self", &rahul_id]);
    let code = asha.ok("share_group", json!({ "group_id": group }))["code"].as_str().expect("code").to_string();
    let server = Server::default();
    server.push(&asha, &group);
    let rahul = Phone::new();
    let joined = server.join(&rahul, &code, json!({ "member_id": rahul_id }));
    assert_eq!(joined["ok"], true, "{}", joined["error"]);
    server.sync(&[&rahul, &asha], &group);
    Trip { asha, rahul, server, group, rahul_id, code }
}

#[test]
fn both_phones_see_the_same_group_from_their_own_side() {
    let t = trip();
    assert_eq!(t.asha.balance(&t.group), 50_000);
    assert_eq!(t.rahul.balance(&t.group), -50_000);
    for phone in [&t.asha, &t.rahul] {
        assert_eq!(phone.ok("list_shared_groups", json!({}))[0]["joined_count"], 2);
    }
    // Rahul had no name on his phone, so he takes the one Asha gave him.
    assert_eq!(t.rahul.member_names(&t.group), ["Asha", "Rahul"]);
    assert_eq!(t.rahul.expenses(&t.group)[0]["description"], "Dinner");
    assert!(t.rahul.expenses(&t.group)[0]["payers"][0]["user_id"] != "u_self");
}

#[test]
fn edits_deletions_and_payments_travel_both_ways() {
    let t = trip();
    let asha_id = t.rahul.expenses(&t.group)[0]["payers"][0]["user_id"].as_str().expect("id").to_string();
    let taxi = t.rahul.spend(&t.group, "Taxi", 60_000, "u_self", &["u_self", &asha_id]);
    t.server.sync(&[&t.rahul, &t.asha], &t.group);
    assert_eq!(t.asha.balance(&t.group), 20_000);
    assert_eq!(t.rahul.balance(&t.group), -20_000);

    t.rahul.ok("record_settlement", json!({
        "group_id": t.group, "from_user_id": "u_self", "to_user_id": asha_id, "amount_minor": 20_000,
        "currency": "INR", "payment_method": "upi", "date": "2026-12-21"
    }));
    t.asha.ok("add_comment", json!({ "expense_id": taxi, "body": "thanks!" }));
    t.server.sync(&[&t.asha, &t.rahul], &t.group);
    assert_eq!((t.asha.balance(&t.group), t.rahul.balance(&t.group)), (0, 0));
    let comments = t.rahul.ok("get_expense", json!({ "id": taxi }))["comments"].clone();
    assert_eq!(comments[0]["author_id"], asha_id.as_str());

    t.asha.ok("delete_expense", json!({ "id": taxi }));
    t.server.sync(&[&t.asha, &t.rahul], &t.group);
    assert_eq!(t.asha.balance(&t.group), 30_000 + 20_000 - 20_000 + 0);
    assert_eq!(t.rahul.balance(&t.group), -t.asha.balance(&t.group));

    let feed = t.rahul.ok("list_activity", json!({ "limit": 50 }));
    let lines: Vec<&str> = feed.as_array().expect("feed").iter().map(|a| a["summary"].as_str().expect("summary")).collect();
    assert!(lines.contains(&"Asha deleted \"Taxi\" (₹600.00)"), "{lines:?}");
}

#[test]
fn when_both_edit_offline_the_later_edit_wins_everywhere() {
    let t = trip();
    let id = t.asha.expenses(&t.group)[0]["id"].as_str().expect("id").to_string();
    let edit = |phone: &Phone, what: &str| {
        let friend = phone.ok("list_friends", json!({}))[0]["user"]["id"].as_str().expect("id").to_string();
        let mut new = expense(&t.group, what, 100_000, "u_self", &["u_self", &friend]);
        new["id"] = json!(id);
        phone.ok("update_expense", new);
        phone.ok("shared_changes", json!({ "group_id": t.group })); // noticed now, sent later
        std::thread::sleep(std::time::Duration::from_millis(5));
    };
    edit(&t.asha, "Dinner at the shack");
    edit(&t.rahul, "Seafood dinner");
    // The older edit reaches the server last and must not win because of that.
    t.server.push(&t.rahul, &t.group);
    assert_eq!(t.server.push(&t.asha, &t.group), 0);
    t.server.sync(&[&t.asha, &t.rahul], &t.group);
    for phone in [&t.asha, &t.rahul] {
        assert_eq!(phone.expenses(&t.group)[0]["description"], "Seafood dinner");
    }
}

#[test]
fn someone_new_can_join_and_people_can_be_removed() {
    let t = trip();
    let sana = Phone::new();
    let nameless = t.server.join(&sana, &t.code, json!({}));
    assert_eq!(nameless["error"]["code"], "invalid_input");
    assert_eq!(t.server.join(&sana, &t.code, json!({ "your_name": "Sana" }))["ok"], true);
    t.server.sync(&[&sana, &t.asha, &t.rahul], &t.group);
    for phone in [&t.asha, &t.rahul, &sana] {
        assert_eq!(phone.member_names(&t.group), ["Asha", "Rahul", "Sana"]);
    }
    assert_eq!(t.server.join(&sana, &t.code, json!({}))["error"]["code"], "conflict");
    let members = t.asha.ok("get_group_detail", json!({ "id": t.group }))["members"].clone();
    let colours: std::collections::BTreeSet<&str> =
        members.as_array().expect("members").iter().map(|m| m["avatar_color"].as_str().expect("colour")).collect();
    assert_eq!(colours.len(), 3, "everyone needs their own colour: {members}");

    let sana_id = t.asha.ok("list_friends", json!({})).as_array().expect("friends").iter()
        .find(|f| f["user"]["name"] == "Sana").expect("Sana")["user"]["id"].clone();
    t.asha.ok("remove_group_member", json!({ "group_id": t.group, "user_id": sana_id }));
    t.server.sync(&[&t.asha, &t.rahul], &t.group);
    assert_eq!(t.rahul.member_names(&t.group), ["Asha", "Rahul"]);
}

#[test]
fn the_same_friend_is_not_duplicated_across_groups() {
    let t = trip();
    // Rahul shares a group of his own with the Asha he already knows.
    let asha_id = t.rahul.ok("list_friends", json!({}))[0]["user"]["id"].as_str().expect("id").to_string();
    let flat = t.rahul.group("Flat", &["u_self", &asha_id]);
    let code = t.rahul.ok("share_group", json!({ "group_id": flat }))["code"].as_str().expect("code").to_string();
    let server = Server::default();
    server.push(&t.rahul, &flat);
    let preview = t.asha.ok("preview_shared_group", json!({ "records": server.all().0 }));
    assert_eq!(preview["suggested_member_id"], asha_id.as_str());
    assert_eq!(server.join(&t.asha, &code, json!({ "member_id": asha_id }))["ok"], true);
    server.sync(&[&t.asha, &t.rahul], &flat);
    assert_eq!(t.asha.ok("list_friends", json!({})).as_array().expect("friends").len(), 1);
    assert_eq!(t.asha.member_names(&flat), ["Asha", "Rahul"]);
}

#[test]
fn private_details_stay_on_the_phone() {
    let asha = Phone::named("Asha");
    asha.ok("update_profile", json!({ "email": "asha@example.com", "phone": "+91-5550100", "upi_id": "asha@upi" }));
    let rahul = asha.ok("add_friend", json!({ "name": "Rahul", "email": "rahul@example.com" }))["id"].as_str().expect("id").to_string();
    let group = asha.group("Goa", &["u_self", &rahul]);
    let mut dinner = expense(&group, "Dinner", 1_000, "u_self", &["u_self", &rahul]);
    dinner["receipt_uri"] = json!("receipts/private.jpg");
    asha.ok("add_expense", dinner);
    let other = asha.group("Secret", &["u_self", &rahul]);
    asha.spend(&other, "Surprise", 1_000, "u_self", &["u_self", &rahul]);
    asha.ok("share_group", json!({ "group_id": group }));
    let sent = asha.ok("shared_changes", json!({ "group_id": group })).to_string();
    for hidden in ["example.com", "5550100", "private.jpg", "Surprise", "Secret", "u_self"] {
        assert!(!sent.contains(hidden), "sent {hidden}");
    }
    assert!(sent.contains("asha@upi"), "needed so that others can pay");
}

#[test]
fn bad_records_are_ignored_and_cannot_touch_other_data() {
    let t = trip();
    let private = t.asha.spend(&t.asha.group("Private", &["u_self", &t.rahul_id]), "Gift", 5_000, "u_self", &["u_self", &t.rahul_id]);
    let before = t.asha.balance(&t.group);
    let good = t.asha.expenses(&t.group)[0].clone();
    let send = |id: &str, kind: &str, body: Value| {
        t.server.put(json!({ "id": id, "kind": kind, "version": 9_999_999_999_999_i64, "by": t.rahul_id, "body": body.to_string() }));
    };
    let with = |changes: Value| {
        let mut e = good.clone();
        for who in ["payers", "shares"] {
            for row in e[who].as_array_mut().expect("rows") { row["user_id"] = json!(t.rahul_id); }
            e[who].as_array_mut().expect("rows").truncate(1);
        }
        e["shares"][0]["owed_minor"] = e["total_minor"].clone();
        e["created_by"] = json!(t.rahul_id);
        e.as_object_mut().expect("object").extend(changes.as_object().expect("object").clone());
        e
    };
    send(&private, "expense", with(json!({ "id": private, "description": "hijacked" })));
    send("exp_bad_sum", "expense", with(json!({ "id": "exp_bad_sum", "total_minor": 1 })));
    send("exp_bad_date", "expense", with(json!({ "id": "exp_bad_date", "date": "someday" })));
    send("exp_other_id", "expense", with(json!({ "id": "exp_not_the_same" })));
    send("exp_not_json", "expense", json!("nonsense"));
    send("member:u_self", "member", json!({ "id": "u_self", "name": "Mallory", "avatar_color": "#000000" }));
    send("exp_ok", "expense", with(json!({ "id": "exp_ok", "description": "Still arrives" })));
    t.server.pull(&t.asha, &t.group);

    assert_eq!(t.asha.balance(&t.group), before);
    assert_eq!(t.asha.ok("get_expense", json!({ "id": private }))["description"], "Gift");
    let names: Vec<String> = t.asha.expenses(&t.group).iter().map(|e| e["description"].as_str().expect("text").to_string()).collect();
    assert_eq!(names.len(), 2, "{names:?}");
    assert!(names.contains(&"Still arrives".to_string()));
    assert!(!t.asha.state().to_string().contains("Mallory"));
}

#[test]
fn only_the_bad_records_of_a_large_group_are_left_out() {
    let t = trip();
    let good = t.server.all().0.into_iter().find(|r| r["kind"] == "expense").expect("an expense");
    let id = good["id"].as_str().expect("id").to_string();
    let bad = [0, 7, 8, 30, 59];
    let records: Vec<Value> = (0..60).map(|i| {
        let new = format!("exp_{i:03}");
        let body = if bad.contains(&i) { "{}".to_string() } else { good["body"].as_str().expect("body").replace(&id, &new) };
        json!({ "id": new, "kind": "expense", "version": good["version"], "by": good["by"], "body": body })
    }).collect();
    let before = t.rahul.expenses(&t.group).len();
    t.rahul.ok("apply_shared_records", json!({ "group_id": t.group, "records": records, "cursor_ms": 1_000 }));

    let expenses = t.rahul.expenses(&t.group);
    assert_eq!(expenses.len(), before + 55);
    for i in 0..60 {
        let id = format!("exp_{i:03}");
        assert_eq!(expenses.iter().any(|e| e["id"] == id.as_str()), !bad.contains(&i), "{id}");
    }
}

/// What a newer version of the app might send: a category this one has never heard of.
fn from_a_newer_app(phone: &Phone, group: &str, id: &str) -> Value {
    let changes = phone.ok("shared_changes", json!({ "group_id": group }));
    let mut record = changes.as_array().expect("changes").iter().find(|r| r["id"] == id).expect("the expense").clone();
    record["body"] = json!(record["body"].as_str().expect("body").replace("\"dining\"", "\"pets\""));
    record
}

/// The same phone after an update that does know the category.
fn updated(phone: &Phone) -> Phone {
    let next = Phone::new();
    std::fs::write(next.0.join("splitwise_state.json"), phone.state().to_string().replace("pets", "dining")).expect("state");
    next
}

fn unread(phone: &Phone) -> Value {
    phone.ok("list_shared_groups", json!({}))[0]["unread_count"].clone()
}

#[test]
fn what_an_older_app_cannot_read_is_there_after_the_update() {
    let t = trip();
    let vet = t.asha.spend(&t.group, "Vet", 10_000, "u_self", &["u_self", &t.rahul_id]);
    t.server.put(from_a_newer_app(&t.asha, &t.group, &vet));
    // One that was already here, changed since.
    let dinner = t.asha.expenses(&t.group).iter().find(|e| e["description"] == "Dinner").expect("dinner")["id"].as_str().expect("id").to_string();
    let mut change = expense(&t.group, "Dinner", 120_000, "u_self", &["u_self", &t.rahul_id]);
    change["id"] = json!(dinner);
    t.asha.ok("update_expense", change);
    t.server.put(from_a_newer_app(&t.asha, &t.group, &dinner));

    t.server.pull(&t.rahul, &t.group);
    assert_eq!(unread(&t.rahul), 2, "so that the app can say so");
    assert_eq!(t.rahul.balance(&t.group), -50_000);
    assert_eq!(t.server.push(&t.rahul, &t.group), 0, "the older one must not go back over the newer one");

    let rahul = updated(&t.rahul);
    assert_eq!(rahul.balance(&t.group), -65_000);
    assert_eq!(unread(&rahul), 0);
    assert_eq!(t.server.push(&rahul, &t.group), 0);
    assert_eq!(updated(&rahul).balance(&t.group), -65_000);
}

#[test]
fn something_newer_takes_the_place_of_what_could_not_be_read() {
    let t = trip();
    let vet = t.asha.spend(&t.group, "Vet", 10_000, "u_self", &["u_self", &t.rahul_id]);
    t.server.put(from_a_newer_app(&t.asha, &t.group, &vet));
    t.server.pull(&t.rahul, &t.group);
    assert_eq!(unread(&t.rahul), 1);

    let mut change = expense(&t.group, "Vet", 20_000, "u_self", &["u_self", &t.rahul_id]);
    change["id"] = json!(vet);
    t.asha.ok("update_expense", change);
    t.server.sync(&[&t.asha, &t.rahul], &t.group);
    assert_eq!(unread(&t.rahul), 0);
    assert_eq!(updated(&t.rahul).balance(&t.group), -60_000);
}

#[test]
fn what_people_say_about_themselves_wins_over_an_edit_made_elsewhere() {
    let upi = |phone: &Phone, id: &str| phone.state()["users"].as_array().expect("users").iter().find(|u| u["id"] == id).expect("person")["upi_id"].clone();

    // Asha changed the Rahul she had added, without a connection, just before he joined as him.
    let asha = Phone::named("Asha");
    let id = asha.friend("Rahul");
    let group = asha.group("Goa", &["u_self", &id]);
    let code = asha.ok("share_group", json!({ "group_id": group }))["code"].as_str().expect("code").to_string();
    let server = Server::default();
    server.push(&asha, &group);
    let rahul = Phone::named("Rahul");
    server.join(&rahul, &code, json!({ "member_id": id }));
    rahul.ok("update_profile", json!({ "upi_id": "rahul@bank" }));
    server.push(&rahul, &group);
    std::thread::sleep(std::time::Duration::from_millis(5));
    asha.ok("update_friend", json!({ "id": id, "upi_id": "old@bank" }));
    assert_eq!(asha.ok("shared_changes", json!({ "group_id": group })).as_array().expect("changes").len(), 1);
    server.pull(&asha, &group);
    assert_eq!(upi(&asha, &id), "rahul@bank");
    assert_eq!(server.push(&asha, &group), 0);

    // Taking someone out stands, and says about them what they last said themselves.
    rahul.ok("update_profile", json!({ "name": "Rahul K" }));
    server.push(&rahul, &group);
    std::thread::sleep(std::time::Duration::from_millis(5));
    asha.ok("remove_group_member", json!({ "group_id": group, "user_id": id }));
    asha.ok("shared_changes", json!({ "group_id": group }));
    server.pull(&asha, &group);
    assert_eq!(asha.member_names(&group), ["Asha"]);
    assert_eq!(server.push(&asha, &group), 1);
    let (all, _) = server.all();
    let record = all.iter().find(|r| r["id"] == format!("member:{id}")).expect("record")["body"].as_str().expect("body").to_string();
    let record: Value = serde_json::from_str(&record).expect("json");
    assert_eq!((&record["removed"], &record["name"], &record["upi_id"]), (&json!(true), &json!("Rahul K"), &json!("rahul@bank")));
}

#[test]
fn an_expense_can_arrive_before_the_person_in_it() {
    let t = trip();
    let sana = t.asha.friend("Sana");
    t.asha.ok("add_group_member", json!({ "group_id": t.group, "user_id": sana }));
    t.asha.spend(&t.group, "Boat", 9_000, "u_self", &["u_self", &sana]);
    let changes = t.asha.ok("shared_changes", json!({ "group_id": t.group }));
    let (late, early): (Vec<Value>, Vec<Value>) = changes.as_array().expect("changes").iter().cloned().partition(|r| r["kind"] == "member");
    t.rahul.ok("apply_shared_records", json!({ "group_id": t.group, "records": early, "cursor_ms": 100 }));
    assert_eq!(t.rahul.member_names(&t.group), ["Asha", "Rahul", "Someone"]);
    t.rahul.ok("apply_shared_records", json!({ "group_id": t.group, "records": late, "cursor_ms": 101 }));
    assert_eq!(t.rahul.member_names(&t.group), ["Asha", "Rahul", "Sana"]);
}

#[test]
fn codes_are_found_in_whole_messages() {
    let phone = Phone::named("Asha");
    let code = phone.ok("share_group", json!({ "group_id": phone.group("Goa", &["u_self"]) }))["code"].as_str().expect("code").to_string();
    assert_eq!(code.len(), 24);
    let dashed = format!("{}-{}-{}-{}", &code[..6], &code[6..12], &code[12..18], &code[18..]);
    let find = |text: String| phone.ok("find_share_code", json!({ "text": text }))["code"].clone();
    for text in [code.clone(), dashed.to_lowercase(), format!("Join \"Goa\" on Splitwiser:\n{dashed}\n\nGet the app"), format!("splitwiser://join/{code}")] {
        assert_eq!(find(text.clone()), code.as_str(), "{text}");
    }
    assert_eq!(find("see you at the beach tomorrow".to_string()), Value::Null);
}

#[test]
fn sharing_needs_a_name_and_ends_cleanly() {
    let phone = Phone::new();
    let group = phone.group("Goa", &["u_self"]);
    assert_eq!(phone.call("share_group", json!({ "group_id": group }))["error"]["code"], "invalid_input");
    let first = phone.ok("share_group", json!({ "group_id": group, "your_name": "Asha" }));
    assert_eq!(phone.ok("share_group", json!({ "group_id": group }))["code"], first["code"], "sharing twice keeps the code");

    // A backup carries the link, so a new phone carries on as the same person.
    let backup = phone.ok("export_backup_json", json!({}))["content"].clone();
    let replacement = Phone::new();
    replacement.ok("import_backup_json", json!({ "json_content": backup }));
    assert_eq!(replacement.ok("list_shared_groups", json!({}))[0]["code"], first["code"]);

    phone.ok("drop_shared_group", json!({ "group_id": group }));
    assert_eq!(phone.ok("list_groups", json!({ "include_archived": true })), json!([]));
    assert_eq!(phone.ok("list_shared_groups", json!({})), json!([]));
    assert_eq!(phone.call("shared_changes", json!({ "group_id": group }))["error"]["code"], "not_found");
}

#[test]
fn new_installs_start_in_rupees() {
    assert_eq!(Phone::new().ok("get_settings", json!({}))["default_currency"], "INR");
}

#[test]
fn commands_at_the_same_moment_do_not_lose_each_other() {
    let phone = Phone::named("Asha");
    let start = std::sync::Barrier::new(8);
    std::thread::scope(|scope| {
        for worker in 0..8 {
            let (phone, start) = (&phone, &start);
            scope.spawn(move || {
                start.wait();
                for n in 0..5 {
                    phone.friend(&format!("Friend {worker}-{n}"));
                }
            });
        }
    });
    assert_eq!(phone.ok("list_friends", json!({})).as_array().expect("friends").len(), 40);
}

#[test]
fn the_engine_works_without_files_and_opens_the_same_state() {
    use splitwise_core_engine::{execute_in, SplitwiseService};
    let mut page = SplitwiseService::in_memory(None).expect("empty");
    execute_in(&mut page, &json!({ "cmd": "list_friends" }).to_string());
    assert_eq!(page.revision(), 0, "reading changes nothing");
    execute_in(&mut page, &json!({ "cmd": "add_friend", "payload": { "name": "Rahul" } }).to_string());
    assert_eq!(page.revision(), 1);

    // What the browser saved opens on a phone, and the other way round.
    let phone = Phone::new();
    std::fs::write(phone.0.join("splitwise_state.json"), page.state_json().expect("json")).expect("write");
    assert_eq!(phone.ok("list_friends", json!({}))[0]["user"]["name"], "Rahul");
    phone.friend("Sana");
    let mut again = SplitwiseService::in_memory(Some(&phone.state().to_string())).expect("opens");
    assert!(execute_in(&mut again, &json!({ "cmd": "list_friends" }).to_string()).contains("Sana"));
    assert!(SplitwiseService::in_memory(Some("not json")).is_err());
}

#[test]
fn a_link_already_knows_who_is_opening_it_when_the_name_is_clear() {
    let asha = Phone::named("Asha");
    let (rahul, priya_a, priya_b) = (asha.friend("Rahul"), asha.friend("Priya Nair"), asha.friend("Priya Rao"));
    let group = asha.group("Goa", &["u_self", &rahul, &priya_a, &priya_b]);
    asha.ok("share_group", json!({ "group_id": group }));
    let server = Server::default();
    server.push(&asha, &group);
    let suggested = |name: &str| {
        let preview = Phone::named(name).ok("preview_shared_group", json!({ "records": server.all().0 }));
        preview["suggested_member_id"].as_str().map(str::to_string)
    };
    assert_eq!(suggested("rahul"), Some(rahul.clone()), "the name as written in the group");
    assert_eq!(suggested("Rahul Verma"), Some(rahul), "the full name Google knows");
    assert_eq!(suggested("Priya Rao"), Some(priya_b), "two share a first name, but the full name settles it");
    assert_eq!(suggested("Priya"), None, "it could be either");
    assert_eq!(suggested("Zoe"), None);
    assert_eq!(suggested("You"), None, "nobody has said who they are");
    assert_eq!(suggested("Asha"), None, "she joined already, by sharing the group");
}
