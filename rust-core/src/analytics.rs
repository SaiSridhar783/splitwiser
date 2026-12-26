use crate::currency::{convert_minor_or_fallback, normalize_currency};
use crate::models::{
    parse_date, AppState, CategoryBreakdownItem, CoreError, ExpenseCategory, GroupSpendingTotal,
    InsightsRequest, InsightsResponse, MemberSpendingTotal, MonthlyTrendPoint, CURRENT_USER_ID,
};
use std::collections::BTreeMap;

pub fn compute_insights(
    state: &AppState,
    req: &InsightsRequest,
) -> Result<InsightsResponse, CoreError> {
    let target_currency = match req.currency.as_deref() {
        Some(c) if !c.trim().is_empty() => normalize_currency(c)?,
        _ => state.settings.default_currency.clone(),
    };
    let start_date = match req.start_date.as_deref() {
        Some(s) if !s.trim().is_empty() => Some(parse_date(s)?),
        _ => None,
    };
    let end_date = match req.end_date.as_deref() {
        Some(s) if !s.trim().is_empty() => Some(parse_date(s)?),
        _ => None,
    };

    let user_names: BTreeMap<String, String> = state
        .users
        .iter()
        .map(|u| (u.id.clone(), u.name.clone()))
        .collect();
    let group_names: BTreeMap<String, String> = state
        .groups
        .iter()
        .map(|g| (g.id.clone(), g.name.clone()))
        .collect();

    let current_id = state
        .users
        .iter()
        .find(|u| u.is_current_user)
        .map(|u| u.id.as_str())
        .unwrap_or(CURRENT_USER_ID);

    let mut monthly: BTreeMap<String, (i64, i64, i64)> = BTreeMap::new();
    let mut by_category: BTreeMap<ExpenseCategory, (i64, i64, usize)> = BTreeMap::new();
    let mut by_member: BTreeMap<String, (i64, i64)> = BTreeMap::new();
    let mut by_group: BTreeMap<Option<String>, (i64, i64, usize)> = BTreeMap::new();

    let mut total_spent: i64 = 0;
    let mut your_total_share: i64 = 0;
    let mut your_total_paid: i64 = 0;
    let mut expense_count: usize = 0;

    for exp in &state.expenses {
        if exp.is_deleted {
            continue;
        }
        if let Some(ref gid) = req.group_id {
            if !gid.trim().is_empty() && exp.group_id.as_deref() != Some(gid.trim()) {
                continue;
            }
        }
        if let Ok(d) = parse_date(&exp.date) {
            if let Some(s) = start_date {
                if d < s {
                    continue;
                }
            }
            if let Some(e) = end_date {
                if d > e {
                    continue;
                }
            }
        }

        let total_conv =
            convert_minor_or_fallback(exp.total_minor, &exp.currency, &target_currency, &state.fx_rates);
        let your_share_raw = exp
            .shares
            .iter()
            .find(|s| s.user_id == current_id)
            .map(|s| s.owed_minor)
            .unwrap_or(0);
        let your_paid_raw = exp
            .payers
            .iter()
            .find(|p| p.user_id == current_id)
            .map(|p| p.paid_minor)
            .unwrap_or(0);
        let your_share_conv =
            convert_minor_or_fallback(your_share_raw, &exp.currency, &target_currency, &state.fx_rates);
        let your_paid_conv =
            convert_minor_or_fallback(your_paid_raw, &exp.currency, &target_currency, &state.fx_rates);

        total_spent = total_spent.saturating_add(total_conv);
        your_total_share = your_total_share.saturating_add(your_share_conv);
        your_total_paid = your_total_paid.saturating_add(your_paid_conv);
        expense_count += 1;

        let month_key = if exp.date.len() >= 7 {
            exp.date[..7].to_string()
        } else {
            exp.date.clone()
        };
        let m_entry = monthly.entry(month_key).or_insert((0, 0, 0));
        m_entry.0 = m_entry.0.saturating_add(total_conv);
        m_entry.1 = m_entry.1.saturating_add(your_share_conv);
        m_entry.2 = m_entry.2.saturating_add(your_paid_conv);

        let c_entry = by_category.entry(exp.category).or_insert((0, 0, 0));
        c_entry.0 = c_entry.0.saturating_add(total_conv);
        c_entry.1 = c_entry.1.saturating_add(your_share_conv);
        c_entry.2 += 1;

        for p in &exp.payers {
            let amt =
                convert_minor_or_fallback(p.paid_minor, &exp.currency, &target_currency, &state.fx_rates);
            let mem = by_member.entry(p.user_id.clone()).or_insert((0, 0));
            mem.0 = mem.0.saturating_add(amt);
        }
        for s in &exp.shares {
            let amt =
                convert_minor_or_fallback(s.owed_minor, &exp.currency, &target_currency, &state.fx_rates);
            let mem = by_member.entry(s.user_id.clone()).or_insert((0, 0));
            mem.1 = mem.1.saturating_add(amt);
        }

        let g_entry = by_group.entry(exp.group_id.clone()).or_insert((0, 0, 0));
        g_entry.0 = g_entry.0.saturating_add(total_conv);
        g_entry.1 = g_entry.1.saturating_add(your_share_conv);
        g_entry.2 += 1;
    }

    let monthly_trend = monthly
        .into_iter()
        .map(|(month, (t, s, p))| MonthlyTrendPoint {
            month,
            total_spent_minor: t,
            your_share_minor: s,
            you_paid_minor: p,
        })
        .collect();

    let mut category_breakdown: Vec<CategoryBreakdownItem> = by_category
        .into_iter()
        .map(|(category, (t, s, count))| {
            let pct_bp = if total_spent > 0 {
                ((t as i128) * 10_000 / (total_spent as i128)) as i64
            } else {
                0
            };
            CategoryBreakdownItem {
                category,
                total_minor: t,
                your_share_minor: s,
                percentage_bp: pct_bp,
                expense_count: count,
            }
        })
        .collect();
    category_breakdown.sort_by(|a, b| b.total_minor.cmp(&a.total_minor));

    let mut member_totals: Vec<MemberSpendingTotal> = by_member
        .into_iter()
        .map(|(user_id, (paid, owed))| MemberSpendingTotal {
            name: user_names
                .get(&user_id)
                .cloned()
                .unwrap_or_else(|| user_id.clone()),
            user_id,
            paid_minor: paid,
            owed_minor: owed,
            net_minor: paid.saturating_sub(owed),
        })
        .collect();
    member_totals.sort_by(|a, b| b.paid_minor.cmp(&a.paid_minor));

    let mut group_totals: Vec<GroupSpendingTotal> = by_group
        .into_iter()
        .map(|(group_id, (total, share, count))| {
            let name = match &group_id {
                Some(gid) => group_names
                    .get(gid)
                    .cloned()
                    .unwrap_or_else(|| gid.clone()),
                None => "Non-group".to_string(),
            };
            GroupSpendingTotal {
                group_id,
                name,
                total_minor: total,
                your_share_minor: share,
                expense_count: count,
            }
        })
        .collect();
    group_totals.sort_by(|a, b| b.total_minor.cmp(&a.total_minor));

    Ok(InsightsResponse {
        currency: target_currency,
        monthly_trend,
        category_breakdown,
        member_totals,
        group_totals,
        total_spent_minor: total_spent,
        your_total_share_minor: your_total_share,
        your_total_paid_minor: your_total_paid,
        expense_count,
    })
}
