use crate::currency::format_plain_decimal;
use crate::models::{
    parse_date, AppState, CoreError, ExportFileResponse, CURRENT_SCHEMA_VERSION,
};
use std::collections::{BTreeMap, BTreeSet};

/// Neutralizes CSV formula injection for spreadsheet apps while escaping per RFC 4180.
pub fn csv_escape(field: &str) -> String {
    let needs_formula_guard = field
        .chars()
        .next()
        .map(|ch| matches!(ch, '=' | '+' | '-' | '@' | '\t' | '\r' | '\n'))
        .unwrap_or(false);
    let safe = if needs_formula_guard {
        format!("'{field}")
    } else {
        field.to_string()
    };
    if safe.contains(',') || safe.contains('"') || safe.contains('\n') || safe.contains('\r') {
        let escaped = safe.replace('"', "\"\"");
        format!("\"{escaped}\"")
    } else {
        safe
    }
}

pub fn export_csv(
    state: &AppState,
    group_id: Option<&str>,
    include_deleted: bool,
) -> Result<ExportFileResponse, CoreError> {
    let user_names: BTreeMap<&str, &str> = state
        .users
        .iter()
        .map(|u| (u.id.as_str(), u.name.as_str()))
        .collect();
    let group_names: BTreeMap<&str, &str> = state
        .groups
        .iter()
        .map(|g| (g.id.as_str(), g.name.as_str()))
        .collect();

    let mut lines = Vec::new();
    let headers = [
        "Type",
        "Date",
        "Group",
        "Description",
        "Category",
        "Currency",
        "Total",
        "Paid By",
        "Shares",
        "Payment Method",
        "Notes",
        "Deleted",
    ];
    lines.push(headers.join(","));

    for exp in &state.expenses {
        if !include_deleted && exp.is_deleted {
            continue;
        }
        if let Some(gid) = group_id {
            if !gid.trim().is_empty() && exp.group_id.as_deref() != Some(gid.trim()) {
                continue;
            }
        }
        let gname = exp
            .group_id
            .as_deref()
            .and_then(|gid| group_names.get(gid).copied())
            .unwrap_or("Non-group");
        let total = format_plain_decimal(exp.total_minor, &exp.currency)?;
        let payers = exp
            .payers
            .iter()
            .map(|p| {
                let name = user_names.get(p.user_id.as_str()).copied().unwrap_or(&p.user_id);
                let amt = format_plain_decimal(p.paid_minor, &exp.currency).unwrap_or_default();
                format!("{name}: {amt}")
            })
            .collect::<Vec<_>>()
            .join("; ");
        let shares = exp
            .shares
            .iter()
            .map(|s| {
                let name = user_names.get(s.user_id.as_str()).copied().unwrap_or(&s.user_id);
                let amt = format_plain_decimal(s.owed_minor, &exp.currency).unwrap_or_default();
                format!("{name}: {amt}")
            })
            .collect::<Vec<_>>()
            .join("; ");

        let row = [
            csv_escape("expense"),
            csv_escape(&exp.date),
            csv_escape(gname),
            csv_escape(&exp.description),
            csv_escape(exp.category.as_str()),
            csv_escape(&exp.currency),
            csv_escape(&total),
            csv_escape(&payers),
            csv_escape(&shares),
            csv_escape(""),
            csv_escape(&exp.notes),
            csv_escape(if exp.is_deleted { "true" } else { "false" }),
        ];
        lines.push(row.join(","));
    }

    for st in &state.settlements {
        if !include_deleted && st.is_deleted {
            continue;
        }
        if let Some(gid) = group_id {
            if !gid.trim().is_empty() && st.group_id.as_deref() != Some(gid.trim()) {
                continue;
            }
        }
        let gname = st
            .group_id
            .as_deref()
            .and_then(|gid| group_names.get(gid).copied())
            .unwrap_or("Non-group");
        let total = format_plain_decimal(st.amount_minor, &st.currency)?;
        let from_name = user_names
            .get(st.from_user_id.as_str())
            .copied()
            .unwrap_or(&st.from_user_id);
        let to_name = user_names
            .get(st.to_user_id.as_str())
            .copied()
            .unwrap_or(&st.to_user_id);

        let row = [
            csv_escape("settlement"),
            csv_escape(&st.date),
            csv_escape(gname),
            csv_escape(&format!("{from_name} paid {to_name}")),
            csv_escape("settlement"),
            csv_escape(&st.currency),
            csv_escape(&total),
            csv_escape(from_name),
            csv_escape(to_name),
            csv_escape(st.payment_method.as_str()),
            csv_escape(&st.note),
            csv_escape(if st.is_deleted { "true" } else { "false" }),
        ];
        lines.push(row.join(","));
    }

    let filename = match group_id {
        Some(gid) if !gid.trim().is_empty() => format!("splitwise_group_{}.csv", sanitize_filename(gid)),
        _ => "splitwise_export.csv".to_string(),
    };

    Ok(ExportFileResponse {
        filename,
        mime_type: "text/csv".to_string(),
        content: lines.join("\r\n") + "\r\n",
    })
}

fn sanitize_filename(raw: &str) -> String {
    raw.chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect()
}

pub fn export_backup_json(state: &AppState) -> Result<ExportFileResponse, CoreError> {
    let content = serde_json::to_string_pretty(state)
        .map_err(|e| CoreError::Internal(format!("failed to serialize backup JSON: {e}")))?;
    Ok(ExportFileResponse {
        filename: "splitwise_backup.json".to_string(),
        mime_type: "application/json".to_string(),
        content,
    })
}

pub fn parse_and_validate_backup(json_content: &str) -> Result<AppState, CoreError> {
    let state: AppState = serde_json::from_str(json_content)
        .map_err(|e| CoreError::Import(format!("invalid backup JSON: {e}")))?;
    validate_state_integrity(&state)?;
    Ok(state)
}

pub fn validate_state_integrity(state: &AppState) -> Result<(), CoreError> {
    if state.schema_version != CURRENT_SCHEMA_VERSION {
        return Err(CoreError::Import(format!(
            "unsupported schema_version {}: expected {CURRENT_SCHEMA_VERSION}",
            state.schema_version
        )));
    }
    if state.users.is_empty() {
        return Err(CoreError::Import(
            "backup must contain at least one user".to_string(),
        ));
    }

    let mut user_ids = BTreeSet::new();
    let mut current_user_count = 0_usize;
    for u in &state.users {
        if u.id.trim().is_empty() || u.name.trim().is_empty() {
            return Err(CoreError::Import(
                "user id and name cannot be blank".to_string(),
            ));
        }
        if !user_ids.insert(u.id.clone()) {
            return Err(CoreError::Import(format!("duplicate user id '{}'", u.id)));
        }
        if u.is_current_user {
            current_user_count += 1;
        }
    }
    if current_user_count != 1 {
        return Err(CoreError::Import(format!(
            "backup must have exactly 1 current user, found {current_user_count}"
        )));
    }

    crate::currency::validate_supported_currency(&state.settings.default_currency)
        .map_err(|e| CoreError::Import(format!("backup settings currency invalid: {e}")))?;

    let mut group_ids = BTreeSet::new();
    for g in &state.groups {
        if g.id.trim().is_empty() || g.name.trim().is_empty() {
            return Err(CoreError::Import(
                "group id and name cannot be blank".to_string(),
            ));
        }
        if !group_ids.insert(g.id.clone()) {
            return Err(CoreError::Import(format!("duplicate group id '{}'", g.id)));
        }
        crate::currency::validate_supported_currency(&g.default_currency)
            .map_err(|e| CoreError::Import(format!("group '{}' currency invalid: {e}", g.id)))?;
        for mid in &g.member_ids {
            if !user_ids.contains(mid) {
                return Err(CoreError::Import(format!(
                    "group '{}' references unknown member '{mid}'",
                    g.id
                )));
            }
        }
    }

    let mut exp_ids = BTreeSet::new();
    for exp in &state.expenses {
        if !exp_ids.insert(exp.id.clone()) {
            return Err(CoreError::Import(format!(
                "duplicate expense id '{}'",
                exp.id
            )));
        }
        crate::currency::validate_supported_currency(&exp.currency)
            .map_err(|e| CoreError::Import(format!("expense '{}' currency invalid: {e}", exp.id)))?;
        parse_date(&exp.date)
            .map_err(|e| CoreError::Import(format!("expense '{}' has {e}", exp.id)))?;
        if let Some(ref gid) = exp.group_id {
            if !group_ids.contains(gid) {
                return Err(CoreError::Import(format!(
                    "expense '{}' references unknown group '{gid}'",
                    exp.id
                )));
            }
        }
        let paid_sum: i128 = exp.payers.iter().map(|p| {
            p.paid_minor as i128
        }).sum();
        let owed_sum: i128 = exp.shares.iter().map(|s| {
            s.owed_minor as i128
        }).sum();
        if exp.total_minor <= 0 || paid_sum != exp.total_minor as i128 || owed_sum != exp.total_minor as i128 {
            return Err(CoreError::Import(format!(
                "expense '{}' fails balance conservation (total={}, paid={paid_sum}, owed={owed_sum})",
                exp.id, exp.total_minor
            )));
        }
        let mut seen_payers = BTreeSet::new();
        for p in &exp.payers {
            if !seen_payers.insert(p.user_id.as_str()) {
                return Err(CoreError::Import(format!(
                    "expense '{}' has duplicate payer '{}'",
                    exp.id, p.user_id
                )));
            }
            if p.paid_minor < 0 {
                return Err(CoreError::Import(format!(
                    "expense '{}' has negative payer amount for '{}'",
                    exp.id, p.user_id
                )));
            }
            if !user_ids.contains(&p.user_id) {
                return Err(CoreError::Import(format!(
                    "expense '{}' references unknown payer '{}'",
                    exp.id, p.user_id
                )));
            }
        }
        let mut seen_shares = BTreeSet::new();
        for s in &exp.shares {
            if !seen_shares.insert(s.user_id.as_str()) {
                return Err(CoreError::Import(format!(
                    "expense '{}' has duplicate share user '{}'",
                    exp.id, s.user_id
                )));
            }
            if s.owed_minor < 0 {
                return Err(CoreError::Import(format!(
                    "expense '{}' has negative share amount for '{}'",
                    exp.id, s.user_id
                )));
            }
            if !user_ids.contains(&s.user_id) {
                return Err(CoreError::Import(format!(
                    "expense '{}' references unknown share user '{}'",
                    exp.id, s.user_id
                )));
            }
        }
        if let Some(ref receipt) = exp.itemized {
            let breakdown = crate::itemized::compute_itemized_breakdown(receipt)
                .map_err(|e| CoreError::Import(format!("expense '{}' invalid itemized receipt: {e}", exp.id)))?;
            if breakdown.total_minor != exp.total_minor {
                return Err(CoreError::Import(format!(
                    "expense '{}' itemized total ({}) != total_minor ({})",
                    exp.id, breakdown.total_minor, exp.total_minor
                )));
            }
        }
    }

    let mut st_ids = BTreeSet::new();
    for st in &state.settlements {
        if !st_ids.insert(st.id.clone()) {
            return Err(CoreError::Import(format!(
                "duplicate settlement id '{}'",
                st.id
            )));
        }
        crate::currency::validate_supported_currency(&st.currency)
            .map_err(|e| CoreError::Import(format!("settlement '{}' currency invalid: {e}", st.id)))?;
        parse_date(&st.date)
            .map_err(|e| CoreError::Import(format!("settlement '{}' has {e}", st.id)))?;
        if st.amount_minor <= 0 {
            return Err(CoreError::Import(format!(
                "settlement '{}' amount_minor must be > 0",
                st.id
            )));
        }
        if !user_ids.contains(&st.from_user_id) || !user_ids.contains(&st.to_user_id) {
            return Err(CoreError::Import(format!(
                "settlement '{}' references unknown user",
                st.id
            )));
        }
        if st.from_user_id == st.to_user_id {
            return Err(CoreError::Import(format!(
                "settlement '{}' cannot have identical sender and receiver",
                st.id
            )));
        }
        if let Some(ref gid) = st.group_id {
            if !group_ids.contains(gid) {
                return Err(CoreError::Import(format!(
                    "settlement '{}' references unknown group '{gid}'",
                    st.id
                )));
            }
        }
    }

    let mut rule_ids = BTreeSet::new();
    for rule in &state.recurring_rules {
        if !rule_ids.insert(rule.id.clone()) {
            return Err(CoreError::Import(format!(
                "duplicate recurring rule id '{}'",
                rule.id
            )));
        }
        crate::currency::validate_supported_currency(&rule.currency)
            .map_err(|e| CoreError::Import(format!("recurring rule '{}' currency invalid: {e}", rule.id)))?;
        parse_date(&rule.start_date)
            .map_err(|e| CoreError::Import(format!("recurring rule '{}' start_date has {e}", rule.id)))?;
        parse_date(&rule.next_due_date)
            .map_err(|e| CoreError::Import(format!("recurring rule '{}' next_due_date has {e}", rule.id)))?;
        if let Some(ref end_d) = rule.end_date {
            parse_date(end_d)
                .map_err(|e| CoreError::Import(format!("recurring rule '{}' end_date has {e}", rule.id)))?;
        }
        if let Some(ref last_d) = rule.last_generated_date {
            parse_date(last_d)
                .map_err(|e| CoreError::Import(format!("recurring rule '{}' last_generated_date has {e}", rule.id)))?;
        }
        if let Some(ref gid) = rule.group_id {
            if !group_ids.contains(gid) {
                return Err(CoreError::Import(format!(
                    "recurring rule '{}' references unknown group '{gid}'",
                    rule.id
                )));
            }
        }
        if rule.anchor_day == 0 || rule.anchor_day > 31 {
            return Err(CoreError::Import(format!(
                "recurring rule '{}' has invalid anchor_day {}",
                rule.id, rule.anchor_day
            )));
        }
        if rule.total_minor <= 0 {
            return Err(CoreError::Import(format!(
                "recurring rule '{}' total_minor must be > 0",
                rule.id
            )));
        }
        for p in &rule.payers {
            if !user_ids.contains(&p.user_id) {
                return Err(CoreError::Import(format!(
                    "recurring rule '{}' references unknown payer '{}'",
                    rule.id, p.user_id
                )));
            }
        }
        crate::splits::validate_and_normalize_payers(&rule.payers, rule.total_minor, &rule.currency)
            .map_err(|e| CoreError::Import(format!("recurring rule '{}' invalid payers: {e}", rule.id)))?;
        let computed = crate::splits::compute_shares(rule.total_minor, &rule.split_input, &rule.currency)
            .map_err(|e| CoreError::Import(format!("recurring rule '{}' invalid split: {e}", rule.id)))?;
        for s in &computed.shares {
            if !user_ids.contains(&s.user_id) {
                return Err(CoreError::Import(format!(
                    "recurring rule '{}' references unknown participant '{}'",
                    rule.id, s.user_id
                )));
            }
        }
    }

    let mut budget_categories = BTreeSet::new();
    for budget in &state.budgets {
        crate::currency::validate_supported_currency(&budget.currency)
            .map_err(|e| CoreError::Import(format!("budget '{}' currency invalid: {e}", budget.id)))?;
        if budget.amount_minor <= 0 {
            return Err(CoreError::Import(format!(
                "budget '{}' amount_minor must be > 0",
                budget.id
            )));
        }
        if !budget_categories.insert(budget.category) {
            return Err(CoreError::Import(format!(
                "budget '{}' repeats a category",
                budget.id
            )));
        }
    }

    match state.fx_rates.rates.get("USD").copied() {
        Some(rate) if (rate - 1.0).abs() <= f64::EPSILON => {}
        _ => {
            return Err(CoreError::Import(
                "backup fx_rates must contain base currency USD with rate 1.0".to_string(),
            ));
        }
    }
    for (cur, &rate) in &state.fx_rates.rates {
        if !rate.is_finite() || rate <= 0.0 {
            return Err(CoreError::Import(format!(
                "backup contains invalid FX rate for '{cur}'"
            )));
        }
    }

    Ok(())
}
