use crate::currency::format_minor_amount;
use crate::itemized::compute_itemized_breakdown;
use crate::models::{
    CoreError, ExpensePayer, ExpenseShare, ItemizedBreakdown, ItemizedReceiptInput, SplitInput,
    SplitMode,
};
use std::collections::BTreeSet;

pub const BASIS_POINTS_TOTAL: i128 = 10_000;

pub fn validate_and_normalize_payers(
    payers: &[ExpensePayer],
    total_minor: i64,
    currency: &str,
) -> Result<Vec<ExpensePayer>, CoreError> {
    if total_minor <= 0 {
        return Err(CoreError::InvalidInput("Enter an amount above 0".to_string()));
    }
    if payers.is_empty() {
        return Err(CoreError::InvalidSplit(
            "Choose who paid".to_string(),
        ));
    }

    let mut seen = BTreeSet::new();
    let mut sum: i128 = 0;
    let mut normalized = Vec::with_capacity(payers.len());

    for payer in payers {
        let uid = payer.user_id.trim();
        if uid.is_empty() {
            return Err(CoreError::InvalidSplit(
                "payer user_id cannot be blank".to_string(),
            ));
        }
        if !seen.insert(uid.to_string()) {
            return Err(CoreError::InvalidSplit(format!(
                "duplicate payer user_id '{uid}'"
            )));
        }
        if payer.paid_minor < 0 {
            return Err(CoreError::InvalidSplit("Amounts cannot be below 0".to_string()));
        }
        sum += payer.paid_minor as i128;
        if payer.paid_minor > 0 {
            normalized.push(ExpensePayer {
                user_id: uid.to_string(),
                paid_minor: payer.paid_minor,
            });
        }
    }

    if sum != total_minor as i128 {
        return Err(gap(sum as i128, total_minor, currency, "still to be paid by someone"));
    }
    if normalized.is_empty() {
        return Err(CoreError::InvalidSplit(
            "Choose who paid".to_string(),
        ));
    }

    normalized.sort_by(|a, b| a.user_id.cmp(&b.user_id));
    Ok(normalized)
}

/// Distributes `total_minor` equally across `user_ids`, sorting by `user_id` ascending
/// and adding `+1` minor unit to the first `rem` entries starting at `rotation_offset % n`.
pub fn distribute_equal_rotated(
    total_minor: i64,
    user_ids: &[String],
    rotation_offset: usize,
) -> Result<Vec<(String, i64)>, CoreError> {
    if total_minor < 0 {
        return Err(CoreError::InvalidSplit(
            "cannot distribute a negative amount equally".to_string(),
        ));
    }
    let mut sorted = ensure_unique_non_empty_ids(user_ids, "participant")?;
    sorted.sort();
    let n = sorted.len();
    let n_i128 = n as i128;
    let total_i128 = total_minor as i128;
    let base = total_i128 / n_i128;
    let rem = (total_i128 % n_i128) as usize;
    let start = rotation_offset % n;

    let mut out: Vec<(String, i64)> = sorted
        .into_iter()
        .map(|uid| (uid, base as i64))
        .collect();

    for step in 0..rem {
        let idx = (start + step) % n;
        out[idx].1 += 1;
    }

    verify_sum(&out, total_minor)?;
    Ok(out)
}

pub fn distribute_equal(
    total_minor: i64,
    user_ids: &[String],
) -> Result<Vec<(String, i64)>, CoreError> {
    distribute_equal_rotated(total_minor, user_ids, 0)
}

/// Largest-remainder (Hamilton) proportional distribution using exact `i128` arithmetic.
/// Ties in remainder are broken deterministically by `user_id` ascending.
pub fn distribute_proportional(
    total_minor: i64,
    weighted: &[(String, i64)],
) -> Result<Vec<(String, i64)>, CoreError> {
    if total_minor < 0 {
        return Err(CoreError::InvalidSplit(
            "cannot distribute a negative amount proportionally".to_string(),
        ));
    }
    if weighted.is_empty() {
        return Err(CoreError::InvalidSplit(
            "Choose at least one person".to_string(),
        ));
    }

    let mut seen = BTreeSet::new();
    let mut entries: Vec<(String, i64)> = Vec::with_capacity(weighted.len());
    let mut total_weight: i128 = 0;

    for (raw_uid, w) in weighted {
        let uid = raw_uid.trim();
        if uid.is_empty() {
            return Err(CoreError::InvalidSplit(
                "participant user_id cannot be blank".to_string(),
            ));
        }
        if !seen.insert(uid.to_string()) {
            return Err(CoreError::InvalidSplit(format!(
                "duplicate participant user_id '{uid}'"
            )));
        }
        if *w < 0 {
            return Err(CoreError::InvalidSplit("Amounts cannot be below 0".to_string()));
        }
        total_weight += *w as i128;
        entries.push((uid.to_string(), *w));
    }

    if total_weight <= 0 {
        return Err(CoreError::InvalidSplit(
            "Give at least one person a share".to_string(),
        ));
    }

    entries.sort_by(|a, b| a.0.cmp(&b.0));

    let total_i128 = total_minor as i128;
    let mut floor_sum: i128 = 0;
    let mut rows: Vec<(String, i64, i128)> = Vec::with_capacity(entries.len());

    for (uid, w) in entries {
        let numerator = total_i128 * (w as i128);
        let q = numerator / total_weight;
        let r = numerator % total_weight;
        floor_sum += q;
        rows.push((uid, q as i64, r));
    }

    let leftover_i128 = total_i128 - floor_sum;
    if leftover_i128 < 0 || leftover_i128 > rows.len() as i128 {
        return Err(CoreError::Internal(
            "proportional distribution remainder out of bounds".to_string(),
        ));
    }
    let leftover = leftover_i128 as usize;

    let mut order: Vec<usize> = (0..rows.len()).collect();
    order.sort_by(|&a, &b| {
        rows[b]
            .2
            .cmp(&rows[a].2)
            .then_with(|| rows[a].0.cmp(&rows[b].0))
    });

    for &idx in order.iter().take(leftover) {
        rows[idx].1 += 1;
    }

    let out: Vec<(String, i64)> = rows.into_iter().map(|(uid, amt, _)| (uid, amt)).collect();
    verify_sum(&out, total_minor)?;
    Ok(out)
}

pub struct ComputedSplit {
    pub split_mode: SplitMode,
    pub shares: Vec<ExpenseShare>,
    pub itemized: Option<ItemizedReceiptInput>,
    pub itemized_breakdown: Option<ItemizedBreakdown>,
}

pub fn compute_shares(
    total_minor: i64,
    split_input: &SplitInput,
    currency: &str,
) -> Result<ComputedSplit, CoreError> {
    if total_minor <= 0 {
        return Err(CoreError::InvalidInput("Enter an amount above 0".to_string()));
    }

    match split_input {
        SplitInput::Equal { participant_ids } => {
            let dist = distribute_equal(total_minor, participant_ids)?;
            let shares = dist
                .into_iter()
                .map(|(user_id, owed_minor)| ExpenseShare {
                    user_id,
                    owed_minor,
                    percent_bp: None,
                    weight: None,
                    adjustment_minor: None,
                })
                .collect();
            Ok(ComputedSplit {
                split_mode: SplitMode::Equal,
                shares,
                itemized: None,
                itemized_breakdown: None,
            })
        }
        SplitInput::Exact { items } => {
            if items.is_empty() {
                return Err(CoreError::InvalidSplit(
                    "Choose at least one person".to_string(),
                ));
            }
            let mut seen = BTreeSet::new();
            let mut sum: i128 = 0;
            let mut shares = Vec::with_capacity(items.len());
            for item in items {
                let uid = item.user_id.trim();
                if uid.is_empty() {
                    return Err(CoreError::InvalidSplit(
                        "exact split user_id cannot be blank".to_string(),
                    ));
                }
                if !seen.insert(uid.to_string()) {
                    return Err(CoreError::InvalidSplit(format!(
                        "duplicate participant user_id '{uid}' in exact split"
                    )));
                }
                if item.amount_minor < 0 {
                    return Err(CoreError::InvalidSplit("Amounts cannot be below 0".to_string()));
                }
                sum += item.amount_minor as i128;
                shares.push(ExpenseShare {
                    user_id: uid.to_string(),
                    owed_minor: item.amount_minor,
                    percent_bp: None,
                    weight: None,
                    adjustment_minor: None,
                });
            }
            if sum != total_minor as i128 {
                return Err(gap(sum, total_minor, currency, "left to split"));
            }
            shares.sort_by(|a, b| a.user_id.cmp(&b.user_id));
            Ok(ComputedSplit {
                split_mode: SplitMode::Exact,
                shares,
                itemized: None,
                itemized_breakdown: None,
            })
        }
        SplitInput::Percent { items } => {
            if items.is_empty() {
                return Err(CoreError::InvalidSplit(
                    "Choose at least one person".to_string(),
                ));
            }
            let mut seen = BTreeSet::new();
            let mut bp_sum: i128 = 0;
            let mut weighted = Vec::with_capacity(items.len());
            for item in items {
                let uid = item.user_id.trim();
                if uid.is_empty() {
                    return Err(CoreError::InvalidSplit(
                        "percent split user_id cannot be blank".to_string(),
                    ));
                }
                if !seen.insert(uid.to_string()) {
                    return Err(CoreError::InvalidSplit(format!(
                        "duplicate participant user_id '{uid}' in percent split"
                    )));
                }
                if item.percent_bp < 0 || item.percent_bp as i128 > BASIS_POINTS_TOTAL {
                    return Err(CoreError::InvalidSplit("Each percentage must be between 0 and 100".to_string()));
                }
                bp_sum += item.percent_bp as i128;
                weighted.push((uid.to_string(), item.percent_bp));
            }
            if bp_sum != BASIS_POINTS_TOTAL {
                let gap = (BASIS_POINTS_TOTAL - bp_sum).abs() as f64 / 100.0;
                let which = if bp_sum < BASIS_POINTS_TOTAL { "left to split" } else { "too much" };
                return Err(CoreError::InvalidSplit(format!("{gap}% {which}")));
            }
            weighted.sort_by(|a, b| a.0.cmp(&b.0));
            let dist = distribute_proportional(total_minor, &weighted)?;
            let shares = dist
                .into_iter()
                .zip(weighted.into_iter())
                .map(|((user_id, owed_minor), (_, bp))| ExpenseShare {
                    user_id,
                    owed_minor,
                    percent_bp: Some(bp),
                    weight: None,
                    adjustment_minor: None,
                })
                .collect();
            Ok(ComputedSplit {
                split_mode: SplitMode::Percent,
                shares,
                itemized: None,
                itemized_breakdown: None,
            })
        }
        SplitInput::Shares { items } => {
            if items.is_empty() {
                return Err(CoreError::InvalidSplit(
                    "Choose at least one person".to_string(),
                ));
            }
            let mut seen = BTreeSet::new();
            let mut weighted = Vec::with_capacity(items.len());
            for item in items {
                let uid = item.user_id.trim();
                if uid.is_empty() {
                    return Err(CoreError::InvalidSplit(
                        "shares split user_id cannot be blank".to_string(),
                    ));
                }
                if !seen.insert(uid.to_string()) {
                    return Err(CoreError::InvalidSplit(format!(
                        "duplicate participant user_id '{uid}' in shares split"
                    )));
                }
                if item.weight < 0 {
                    return Err(CoreError::InvalidSplit("Amounts cannot be below 0".to_string()));
                }
                weighted.push((uid.to_string(), item.weight));
            }
            weighted.sort_by(|a, b| a.0.cmp(&b.0));
            let dist = distribute_proportional(total_minor, &weighted)?;
            let shares = dist
                .into_iter()
                .zip(weighted.into_iter())
                .map(|((user_id, owed_minor), (_, w))| ExpenseShare {
                    user_id,
                    owed_minor,
                    percent_bp: None,
                    weight: Some(w),
                    adjustment_minor: None,
                })
                .collect();
            Ok(ComputedSplit {
                split_mode: SplitMode::Shares,
                shares,
                itemized: None,
                itemized_breakdown: None,
            })
        }
        SplitInput::Adjustment { items } => {
            if items.is_empty() {
                return Err(CoreError::InvalidSplit(
                    "Choose at least one person".to_string(),
                ));
            }
            let mut seen = BTreeSet::new();
            let mut adj_sum: i128 = 0;
            let mut entries: Vec<(String, i64)> = Vec::with_capacity(items.len());
            for item in items {
                let uid = item.user_id.trim();
                if uid.is_empty() {
                    return Err(CoreError::InvalidSplit(
                        "adjustment split user_id cannot be blank".to_string(),
                    ));
                }
                if !seen.insert(uid.to_string()) {
                    return Err(CoreError::InvalidSplit(format!(
                        "duplicate participant user_id '{uid}' in adjustment split"
                    )));
                }
                adj_sum += item.adjustment_minor as i128;
                entries.push((uid.to_string(), item.adjustment_minor));
            }
            let remaining_i128 = (total_minor as i128) - adj_sum;
            if remaining_i128 < 0 {
                return Err(CoreError::InvalidSplit(format!(
                    "The adjustments are {} more than the total",
                    format_minor_amount(clamp(-remaining_i128), currency)
                )));
            }
            if remaining_i128 > i64::MAX as i128 {
                return Err(CoreError::InvalidSplit(
                    "remaining amount after adjustments overflows i64".to_string(),
                ));
            }
            entries.sort_by(|a, b| a.0.cmp(&b.0));
            let ids: Vec<String> = entries.iter().map(|(uid, _)| uid.clone()).collect();
            let base_dist = distribute_equal(remaining_i128 as i64, &ids)?;

            let mut shares = Vec::with_capacity(entries.len());
            let mut final_sum: i128 = 0;
            for ((uid, base_minor), (_, adj_minor)) in
                base_dist.into_iter().zip(entries.into_iter())
            {
                let owed_i128 = (base_minor as i128) + (adj_minor as i128);
                if owed_i128 < 0 {
                    return Err(CoreError::InvalidSplit(
                        "One of the adjustments leaves someone with less than nothing to pay".to_string(),
                    ));
                }
                if owed_i128 > i64::MAX as i128 {
                    return Err(CoreError::InvalidSplit(format!(
                        "adjustment for '{uid}' overflows i64"
                    )));
                }
                let owed = owed_i128 as i64;
                final_sum += owed as i128;
                shares.push(ExpenseShare {
                    user_id: uid,
                    owed_minor: owed,
                    percent_bp: None,
                    weight: None,
                    adjustment_minor: Some(adj_minor),
                });
            }
            if final_sum != total_minor as i128 {
                return Err(CoreError::Internal(format!(
                    "adjustment split invariant failed: {final_sum} != {total_minor}"
                )));
            }
            Ok(ComputedSplit {
                split_mode: SplitMode::Adjustment,
                shares,
                itemized: None,
                itemized_breakdown: None,
            })
        }
        SplitInput::Itemized { receipt } => {
            let breakdown = compute_itemized_breakdown(receipt)?;
            if breakdown.total_minor != total_minor {
                return Err(CoreError::InvalidSplit(format!(
                    "itemized receipt net total ({}) does not match expense total_minor ({total_minor})",
                    breakdown.total_minor
                )));
            }
            let shares = breakdown
                .per_user
                .iter()
                .map(|row| ExpenseShare {
                    user_id: row.user_id.clone(),
                    owed_minor: row.total_minor,
                    percent_bp: None,
                    weight: None,
                    adjustment_minor: None,
                })
                .collect();
            Ok(ComputedSplit {
                split_mode: SplitMode::Itemized,
                shares,
                itemized: Some(receipt.clone()),
                itemized_breakdown: Some(breakdown),
            })
        }
    }
}

pub fn ensure_unique_non_empty_ids(
    ids: &[String],
    label: &str,
) -> Result<Vec<String>, CoreError> {
    if ids.is_empty() {
        return Err(CoreError::InvalidSplit(format!(
            "Choose at least one {label}"
        )));
    }
    let mut seen = BTreeSet::new();
    let mut out = Vec::with_capacity(ids.len());
    for raw in ids {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Err(CoreError::InvalidSplit(format!(
                "{label} user_id cannot be blank"
            )));
        }
        if !seen.insert(trimmed.to_string()) {
            return Err(CoreError::InvalidSplit(format!(
                "duplicate {label} user_id '{trimmed}'"
            )));
        }
        out.push(trimmed.to_string());
    }
    Ok(out)
}

fn verify_sum(rows: &[(String, i64)], expected: i64) -> Result<(), CoreError> {
    let actual: i128 = rows.iter().map(|(_, amt)| *amt as i128).sum();
    if actual != expected as i128 {
        return Err(CoreError::Internal(format!(
            "split distribution invariant violated: {actual} != {expected}"
        )));
    }
    Ok(())
}

/// "₹50.00 left to split", or how much too much it is.
fn gap(sum: i128, total_minor: i64, currency: &str, left: &str) -> CoreError {
    let missing = total_minor as i128 - sum;
    let amount = format_minor_amount(clamp(missing.abs()), currency);
    CoreError::InvalidSplit(if missing > 0 { format!("{amount} {left}") } else { format!("{amount} too much") })
}

fn clamp(minor: i128) -> i64 {
    minor.min(i64::MAX as i128) as i64
}
