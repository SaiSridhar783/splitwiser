use crate::currency::convert_minor_or_fallback;
use crate::models::{
    CoreError, CurrencyAmount, DebtEdge, Expense, FxRatesSnapshot, Group, MemberBalance,
    Settlement,
};
use std::cmp::Reverse;
use std::collections::{BTreeMap, BTreeSet, BinaryHeap};

/// Accumulates paid, owed, and net minor-unit balances per `(user_id, currency)`
/// over the provided non-deleted expenses and settlements.
///
/// Sign convention: positive `net_minor` = owed TO the user (creditor);
/// negative `net_minor` = the user owes others (debtor).
pub fn compute_member_balances(
    expenses: &[&Expense],
    settlements: &[&Settlement],
    member_ids: Option<&[String]>,
) -> Vec<MemberBalance> {
    let mut paid: BTreeMap<(String, String), i128> = BTreeMap::new();
    let mut owed: BTreeMap<(String, String), i128> = BTreeMap::new();
    let mut net: BTreeMap<(String, String), i128> = BTreeMap::new();
    let mut currencies: BTreeSet<String> = BTreeSet::new();

    for exp in expenses {
        if exp.is_deleted {
            continue;
        }
        currencies.insert(exp.currency.clone());
        for p in &exp.payers {
            let key = (p.user_id.clone(), exp.currency.clone());
            *paid.entry(key.clone()).or_insert(0) += p.paid_minor as i128;
            *net.entry(key).or_insert(0) += p.paid_minor as i128;
        }
        for s in &exp.shares {
            let key = (s.user_id.clone(), exp.currency.clone());
            *owed.entry(key.clone()).or_insert(0) += s.owed_minor as i128;
            *net.entry(key).or_insert(0) -= s.owed_minor as i128;
        }
    }

    for st in settlements {
        if st.is_deleted {
            continue;
        }
        currencies.insert(st.currency.clone());
        let from_key = (st.from_user_id.clone(), st.currency.clone());
        let to_key = (st.to_user_id.clone(), st.currency.clone());
        *net.entry(from_key).or_insert(0) += st.amount_minor as i128;
        *net.entry(to_key).or_insert(0) -= st.amount_minor as i128;
    }

    let mut keys: BTreeSet<(String, String)> = BTreeSet::new();
    keys.extend(paid.keys().cloned());
    keys.extend(owed.keys().cloned());
    keys.extend(net.keys().cloned());

    if let Some(members) = member_ids {
        for m in members {
            for c in &currencies {
                keys.insert((m.clone(), c.clone()));
            }
        }
    }

    keys.into_iter()
        .map(|(user_id, currency)| {
            let key = (user_id.clone(), currency.clone());
            MemberBalance {
                user_id,
                currency,
                net_minor: net.get(&key).copied().unwrap_or(0) as i64,
                paid_minor: paid.get(&key).copied().unwrap_or(0) as i64,
                owed_minor: owed.get(&key).copied().unwrap_or(0) as i64,
                approximate: false,
            }
        })
        .collect()
}

/// Computes net balance map `currency -> user_id -> net_minor (i128)` for expenses & settlements.
pub fn compute_net_maps_by_currency(
    expenses: &[&Expense],
    settlements: &[&Settlement],
) -> BTreeMap<String, BTreeMap<String, i128>> {
    let mut maps: BTreeMap<String, BTreeMap<String, i128>> = BTreeMap::new();

    for exp in expenses {
        if exp.is_deleted {
            continue;
        }
        let by_user = maps.entry(exp.currency.clone()).or_default();
        for p in &exp.payers {
            *by_user.entry(p.user_id.clone()).or_insert(0) += p.paid_minor as i128;
        }
        for s in &exp.shares {
            *by_user.entry(s.user_id.clone()).or_insert(0) -= s.owed_minor as i128;
        }
    }

    for st in settlements {
        if st.is_deleted {
            continue;
        }
        let by_user = maps.entry(st.currency.clone()).or_default();
        *by_user.entry(st.from_user_id.clone()).or_insert(0) += st.amount_minor as i128;
        *by_user.entry(st.to_user_id.clone()).or_insert(0) -= st.amount_minor as i128;
    }

    maps
}

/// Deterministic greedy min-cash-flow simplification using max-heaps.
///
/// Strictly conserves every participant's net balance:
/// for every user `u`, `sum(incoming edges) - sum(outgoing edges) == net[u]`.
pub fn simplify_net_balances(
    net_by_user: &BTreeMap<String, i128>,
    currency: &str,
    group_id: Option<&str>,
) -> Result<Vec<DebtEdge>, CoreError> {
    let mut total_net: i128 = 0;
    let mut creditors: BinaryHeap<(i128, Reverse<String>)> = BinaryHeap::new();
    let mut debtors: BinaryHeap<(i128, Reverse<String>)> = BinaryHeap::new();

    for (uid, &amt) in net_by_user {
        total_net += amt;
        if amt > 0 {
            creditors.push((amt, Reverse(uid.clone())));
        } else if amt < 0 {
            debtors.push((-amt, Reverse(uid.clone())));
        }
    }

    if total_net != 0 {
        return Err(CoreError::Internal(format!(
            "cannot simplify unbalanced ledger in {currency}: residual net {total_net}"
        )));
    }

    let mut edges = Vec::new();
    while let (Some((c_amt, Reverse(c_id))), Some((d_amt, Reverse(d_id)))) =
        (creditors.pop(), debtors.pop())
    {
        let pay = c_amt.min(d_amt);
        if pay > i64::MAX as i128 {
            return Err(CoreError::Internal(
                "simplified debt edge overflows i64".to_string(),
            ));
        }
        edges.push(DebtEdge {
            from_user_id: d_id.clone(),
            to_user_id: c_id.clone(),
            currency: currency.to_string(),
            amount_minor: pay as i64,
            group_id: group_id.map(|g| g.to_string()),
            approximate: false,
        });

        let c_rem = c_amt - pay;
        let d_rem = d_amt - pay;
        if c_rem > 0 {
            creditors.push((c_rem, Reverse(c_id)));
        }
        if d_rem > 0 {
            debtors.push((d_rem, Reverse(d_id)));
        }
    }

    edges.sort_by(|a, b| {
        a.from_user_id
            .cmp(&b.from_user_id)
            .then_with(|| a.to_user_id.cmp(&b.to_user_id))
            .then_with(|| a.currency.cmp(&b.currency))
    });
    Ok(edges)
}

/// Computes unsimplified pairwise debts (canceling only direct bidirectional pairs A <-> B).
pub fn compute_raw_pairwise_debts(
    expenses: &[&Expense],
    settlements: &[&Settlement],
    group_id: Option<&str>,
) -> Result<Vec<DebtEdge>, CoreError> {
    // Key: (currency, low_user, high_user) -> amount low_user owes high_user (negative if reversed).
    let mut pair_ledger: BTreeMap<(String, String, String), i128> = BTreeMap::new();

    for exp in expenses {
        if exp.is_deleted {
            continue;
        }
        let mut exp_net: BTreeMap<String, i128> = BTreeMap::new();
        for p in &exp.payers {
            *exp_net.entry(p.user_id.clone()).or_insert(0) += p.paid_minor as i128;
        }
        for s in &exp.shares {
            *exp_net.entry(s.user_id.clone()).or_insert(0) -= s.owed_minor as i128;
        }
        let edges = simplify_net_balances(&exp_net, &exp.currency, group_id)?;
        for edge in edges {
            add_pairwise_debt(
                &mut pair_ledger,
                &edge.currency,
                &edge.from_user_id,
                &edge.to_user_id,
                edge.amount_minor as i128,
            );
        }
    }

    for st in settlements {
        if st.is_deleted {
            continue;
        }
        // `from_user_id` pays `to_user_id`, reducing what `from_user_id` owes `to_user_id`.
        add_pairwise_debt(
            &mut pair_ledger,
            &st.currency,
            &st.from_user_id,
            &st.to_user_id,
            -(st.amount_minor as i128),
        );
    }

    let mut edges = Vec::new();
    for ((currency, low, high), val) in pair_ledger {
        if val > 0 {
            edges.push(DebtEdge {
                from_user_id: low,
                to_user_id: high,
                currency,
                amount_minor: val as i64,
                group_id: group_id.map(|g| g.to_string()),
                approximate: false,
            });
        } else if val < 0 {
            edges.push(DebtEdge {
                from_user_id: high,
                to_user_id: low,
                currency,
                amount_minor: (-val) as i64,
                group_id: group_id.map(|g| g.to_string()),
                approximate: false,
            });
        }
    }

    edges.sort_by(|a, b| {
        a.from_user_id
            .cmp(&b.from_user_id)
            .then_with(|| a.to_user_id.cmp(&b.to_user_id))
            .then_with(|| a.currency.cmp(&b.currency))
    });
    Ok(edges)
}

fn add_pairwise_debt(
    ledger: &mut BTreeMap<(String, String, String), i128>,
    currency: &str,
    debtor: &str,
    creditor: &str,
    amount: i128,
) {
    if debtor == creditor || amount == 0 {
        return;
    }
    if debtor < creditor {
        let key = (currency.to_string(), debtor.to_string(), creditor.to_string());
        *ledger.entry(key).or_insert(0) += amount;
    } else {
        let key = (currency.to_string(), creditor.to_string(), debtor.to_string());
        *ledger.entry(key).or_insert(0) -= amount;
    }
}

pub fn compute_simplified_debts_for_scope(
    expenses: &[&Expense],
    settlements: &[&Settlement],
    group_id: Option<&str>,
) -> Result<Vec<DebtEdge>, CoreError> {
    let by_currency = compute_net_maps_by_currency(expenses, settlements);
    let mut all_edges = Vec::new();
    for (currency, net_map) in by_currency {
        let mut edges = simplify_net_balances(&net_map, &currency, group_id)?;
        all_edges.append(&mut edges);
    }
    all_edges.sort_by(|a, b| {
        a.currency
            .cmp(&b.currency)
            .then_with(|| a.from_user_id.cmp(&b.from_user_id))
            .then_with(|| a.to_user_id.cmp(&b.to_user_id))
    });
    Ok(all_edges)
}

/// Computes `current_user`'s per-friend net balances across non-group records and every group
/// (honoring each group's `simplify_debts` setting).
///
/// Sign convention: positive = friend owes `current_user`; negative = `current_user` owes friend.
pub fn compute_friend_balance_map(
    current_user_id: &str,
    groups: &[Group],
    expenses: &[Expense],
    settlements: &[Settlement],
) -> Result<BTreeMap<String, BTreeMap<String, i128>>, CoreError> {
    let mut result: BTreeMap<String, BTreeMap<String, i128>> = BTreeMap::new();

    // Non-group expenses & settlements
    let ng_exp: Vec<&Expense> = expenses
        .iter()
        .filter(|e| !e.is_deleted && e.group_id.is_none())
        .collect();
    let ng_st: Vec<&Settlement> = settlements
        .iter()
        .filter(|s| !s.is_deleted && s.group_id.is_none())
        .collect();
    let ng_edges = compute_raw_pairwise_debts(&ng_exp, &ng_st, None)?;
    accumulate_edges_for_user(current_user_id, &ng_edges, &mut result);

    // Group expenses & settlements honoring each group's simplify_debts flag
    for group in groups {
        let g_exp: Vec<&Expense> = expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(group.id.as_str()))
            .collect();
        let g_st: Vec<&Settlement> = settlements
            .iter()
            .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(group.id.as_str()))
            .collect();
        let edges = if group.simplify_debts {
            compute_simplified_debts_for_scope(&g_exp, &g_st, Some(&group.id))?
        } else {
            compute_raw_pairwise_debts(&g_exp, &g_st, Some(&group.id))?
        };
        accumulate_edges_for_user(current_user_id, &edges, &mut result);
    }

    Ok(result)
}

fn accumulate_edges_for_user(
    current_user_id: &str,
    edges: &[DebtEdge],
    out: &mut BTreeMap<String, BTreeMap<String, i128>>,
) {
    for e in edges {
        if e.to_user_id == current_user_id {
            // Friend owes current user -> positive
            *out.entry(e.from_user_id.clone())
                .or_default()
                .entry(e.currency.clone())
                .or_insert(0) += e.amount_minor as i128;
        } else if e.from_user_id == current_user_id {
            // Current user owes friend -> negative
            *out.entry(e.to_user_id.clone())
                .or_default()
                .entry(e.currency.clone())
                .or_insert(0) -= e.amount_minor as i128;
        }
    }
}

pub fn map_to_currency_amounts(map: &BTreeMap<String, i128>) -> Vec<CurrencyAmount> {
    map.iter()
        .filter(|(_, &amt)| amt != 0)
        .map(|(currency, &amt)| CurrencyAmount {
            currency: currency.clone(),
            amount_minor: amt as i64,
            approximate: false,
        })
        .collect()
}

pub fn convert_currency_amounts(
    amounts: &[CurrencyAmount],
    display_currency: &str,
    fx_rates: &FxRatesSnapshot,
) -> i64 {
    amounts
        .iter()
        .map(|ca| convert_minor_or_fallback(ca.amount_minor, &ca.currency, display_currency, fx_rates))
        .fold(0_i64, |acc, v| acc.saturating_add(v))
}

/// Builds an RFC-3986-safe UPI payment deep link URI (`upi://pay?...`).
pub fn build_upi_uri(
    payee_upi_id: &str,
    payee_name: &str,
    amount_minor: i64,
    currency: &str,
    note: Option<&str>,
) -> Result<String, CoreError> {
    let upi = payee_upi_id.trim();
    if upi.is_empty() || !upi.contains('@') || upi.chars().any(|c| c.is_whitespace()) {
        return Err(CoreError::InvalidInput(
            "invalid UPI ID: must contain '@' and no whitespace".to_string(),
        ));
    }
    let name = payee_name.trim();
    if name.is_empty() {
        return Err(CoreError::InvalidInput(
            "payee_name cannot be blank".to_string(),
        ));
    }
    if amount_minor <= 0 {
        return Err(CoreError::InvalidInput(
            "settlement amount_minor must be > 0".to_string(),
        ));
    }
    let cur = crate::currency::normalize_currency(currency)?;
    let am = crate::currency::format_plain_decimal(amount_minor, &cur)?;

    let mut uri = format!(
        "upi://pay?pa={}&pn={}&am={}&cu={}",
        percent_encode(upi),
        percent_encode(name),
        percent_encode(&am),
        percent_encode(&cur)
    );
    if let Some(n) = note {
        let trimmed = n.trim();
        if !trimmed.is_empty() {
            uri.push_str("&tn=");
            uri.push_str(&percent_encode(trimmed));
        }
    }
    Ok(uri)
}

fn percent_encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len() * 2);
    for byte in input.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(byte as char);
            }
            _ => {
                out.push('%');
                out.push(hex_upper(byte >> 4));
                out.push(hex_upper(byte & 0x0F));
            }
        }
    }
    out
}

fn hex_upper(nibble: u8) -> char {
    match nibble {
        0..=9 => (b'0' + nibble) as char,
        10..=15 => (b'A' + (nibble - 10)) as char,
        _ => '0',
    }
}
