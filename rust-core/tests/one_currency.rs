//! Balances shown in one currency, checked against sums worked out here.

use serde_json::{json, Value};
use splitwise_core_engine::{execute_in, SplitwiseService};
use std::collections::BTreeMap;

struct Phone(SplitwiseService);

impl Phone {
    fn new() -> Self {
        Phone(SplitwiseService::in_memory(None).expect("engine"))
    }

    fn call(&mut self, cmd: &str, payload: Value) -> Value {
        let request = if payload.is_null() { json!({ "cmd": cmd }) } else { json!({ "cmd": cmd, "payload": payload }) };
        serde_json::from_str(&execute_in(&mut self.0, &request.to_string())).expect("json")
    }

    fn ok(&mut self, cmd: &str, payload: Value) -> Value {
        let answer = self.call(cmd, payload);
        assert_eq!(answer["ok"], true, "{cmd}: {}", answer["error"]);
        answer["data"].clone()
    }

    fn worth(&mut self) -> BTreeMap<String, f64> {
        let rates = self.ok("list_exchange_rates", Value::Null);
        rates.as_array().expect("rates").iter().map(|r| (text(&r["currency"]), r["worth"].as_f64().expect("worth"))).collect()
    }

    fn one_currency(&mut self, on: bool) {
        self.ok("update_settings", json!({ "single_currency": on }));
    }
}

fn text(value: &Value) -> String {
    value.as_str().expect("text").to_string()
}

fn list(value: &Value) -> &Vec<Value> {
    value.as_array().expect("list")
}

fn minor(value: &Value) -> i64 {
    value.as_i64().expect("minor units")
}

/// Yen have no smaller unit, and dinars have a thousand. The others here have a hundred.
fn scale(currency: &str) -> f64 {
    match currency {
        "JPY" => 1.0,
        "KWD" => 1000.0,
        _ => 100.0,
    }
}

const CURRENCIES: [&str; 5] = ["INR", "EUR", "JPY", "KWD", "USD"];

#[test]
fn a_group_in_many_currencies_adds_up_in_one() {
    let mut dice: u64 = 7;
    let mut roll = |sides: u64| {
        dice = dice.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        (dice >> 33) % sides
    };
    for round in 0..30 {
        let mut phone = Phone::new();
        phone.ok("set_exchange_rate", json!({ "currency": "EUR", "worth": 90.0 + roll(20) as f64 }));
        let friends: Vec<String> = ["Maya", "Rohan", "Zoe"].iter().map(|n| text(&phone.ok("add_friend", json!({ "name": n }))["id"])).collect();
        let everyone: Vec<String> = std::iter::once("u_self".to_string()).chain(friends).collect();
        let group = text(&phone.ok("create_group", json!({ "name": "Trip", "group_type": "trip", "member_ids": everyone }))["id"]);
        phone.ok("update_group", json!({ "id": group, "simplify_debts": round % 2 == 0 }));
        let worth = phone.worth();
        // What each person paid, less their share, in minor units of each currency.
        let mut net: BTreeMap<(String, &str), i64> = BTreeMap::new();
        let mut spent: BTreeMap<&str, i64> = BTreeMap::new();
        for _ in 0..12 {
            let currency = CURRENCIES[roll(5) as usize];
            let payer = &everyone[roll(4) as usize];
            let people = 2 + roll(3) as usize;
            let share = 100 + roll(50_000) as i64;
            let total = share * people as i64;
            phone.ok("add_expense", json!({
                "group_id": group, "description": "Something", "total_minor": total, "currency": currency, "category": "dining",
                "date": "2026-12-20", "payers": [{ "user_id": payer, "paid_minor": total }],
                "split_input": { "mode": "equal", "participant_ids": everyone[..people] }
            }));
            *spent.entry(currency).or_default() += total;
            *net.entry((payer.clone(), currency)).or_default() += total;
            for person in &everyone[..people] {
                *net.entry((person.clone(), currency)).or_default() -= share;
            }
        }
        let rupees = |minor: i64, currency: &str| minor as f64 / scale(currency) * worth.get(currency).copied().unwrap_or(1.0) * 100.0;
        // Every converted amount may be rounded by half a paisa.
        let near = |got: i64, want: f64, what: &str| assert!((got as f64 - want).abs() <= 16.0, "{what}: {got} is not {want}");
        let wanted = |person: &str| net.iter().filter(|((who, _), _)| who == person).map(|((_, c), n)| rupees(*n, c)).sum::<f64>();

        let before = phone.ok("get_group_detail", json!({ "id": group }));
        assert_eq!(before["shown_debts"], before["active_debts"]);
        let friends_before = phone.ok("list_friends", Value::Null);
        phone.one_currency(true);
        let detail = phone.ok("get_group_detail", json!({ "id": group }));
        for real in ["active_debts", "raw_debts", "simplified_debts", "total_spent_by_currency"] {
            assert_eq!(detail[real], before[real], "{real} stays as it is");
        }

        let balances = list(&detail["member_balances"]);
        assert_eq!(balances.len(), everyone.len(), "one for each person");
        for b in balances {
            assert_eq!(b["currency"], "INR");
            near(minor(&b["net_minor"]), wanted(b["user_id"].as_str().expect("id")), "balance");
        }
        let mut owed: BTreeMap<String, i64> = BTreeMap::new();
        let mut pairs = Vec::new();
        for d in list(&detail["shown_debts"]) {
            let (from, to) = (text(&d["from_user_id"]), text(&d["to_user_id"]));
            assert_eq!((d["currency"].as_str(), minor(&d["amount_minor"]) > 0), (Some("INR"), true));
            *owed.entry(to.clone()).or_default() += minor(&d["amount_minor"]);
            *owed.entry(from.clone()).or_default() -= minor(&d["amount_minor"]);
            pairs.push(if from < to { (from, to) } else { (to, from) });
        }
        let count = pairs.len();
        pairs.sort();
        pairs.dedup();
        assert_eq!(pairs.len(), count, "two people have one debt between them at most");
        for person in &everyone {
            near(owed.get(person).copied().unwrap_or(0), wanted(person), "debts");
        }

        let summary = list(&phone.ok("list_groups", json!({})))[0].clone();
        assert_eq!(list(&summary["your_balances_by_currency"]).len(), 1);
        near(minor(&summary["your_balances_by_currency"][0]["amount_minor"]), wanted("u_self"), "the row on the first page");
        let yours: i64 = list(&summary["your_debts"]).iter()
            .map(|d| if d["to_user_id"] == "u_self" { minor(&d["amount_minor"]) } else { -minor(&d["amount_minor"]) }).sum();
        near(yours, wanted("u_self"), "who owes whom on the first page");

        let totals = phone.ok("get_group_totals", json!({ "id": group }));
        assert_eq!(list(&totals).len(), 1);
        assert_eq!((&totals[0]["currency"], &totals[0]["approximate"]), (&json!("INR"), &json!(true)));
        near(minor(&totals[0]["spent_minor"]), spent.iter().map(|(c, s)| rupees(*s, c)).sum(), "spending");
        near(minor(&totals[0]["balance_change_minor"]), wanted("u_self"), "change in balance");

        for (now, then) in list(&phone.ok("list_friends", Value::Null)).iter().zip(list(&friends_before)) {
            assert_eq!(now["balances_by_currency"], then["balances_by_currency"], "settling uses the real amounts");
            assert_eq!(then["shown_balances"], then["balances_by_currency"]);
            assert!(list(&now["shown_balances"]).len() <= 1);
        }
    }
}

#[test]
fn amounts_that_need_no_converting_are_exact() {
    let mut phone = Phone::new();
    phone.one_currency(true);
    let maya = phone.ok("add_friend", json!({ "name": "Maya" }))["id"].clone();
    let spend = |phone: &mut Phone, total: i64, currency: &str, payer: &Value| {
        phone.ok("add_expense", json!({
            "group_id": null, "description": "Tea", "total_minor": total, "currency": currency, "category": "dining", "date": "2026-12-20",
            "payers": [{ "user_id": payer, "paid_minor": total }],
            "split_input": { "mode": "equal", "participant_ids": ["u_self", maya] }
        }));
        phone.ok("list_friends", Value::Null)[0]["shown_balances"].clone()
    };
    assert_eq!(spend(&mut phone, 10_000, "INR", &json!("u_self")), json!([{ "currency": "INR", "amount_minor": 5_000 }]));
    phone.ok("set_exchange_rate", json!({ "currency": "EUR", "worth": 100.0 }));
    // She paid €1, so half of that comes off: ₹50. Nothing is left, but it is not settled either.
    assert_eq!(spend(&mut phone, 100, "EUR", &maya), json!([{ "currency": "INR", "amount_minor": 0, "approximate": true }]));
    assert_eq!(spend(&mut phone, 100, "EUR", &json!("u_self")), json!([{ "currency": "INR", "amount_minor": 5_000 }]));
}

#[test]
fn rates_are_what_a_currency_is_worth_in_the_main_one() {
    let mut phone = Phone::new();
    let before = phone.worth();
    assert_eq!(before.len(), 19, "all but the main currency");
    assert!(!before.contains_key("INR"));
    let close = |a: f64, b: f64| (a / b - 1.0).abs() < 1e-9;
    for (currency, worth) in [("USD", 91.5), ("EUR", 104.25), ("JPY", 0.58)] {
        let others = phone.worth();
        phone.ok("set_exchange_rate", json!({ "currency": currency, "worth": worth }));
        for (code, now) in phone.worth() {
            assert!(close(now, if code == currency { worth } else { others[&code] }), "{code} after changing {currency}: {now}");
        }
        let one = phone.ok("convert_amount", json!({ "amount_minor": scale(currency) as i64, "from_currency": currency, "to_currency": "INR" }));
        assert_eq!(minor(&one["to_amount_minor"]), (worth * 100.0_f64).round() as i64);
    }
    // The same rates, seen from another main currency.
    phone.ok("update_settings", json!({ "default_currency": "USD" }));
    assert!(close(phone.worth()["INR"], 1.0 / 91.5));
    phone.ok("set_exchange_rate", json!({ "currency": "INR", "worth": 0.0125 }));
    assert!(close(phone.worth()["INR"], 0.0125) && close(phone.worth()["EUR"], 104.25 / 91.5));

    // From a rate service, which knows more currencies than the app does.
    phone.ok("update_settings", json!({ "default_currency": "INR" }));
    let kept = phone.worth();
    let mut live: BTreeMap<String, f64> = kept.keys().map(|code| (code.clone(), 2.0)).collect();
    live.extend([("USD".to_string(), 1.0), ("INR".to_string(), 90.0), ("EUR".to_string(), 0.9), ("XYZ".to_string(), 3.0)]);
    for spoiled in [("KWD", None), ("EUR", Some(0.0)), ("EUR", Some(-1.0)), ("USD", Some(1.1))] {
        let mut rates = live.clone();
        rates.remove(spoiled.0);
        rates.extend(spoiled.1.map(|rate| (spoiled.0.to_string(), rate)));
        assert_eq!(phone.call("set_live_rates", json!({ "rates": rates }))["ok"], false, "{spoiled:?}");
        assert_eq!(phone.worth(), kept);
    }
    phone.ok("set_live_rates", json!({ "rates": live }));
    assert!(close(phone.worth()["USD"], 90.0) && close(phone.worth()["EUR"], 100.0) && close(phone.worth()["JPY"], 45.0));

    phone.ok("update_settings", json!({ "default_currency": "USD" }));
    for bad in [json!({ "currency": "USD", "worth": 2.0 }), json!({ "currency": "INR", "worth": 0.0 }), json!({ "currency": "INR", "worth": -5.0 }), json!({ "currency": "XXX", "worth": 1.0 })] {
        assert_eq!(phone.call("set_exchange_rate", bad.clone())["ok"], false, "{bad}");
    }
}
