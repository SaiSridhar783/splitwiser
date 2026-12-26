use crate::analytics::compute_insights;
use crate::models::{AppState, Budget, BudgetStatus, CoreError, InsightsRequest, parse_date};
use crate::recurrence::days_in_month;

/// Reports each budget against your own share of spending in `month` (`YYYY-MM`),
/// converted into the budget's currency.
pub fn budget_statuses(state: &AppState, month: &str) -> Result<Vec<BudgetStatus>, CoreError> {
    let month = month.trim();
    let first = parse_date(&format!("{month}-01"))
        .map_err(|_| CoreError::InvalidInput(format!("invalid month '{month}', expected YYYY-MM")))?;
    let last_day = days_in_month(chrono::Datelike::year(&first), chrono::Datelike::month(&first));

    let mut statuses = state
        .budgets
        .iter()
        .map(|budget| budget_status(state, budget, month, last_day))
        .collect::<Result<Vec<_>, _>>()?;
    // Overall budget first, then the categories closest to their limit.
    statuses.sort_by(|a, b| {
        a.budget
            .category
            .is_some()
            .cmp(&b.budget.category.is_some())
            .then_with(|| b.used_bp.cmp(&a.used_bp))
    });
    Ok(statuses)
}

fn budget_status(
    state: &AppState,
    budget: &Budget,
    month: &str,
    last_day: u32,
) -> Result<BudgetStatus, CoreError> {
    let insights = compute_insights(
        state,
        &InsightsRequest {
            group_id: None,
            currency: Some(budget.currency.clone()),
            start_date: Some(format!("{month}-01")),
            end_date: Some(format!("{month}-{last_day:02}")),
        },
    )?;
    let spent = match budget.category {
        None => insights.your_total_share_minor,
        Some(category) => insights
            .category_breakdown
            .iter()
            .find(|item| item.category == category)
            .map(|item| item.your_share_minor)
            .unwrap_or(0),
    };
    let used_bp = (spent as i128) * 10_000 / (budget.amount_minor.max(1) as i128);
    Ok(BudgetStatus {
        budget: budget.clone(),
        month: month.to_string(),
        spent_minor: spent,
        remaining_minor: budget.amount_minor.saturating_sub(spent),
        used_bp: used_bp.min(i64::MAX as i128) as i64,
    })
}
