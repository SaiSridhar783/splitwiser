use serde_json::{json, Value};
use splitwise_core_engine::execute_json;
use std::path::PathBuf;
use uuid::Uuid;

struct Ledger(PathBuf);

impl Ledger {
    fn empty() -> Self {
        let dir = std::env::temp_dir().join(format!("splitwise_test_{}", Uuid::new_v4().simple()));
        std::fs::create_dir_all(&dir).expect("create temp test dir");
        Ledger(dir)
    }

    fn sample() -> Self {
        let ledger = Self::empty();
        ledger.ok(json!({ "cmd": "load_sample_data" }));
        ledger
    }

    fn call(&self, req: Value) -> Value {
        let raw = execute_json(self.0.to_str().expect("utf8 path"), &req.to_string());
        serde_json::from_str(&raw).expect("valid EngineResponse JSON")
    }

    fn ok(&self, req: Value) -> Value {
        let res = self.call(req.clone());
        assert_eq!(res["ok"], true, "{req} failed: {}", res["error"]);
        res["data"].clone()
    }

    fn err_code(&self, req: Value) -> String {
        let res = self.call(req);
        assert_eq!(res["ok"], false);
        res["error"]["code"].as_str().expect("error code").to_string()
    }

    /// Parses against Saturday 26 December 2026.
    fn quick(&self, text: &str) -> Value {
        self.ok(json!({
            "cmd": "parse_quick_add",
            "payload": { "text": text, "today_date": "2026-12-26" }
        }))
    }
}

impl Drop for Ledger {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

// ── Quick add ────────────────────────────────────────────────────────────────

#[test]
fn quick_add_reads_a_full_sentence() {
    let d = Ledger::sample().quick("Dinner ₹1,200.50 with Alex and Maya in Goa yesterday");
    assert_eq!(d["description"], "Dinner");
    assert_eq!(d["amount_minor"], 120_050);
    assert_eq!(d["currency"], "INR");
    assert_eq!(d["category"], "dining");
    assert_eq!(d["date"], "2026-12-25");
    assert_eq!(d["group_id"], "g_goa");
    assert_eq!(d["participant_ids"], json!(["u_self", "u_alex", "u_maya"]));
    assert_eq!(d["payer_id"], "u_self");
    assert_eq!(d["unmatched_names"], json!([]));
}

#[test]
fn quick_add_understands_amount_formats() {
    let ledger = Ledger::sample();
    for (text, minor, currency) in [
        ("Coffee 4.5", 450, "INR"),
        ("Coffee $4.50", 450, "USD"),
        ("Taxi 300 inr", 30_000, "INR"),
        ("Taxi Rs. 300", 30_000, "INR"),
        ("Taxi rs.300", 30_000, "INR"),
        ("Hotel 1.5k", 150_000, "INR"),
        ("Ramen ¥900", 900, "JPY"),
        ("Ramen 900 yen", 900, "JPY"),
        ("Dinner 20 euros", 2_000, "EUR"),
        ("Dinner 9.999", 1_000, "INR"),
    ] {
        let d = ledger.quick(text);
        assert_eq!(d["amount_minor"], minor, "{text}");
        assert_eq!(d["currency"], currency, "{text}");
    }
}

#[test]
fn quick_add_picks_the_price_not_the_quantity_or_date() {
    let ledger = Ledger::sample();
    let coffees = ledger.quick("300 for 2 coffees");
    assert_eq!(coffees["amount_minor"], 30_000);
    assert_eq!(coffees["description"], "2 coffees");

    let snacks = ledger.quick("Snacks 20 on 24 dec");
    assert_eq!(snacks["amount_minor"], 2_000);
    assert_eq!(snacks["date"], "2026-12-24");
    assert_eq!(snacks["description"], "Snacks");
}

#[test]
fn quick_add_understands_dates() {
    let ledger = Ledger::sample();
    for (text, date) in [
        ("Tea 5", "2026-12-26"),
        ("Tea 5 today", "2026-12-26"),
        ("Tea 5 friday", "2026-12-25"),
        ("Tea 5 saturday", "2026-12-26"),
        ("Tea 5 last saturday", "2026-12-19"),
        ("Tea 5 on sun", "2026-12-20"),
        ("Tea 5 3 days ago", "2026-12-23"),
        ("Tea 5 dec 1st", "2026-12-01"),
        ("Tea 5 30 december", "2025-12-30"),
        ("Tea 5 2 nov 2024", "2024-11-02"),
        ("Tea 5 2026-10-09", "2026-10-09"),
    ] {
        let d = ledger.quick(text);
        assert_eq!(d["date"], date, "{text}");
        assert_eq!(d["amount_minor"], 500, "{text}");
        assert_eq!(d["description"], "Tea", "{text}");
    }
    // Everyday words that happen to be short weekday names stay in the description.
    assert_eq!(ledger.quick("Sun hat 12")["description"], "Sun hat");
}

#[test]
fn quick_add_understands_who_paid_and_who_shares() {
    let ledger = Ledger::sample();

    let by = ledger.quick("Uber 24 paid by alex");
    assert_eq!(by["payer_id"], "u_alex");
    assert_eq!(by["participant_ids"], json!(["u_self", "u_alex"]));
    assert_eq!(by["description"], "Uber");

    let paid = ledger.quick("Maya Chen paid 60 for lunch with me, Alex & Rohan");
    assert_eq!(paid["payer_id"], "u_maya");
    assert_eq!(paid["participant_ids"], json!(["u_self", "u_alex", "u_rohan", "u_maya"]));
    assert_eq!(paid["description"], "Lunch");

    // Naming a group alone means everyone in it.
    let group = ledger.quick("Villa 9000 in goa trip");
    assert_eq!(group["participant_ids"], json!(["u_self", "u_alex", "u_maya", "u_rohan"]));
    assert_eq!(group["description"], "Villa");
    assert_eq!(group["currency"], "INR");
    assert_eq!(ledger.quick("Villa 9000 #goa")["group_id"], "g_goa");
}

#[test]
fn quick_add_reports_names_it_cannot_place() {
    let ledger = Ledger::sample();
    let stranger = ledger.quick("Dinner 50 with Zoe and Alex");
    assert_eq!(stranger["unmatched_names"], json!(["Zoe"]));
    assert_eq!(stranger["participant_ids"], json!(["u_self", "u_alex"]));

    // Priya is a friend but not in the Goa group.
    let outsider = ledger.quick("Dinner 50 with Priya in goa");
    assert_eq!(outsider["unmatched_names"], json!(["Priya Nair"]));
    assert_eq!(outsider["participant_ids"], json!(["u_self"]));

    // Two Alexes: refuse to guess.
    ledger.ok(json!({ "cmd": "add_friend", "payload": { "name": "Alex Kim" } }));
    assert_eq!(ledger.quick("Dinner 50 with Alex")["unmatched_names"], json!(["Alex"]));
    assert_eq!(
        ledger.quick("Dinner 50 with alex rivera")["participant_ids"],
        json!(["u_self", "u_alex"])
    );

    // "with" followed by an ordinary word is part of the description.
    let pizza = ledger.quick("Pizza with extra cheese 18");
    assert_eq!(pizza["description"], "Pizza with extra cheese");
    assert_eq!(pizza["unmatched_names"], json!([]));
}

#[test]
fn quick_add_survives_odd_input() {
    let ledger = Ledger::sample();
    assert_eq!(ledger.quick("Dinner")["amount_minor"], Value::Null);
    assert_eq!(ledger.quick("500")["description"], "");
    for text in ["with", "with ,", "paid by", ",,, & and", "₹", "in", "#", "99999999999999999999", "last", "0"] {
        ledger.quick(text);
    }
    assert_eq!(
        ledger.err_code(json!({
            "cmd": "parse_quick_add", "payload": { "text": "  ", "today_date": "2026-12-26" }
        })),
        "invalid_input"
    );
}

#[test]
fn category_suggestion_prefers_what_you_chose_before() {
    let ledger = Ledger::empty();
    let suggest = |text: &str| {
        ledger.ok(json!({ "cmd": "suggest_category", "payload": { "description": text } }))["category"].clone()
    };
    assert_eq!(suggest("Two pizzas"), "dining");
    assert_eq!(suggest("Electricity bill"), "utilities");
    assert_eq!(suggest("Zxcv"), Value::Null);

    ledger.ok(json!({ "cmd": "add_expense", "payload": {
        "description": "Pizza stone", "total_minor": 3000, "currency": "USD", "category": "shopping",
        "date": "2026-12-01", "payers": [{ "user_id": "u_self", "paid_minor": 3000 }],
        "split_input": { "mode": "equal", "participant_ids": ["u_self"] }
    }}));
    assert_eq!(suggest("pizza stone"), "shopping");
}

// ── Settling with a friend ───────────────────────────────────────────────────

fn open_debts_between(ledger: &Ledger, a: &str, b: &str) -> usize {
    let groups = ledger.ok(json!({ "cmd": "list_groups", "payload": { "include_archived": true } }));
    groups
        .as_array()
        .expect("groups")
        .iter()
        .map(|g| {
            let detail =
                ledger.ok(json!({ "cmd": "get_group_detail", "payload": { "id": g["group"]["id"] } }));
            let edges = detail["active_debts"].as_array().expect("edges");
            edges
                .iter()
                .filter(|e| {
                    let (from, to) = (e["from_user_id"].as_str(), e["to_user_id"].as_str());
                    (from, to) == (Some(a), Some(b)) || (from, to) == (Some(b), Some(a))
                })
                .count()
        })
        .sum()
}

#[test]
fn settling_with_a_friend_clears_every_group_as_well_as_the_total() {
    let ledger = Ledger::sample();
    let friends = ledger.ok(json!({ "cmd": "list_friends" }));
    let mut settled_any = false;
    for friend in friends.as_array().expect("friends") {
        let id = friend["user"]["id"].as_str().expect("id");
        if friend["balances_by_currency"].as_array().expect("balances").is_empty() {
            continue;
        }
        settled_any = true;
        let request = json!({ "cmd": "settle_friend", "payload": {
            "friend_id": id, "payment_method": "cash", "date": "2026-12-26"
        }});
        let recorded = ledger.ok(request.clone());
        assert!(!recorded.as_array().expect("settlements").is_empty());

        let detail = ledger.ok(json!({ "cmd": "get_friend_detail", "payload": { "id": id } }));
        assert_eq!(detail["balances_by_currency"], json!([]), "{id}");
        assert_eq!(open_debts_between(&ledger, "u_self", id), 0, "{id}");
        assert_eq!(ledger.err_code(request), "invalid_input");
    }
    assert!(settled_any);
}

#[test]
fn settling_clears_simplified_groups_whatever_the_debts_look_like() {
    // Small deterministic generator, so a failure is repeatable.
    let mut seed: u64 = 7;
    let mut next = |bound: u64| {
        seed = seed.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1_442_695_040_888_963_407);
        (seed >> 33) % bound
    };
    for round in 0..12 {
        let ledger = Ledger::empty();
        let mut ids = vec!["u_self".to_string()];
        for name in ["Ana", "Ben", "Cy", "Dee"] {
            let user = ledger.ok(json!({ "cmd": "add_friend", "payload": { "name": name } }));
            ids.push(user["id"].as_str().expect("id").to_string());
        }
        let group = ledger.ok(json!({ "cmd": "create_group", "payload": {
            "name": "Mix", "group_type": "trip", "member_ids": ids, "simplify_debts": true
        }}));
        for _ in 0..6 {
            let total = 100 + next(9_000) as i64;
            let payer = &ids[next(5) as usize];
            let skip = next(5) as usize;
            let sharing: Vec<&String> =
                ids.iter().enumerate().filter(|(i, _)| *i != skip).map(|(_, id)| id).collect();
            ledger.ok(json!({ "cmd": "add_expense", "payload": {
                "group_id": group["id"], "description": "x", "total_minor": total, "currency": "USD",
                "category": "general", "date": "2026-12-01",
                "payers": [{ "user_id": payer, "paid_minor": total }],
                "split_input": { "mode": "equal", "participant_ids": sharing }
            }}));
        }
        for friend in &ids[1..] {
            ledger.call(json!({ "cmd": "settle_friend", "payload": {
                "friend_id": friend, "payment_method": "upi", "date": "2026-12-26"
            }}));
            assert_eq!(open_debts_between(&ledger, "u_self", friend), 0, "round {round}");
        }
    }
}

// ── Budgets ──────────────────────────────────────────────────────────────────

#[test]
fn budgets_track_your_share_for_the_month() {
    let ledger = Ledger::empty();
    let friend = ledger.ok(json!({ "cmd": "add_friend", "payload": { "name": "Ana" } }));
    let spend = |date: &str, category: &str, currency: &str, total: i64| {
        ledger.ok(json!({ "cmd": "add_expense", "payload": {
            "description": "x", "total_minor": total, "currency": currency, "category": category,
            "date": date, "payers": [{ "user_id": "u_self", "paid_minor": total }],
            "split_input": { "mode": "equal", "participant_ids": ["u_self", friend["id"]] }
        }}));
    };
    spend("2026-12-01", "dining", "USD", 4_000);
    spend("2026-12-31", "dining", "INR", 929_500); // $100 at the default rate of 92.95
    spend("2026-12-10", "fuel", "USD", 2_000);
    spend("2026-11-30", "dining", "USD", 90_000);

    let set = |category: Value, amount: i64| {
        ledger.ok(json!({ "cmd": "set_budget", "payload": {
            "category": category, "amount_minor": amount, "currency": "USD"
        }}))
    };
    let dining = set(json!("dining"), 10_000);
    set(Value::Null, 5_000);

    let list = |month: &str| ledger.ok(json!({ "cmd": "list_budgets", "payload": { "month": month } }));
    let december = list("2026-12");
    assert_eq!(december[0]["budget"]["category"], Value::Null, "overall budget comes first");
    assert_eq!(december[0]["spent_minor"], 8_000);
    assert_eq!(december[0]["remaining_minor"], -3_000);
    assert_eq!(december[0]["used_bp"], 16_000);
    assert_eq!(december[1]["spent_minor"], 7_000);
    assert_eq!(december[1]["used_bp"], 7_000);
    assert_eq!(list("2026-02")[0]["spent_minor"], 0);

    // Setting a category again replaces it.
    assert_eq!(set(json!("dining"), 20_000)["id"], dining["id"]);
    assert_eq!(list("2026-12").as_array().expect("budgets").len(), 2);

    ledger.ok(json!({ "cmd": "delete_budget", "payload": { "id": dining["id"] } }));
    assert_eq!(list("2026-12").as_array().expect("budgets").len(), 1);
    assert_eq!(
        ledger.err_code(json!({ "cmd": "delete_budget", "payload": { "id": dining["id"] } })),
        "not_found"
    );
    assert_eq!(
        ledger.err_code(json!({ "cmd": "list_budgets", "payload": { "month": "2026-13" } })),
        "invalid_input"
    );
    assert_eq!(
        ledger.err_code(json!({ "cmd": "set_budget", "payload": { "amount_minor": 0, "currency": "USD" } })),
        "invalid_input"
    );
}

#[test]
fn data_from_before_budgets_still_opens_and_restores() {
    let ledger = Ledger::sample();
    let path = ledger.0.join("splitwise_state.json");
    let mut state: Value =
        serde_json::from_str(&std::fs::read_to_string(&path).expect("read")).expect("json");
    state.as_object_mut().expect("object").remove("budgets");
    let old = state.to_string();
    std::fs::write(&path, &old).expect("write");

    let request = json!({ "cmd": "list_budgets", "payload": { "month": "2026-12" } });
    assert_eq!(ledger.ok(request.clone()), json!([]));

    let fresh = Ledger::empty();
    fresh.ok(json!({ "cmd": "import_backup_json", "payload": { "json_content": old } }));
    assert_eq!(fresh.ok(request), json!([]));
}

// ── QR codes ─────────────────────────────────────────────────────────────────

#[test]
fn qr_code_scans_back_to_the_same_text() {
    let ledger = Ledger::empty();
    let link = "upi://pay?pa=alex.rivera%40upi&pn=Alex%20Rivera&am=1520.50&cu=INR&tn=Goa";
    let qr = ledger.ok(json!({ "cmd": "build_qr", "payload": { "text": link } }));
    let size = qr["size"].as_u64().expect("size") as usize;
    let modules = qr["modules"].as_str().expect("modules").as_bytes();
    assert_eq!(modules.len(), size * size);

    let (scale, quiet) = (4, 4);
    let side = (size + quiet * 2) * scale;
    let mut image = rqrr::PreparedImage::prepare_from_greyscale(side, side, |x, y| {
        let (col, row) = (x / scale, y / scale);
        let inside = (quiet..quiet + size).contains(&col) && (quiet..quiet + size).contains(&row);
        if inside && modules[(row - quiet) * size + (col - quiet)] == b'1' { 0 } else { 255 }
    });
    let grids = image.detect_grids();
    assert_eq!(grids.len(), 1);
    assert_eq!(grids[0].decode().expect("decodes").1, link);

    assert_eq!(
        ledger.err_code(json!({ "cmd": "build_qr", "payload": { "text": "" } })),
        "invalid_input"
    );
}

#[test]
fn amounts_in_the_activity_feed_are_grouped() {
    use splitwise_core_engine::currency::format_minor_amount;
    assert_eq!(format_minor_amount(2_400_000, "INR"), "₹24,000.00");
    assert_eq!(format_minor_amount(-123_456_789, "USD"), "-$1,234,567.89");
    assert_eq!(format_minor_amount(4_500, "JPY"), "¥4,500");
    assert_eq!(format_minor_amount(99_999, "USD"), "$999.99");
}

#[test]
fn group_totals_add_up_by_month_and_overall() {
    let engine = Ledger::empty();
    let asha = engine.ok(json!({ "cmd": "add_friend", "payload": { "name": "Asha" } }))["id"].as_str().expect("id").to_string();
    let group = engine.ok(json!({ "cmd": "create_group", "payload": {
        "name": "Flat", "group_type": "home", "member_ids": [asha], "default_currency": "INR"
    } }))["id"].as_str().expect("id").to_string();
    let spend = |payer: &str, total: i64, date: &str| {
        engine.ok(json!({ "cmd": "add_expense", "payload": {
            "group_id": group, "description": "Food", "total_minor": total, "currency": "INR", "category": "groceries",
            "date": date, "payers": [{ "user_id": payer, "paid_minor": total }],
            "split_input": { "mode": "equal", "participant_ids": ["u_self", asha] }
        } }))
    };
    spend("u_self", 100_000, "2026-11-20");
    spend(&asha, 30_000, "2026-12-05");
    let removed = spend("u_self", 77_700, "2026-12-06");
    engine.ok(json!({ "cmd": "delete_expense", "payload": { "id": removed["id"] } }));
    engine.ok(json!({ "cmd": "record_settlement", "payload": {
        "from_user_id": asha, "to_user_id": "u_self", "amount_minor": 20_000, "currency": "INR",
        "date": "2026-12-10", "payment_method": "upi", "group_id": group
    } }));

    let totals = |month: Value| {
        let all = engine.ok(json!({ "cmd": "get_group_totals", "payload": { "id": group, "month": month } }));
        assert_eq!(all.as_array().expect("list").len(), 1);
        all[0].clone()
    };
    let all_time = totals(Value::Null);
    assert_eq!(all_time["spent_minor"], 130_000);
    assert_eq!(all_time["you_paid_minor"], 100_000);
    assert_eq!(all_time["your_share_minor"], 65_000);
    assert_eq!(all_time["payments_received_minor"], 20_000);
    assert_eq!(all_time["balance_change_minor"], 15_000);
    assert_eq!(all_time["members"][0], json!({ "user_id": "u_self", "paid_minor": 100_000, "share_minor": 65_000 }));

    let december = totals(json!("2026-12"));
    assert_eq!(december["spent_minor"], 30_000);
    assert_eq!(december["you_paid_minor"], 0);
    assert_eq!(december["balance_change_minor"], -35_000);
    let october = engine.ok(json!({ "cmd": "get_group_totals", "payload": { "id": group, "month": "2026-10" } }));
    assert_eq!(october, json!([]));

    // The whole of it is what the group page says you are owed, and the list says by whom.
    let listed = engine.ok(json!({ "cmd": "list_groups", "payload": {} }));
    assert_eq!(listed[0]["your_balances_by_currency"][0]["amount_minor"], 15_000);
    assert_eq!(listed[0]["your_debts"].as_array().expect("debts").len(), 1);
    assert_eq!(listed[0]["your_debts"][0]["from_user_id"], json!(asha));
    assert_eq!(listed[0]["your_debts"][0]["amount_minor"], 15_000);
}
