use splitwise_core_engine::currency::{convert_minor, default_fx_rates};
use splitwise_core_engine::debts::{build_upi_uri, simplify_net_balances};
use splitwise_core_engine::models::RecurrenceFrequency;
use splitwise_core_engine::recurrence::{advance_date, collect_due_dates, is_leap_year};
use chrono::NaiveDate;
use std::collections::BTreeMap;

#[test]
fn debt_simplification_eliminates_chain_and_conserves_nets() {
    // A owes B $50, B owes C $50 => net: A = -50, B = 0, C = +50
    let mut nets = BTreeMap::new();
    nets.insert("A".to_string(), -5000_i128);
    nets.insert("B".to_string(), 0_i128);
    nets.insert("C".to_string(), 5000_i128);

    let edges = simplify_net_balances(&nets, "USD", Some("g1")).expect("simplify should succeed");
    assert_eq!(edges.len(), 1);
    assert_eq!(edges[0].from_user_id, "A");
    assert_eq!(edges[0].to_user_id, "C");
    assert_eq!(edges[0].amount_minor, 5000);
}

#[test]
fn debt_simplification_conserves_every_participant_for_complex_graph() {
    let mut nets = BTreeMap::new();
    nets.insert("u1".to_string(), 4250_i128);
    nets.insert("u2".to_string(), -1750_i128);
    nets.insert("u3".to_string(), 1500_i128);
    nets.insert("u4".to_string(), -3000_i128);
    nets.insert("u5".to_string(), -1000_i128);

    let edges = simplify_net_balances(&nets, "USD", None).expect("simplify should succeed");
    assert!(edges.len() <= 4);

    let mut reconstructed: BTreeMap<String, i128> = BTreeMap::new();
    for edge in &edges {
        *reconstructed.entry(edge.to_user_id.clone()).or_insert(0) += edge.amount_minor as i128;
        *reconstructed.entry(edge.from_user_id.clone()).or_insert(0) -= edge.amount_minor as i128;
    }
    assert_eq!(reconstructed, nets);
}

#[test]
fn upi_uri_encodes_fields_and_minor_units() {
    let uri = build_upi_uri("alex.rivera@upi", "Alex Rivera", 12550, "INR", Some("Goa Villa"))
        .expect("valid UPI uri");
    assert_eq!(
        uri,
        "upi://pay?pa=alex.rivera%40upi&pn=Alex%20Rivera&am=125.50&cu=INR&tn=Goa%20Villa"
    );
    assert!(build_upi_uri("invalid-no-at", "Alex", 100, "INR", None).is_err());
    assert!(build_upi_uri("a@b", "Alex", 0, "INR", None).is_err());
}

#[test]
fn monthly_recurrence_clamps_month_ends_and_leap_years_without_drift() {
    assert!(is_leap_year(2024));
    assert!(!is_leap_year(2026));
    assert!(!is_leap_year(1900));
    assert!(is_leap_year(2000));

    let (due_non_leap, next_non_leap, exhausted) = collect_due_dates(
        "2026-01-31",
        "2026-03-31",
        None,
        RecurrenceFrequency::Monthly,
        31,
        12,
    )
    .expect("due dates should compute");
    assert!(!exhausted);
    assert_eq!(due_non_leap, vec!["2026-01-31", "2026-02-28", "2026-03-31"]);
    assert_eq!(next_non_leap, "2026-04-30");

    let (due_leap, next_leap, _) = collect_due_dates(
        "2024-01-31",
        "2024-03-31",
        None,
        RecurrenceFrequency::Monthly,
        31,
        12,
    )
    .expect("leap year due dates");
    assert_eq!(due_leap, vec!["2024-01-31", "2024-02-29", "2024-03-31"]);
    assert_eq!(next_leap, "2024-04-30");

    let feb29 = NaiveDate::from_ymd_opt(2024, 2, 29).expect("valid date");
    let y2025 = advance_date(feb29, RecurrenceFrequency::Yearly, 29).expect("advance 2025");
    assert_eq!(y2025.to_string(), "2025-02-28");
    let y2028 = advance_date(
        NaiveDate::from_ymd_opt(2027, 2, 28).expect("valid"),
        RecurrenceFrequency::Yearly,
        29,
    )
    .expect("advance 2028");
    assert_eq!(y2028.to_string(), "2028-02-29");
}

#[test]
fn recurrence_respects_end_date_and_marks_exhausted() {
    let (due, _next, exhausted) = collect_due_dates(
        "2026-12-01",
        "2026-12-31",
        Some("2026-12-15"),
        RecurrenceFrequency::Biweekly,
        1,
        12,
    )
    .expect("biweekly with end_date");
    assert_eq!(due, vec!["2026-12-01", "2026-12-15"]);
    assert!(exhausted);
}

#[test]
fn currency_conversion_handles_zero_two_and_three_minor_units() {
    let mut fx = default_fx_rates();
    fx.rates.extend([("JPY", 154.0), ("INR", 84.0), ("KWD", 0.307)].map(|(code, rate)| (code.to_string(), rate)));
    // $10.00 -> JPY (rate 154.0, minor_units 0) = 1540
    let jpy = convert_minor(1000, "USD", "JPY", &fx).expect("USD -> JPY");
    assert_eq!(jpy.to_amount_minor, 1540);
    // $10.00 -> INR (rate 84.0, minor_units 2) = 84000
    let inr = convert_minor(1000, "USD", "INR", &fx).expect("USD -> INR");
    assert_eq!(inr.to_amount_minor, 84_000);
    // $10.00 -> KWD (rate 0.307, minor_units 3) = 3070
    let kwd = convert_minor(1000, "USD", "KWD", &fx).expect("USD -> KWD");
    assert_eq!(kwd.to_amount_minor, 3070);
}
