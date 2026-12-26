use crate::models::{
    now_rfc3339, ActivityItem, ActivityType, AppState, Expense, ListActivityRequest, Settlement,
};
use std::collections::BTreeMap;
use uuid::Uuid;

pub fn make_activity(
    activity_type: ActivityType,
    actor_id: impl Into<String>,
    group_id: Option<String>,
    expense_id: Option<String>,
    settlement_id: Option<String>,
    summary: impl Into<String>,
    currency: Option<String>,
    user_net_impact_minor: Option<i64>,
) -> ActivityItem {
    ActivityItem {
        id: format!("act_{}", Uuid::new_v4().simple()),
        activity_type,
        timestamp: now_rfc3339(),
        actor_id: actor_id.into(),
        group_id,
        expense_id,
        settlement_id,
        summary: summary.into(),
        currency,
        user_net_impact_minor,
    }
}

pub fn make_activity_at(
    id: impl Into<String>,
    activity_type: ActivityType,
    timestamp: impl Into<String>,
    actor_id: impl Into<String>,
    group_id: Option<String>,
    expense_id: Option<String>,
    settlement_id: Option<String>,
    summary: impl Into<String>,
    currency: Option<String>,
    user_net_impact_minor: Option<i64>,
) -> ActivityItem {
    ActivityItem {
        id: id.into(),
        activity_type,
        timestamp: timestamp.into(),
        actor_id: actor_id.into(),
        group_id,
        expense_id,
        settlement_id,
        summary: summary.into(),
        currency,
        user_net_impact_minor,
    }
}

pub fn expense_user_net_impact(expense: &Expense, user_id: &str) -> i64 {
    let paid: i128 = expense
        .payers
        .iter()
        .filter(|p| p.user_id == user_id)
        .map(|p| p.paid_minor as i128)
        .sum();
    let owed: i128 = expense
        .shares
        .iter()
        .filter(|s| s.user_id == user_id)
        .map(|s| s.owed_minor as i128)
        .sum();
    (paid - owed).clamp(i64::MIN as i128, i64::MAX as i128) as i64
}

pub fn settlement_user_net_impact(settlement: &Settlement, user_id: &str) -> i64 {
    if settlement.from_user_id == user_id {
        settlement.amount_minor
    } else if settlement.to_user_id == user_id {
        -settlement.amount_minor
    } else {
        0
    }
}

pub fn filter_activities(state: &AppState, req: &ListActivityRequest) -> Vec<ActivityItem> {
    let expenses_by_id: BTreeMap<&str, &Expense> = state
        .expenses
        .iter()
        .map(|e| (e.id.as_str(), e))
        .collect();
    let settlements_by_id: BTreeMap<&str, &Settlement> = state
        .settlements
        .iter()
        .map(|s| (s.id.as_str(), s))
        .collect();

    let group_filter = req
        .group_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let friend_filter = req
        .friend_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let query_lower = req
        .query
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| s.to_lowercase());

    // Reverse chronological while preserving newest-first order within identical timestamps.
    let mut items: Vec<ActivityItem> = state
        .activities
        .iter()
        .rev()
        .filter(|act| {
            if let Some(at) = req.activity_type {
                if act.activity_type != at {
                    return false;
                }
            }
            if let Some(gid) = group_filter {
                if act.group_id.as_deref() != Some(gid) {
                    return false;
                }
            }
            if let Some(fid) = friend_filter {
                let matches_actor = act.actor_id == fid;
                let matches_expense = act
                    .expense_id
                    .as_deref()
                    .and_then(|eid| expenses_by_id.get(eid).copied())
                    .map(|e| {
                        e.payers.iter().any(|p| p.user_id == fid)
                            || e.shares.iter().any(|s| s.user_id == fid)
                    })
                    .unwrap_or(false);
                let matches_settlement = act
                    .settlement_id
                    .as_deref()
                    .and_then(|sid| settlements_by_id.get(sid).copied())
                    .map(|s| s.from_user_id == fid || s.to_user_id == fid)
                    .unwrap_or(false);
                if !(matches_actor || matches_expense || matches_settlement) {
                    return false;
                }
            }
            if let Some(ref q) = query_lower {
                if !act.summary.to_lowercase().contains(q) {
                    return false;
                }
            }
            true
        })
        .cloned()
        .collect();

    items.sort_by(|a, b| b.timestamp.cmp(&a.timestamp));

    if let Some(limit) = req.limit {
        items.truncate(limit);
    }

    items
}
