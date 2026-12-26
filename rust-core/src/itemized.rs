use crate::models::{CoreError, ItemizedBreakdown, ItemizedReceiptInput, ItemizedUserBreakdown};
use crate::splits::{distribute_equal_rotated, distribute_proportional};
use std::collections::BTreeMap;

/// Computes exact per-user itemized receipt splits with tax, tip, and discount
/// prorated via largest-remainder (`i128` arithmetic).
///
/// Conservation guarantees:
/// - `sum(per_user.items_minor) == subtotal_minor`
/// - `sum(per_user.tax_minor) == tax_minor`
/// - `sum(per_user.tip_minor) == tip_minor`
/// - `sum(per_user.discount_minor) == discount_minor`
/// - `sum(per_user.total_minor) == subtotal_minor + tax_minor + tip_minor - discount_minor`
/// - Every user's `total_minor >= 0`
pub fn compute_itemized_breakdown(
    receipt: &ItemizedReceiptInput,
) -> Result<ItemizedBreakdown, CoreError> {
    if receipt.items.is_empty() {
        return Err(CoreError::InvalidSplit(
            "itemized receipt must contain at least one line item".to_string(),
        ));
    }
    if receipt.tax_minor < 0 {
        return Err(CoreError::InvalidSplit(
            "tax_minor cannot be negative".to_string(),
        ));
    }
    if receipt.tip_minor < 0 {
        return Err(CoreError::InvalidSplit(
            "tip_minor cannot be negative".to_string(),
        ));
    }
    if receipt.discount_minor < 0 {
        return Err(CoreError::InvalidSplit(
            "discount_minor cannot be negative".to_string(),
        ));
    }

    let mut subtotal_i128: i128 = 0;
    let mut item_totals_by_user: BTreeMap<String, i64> = BTreeMap::new();

    for (idx, item) in receipt.items.iter().enumerate() {
        if item.name.trim().is_empty() {
            return Err(CoreError::InvalidSplit(format!(
                "line item #{} name cannot be blank",
                idx + 1
            )));
        }
        if item.quantity <= 0 {
            return Err(CoreError::InvalidSplit(format!(
                "line item '{}' quantity must be >= 1",
                item.name
            )));
        }
        if item.amount_minor < 0 {
            return Err(CoreError::InvalidSplit(format!(
                "line item '{}' amount_minor cannot be negative",
                item.name
            )));
        }
        subtotal_i128 += item.amount_minor as i128;
        if subtotal_i128 > i64::MAX as i128 {
            return Err(CoreError::InvalidSplit(
                "itemized subtotal overflows i64".to_string(),
            ));
        }

        let per_person = distribute_equal_rotated(item.amount_minor, &item.assigned_user_ids, idx)?;
        for (uid, share) in per_person {
            let entry = item_totals_by_user.entry(uid).or_insert(0);
            *entry = entry.checked_add(share).ok_or_else(|| {
                CoreError::InvalidSplit("itemized user subtotal overflows i64".to_string())
            })?;
        }
    }

    let subtotal_minor = subtotal_i128 as i64;
    if subtotal_minor <= 0 {
        return Err(CoreError::InvalidSplit(
            "itemized subtotal must be > 0".to_string(),
        ));
    }

    let gross_i128 = subtotal_i128 + receipt.tax_minor as i128 + receipt.tip_minor as i128;
    if gross_i128 > i64::MAX as i128 {
        return Err(CoreError::InvalidSplit(
            "itemized gross total overflows i64".to_string(),
        ));
    }
    let gross_minor = gross_i128 as i64;

    if receipt.discount_minor as i128 > gross_i128 {
        return Err(CoreError::InvalidSplit(format!(
            "discount_minor ({}) cannot exceed subtotal + tax + tip ({gross_minor})",
            receipt.discount_minor
        )));
    }
    let net_total_minor = gross_minor - receipt.discount_minor;
    if net_total_minor <= 0 {
        return Err(CoreError::InvalidSplit(
            "itemized net total after discount must be > 0".to_string(),
        ));
    }

    let subtotal_weights: Vec<(String, i64)> = item_totals_by_user
        .iter()
        .map(|(uid, amt)| (uid.clone(), *amt))
        .collect();

    let tax_shares = if receipt.tax_minor > 0 {
        distribute_proportional(receipt.tax_minor, &subtotal_weights)?
    } else {
        subtotal_weights
            .iter()
            .map(|(uid, _)| (uid.clone(), 0_i64))
            .collect()
    };

    let tip_shares = if receipt.tip_minor > 0 {
        distribute_proportional(receipt.tip_minor, &subtotal_weights)?
    } else {
        subtotal_weights
            .iter()
            .map(|(uid, _)| (uid.clone(), 0_i64))
            .collect()
    };

    let mut tax_map: BTreeMap<String, i64> = tax_shares.into_iter().collect();
    let mut tip_map: BTreeMap<String, i64> = tip_shares.into_iter().collect();

    // Prorate discount against each user's gross (items + tax + tip) so every
    // user's final share is mathematically guaranteed to remain >= 0.
    let gross_weights: Vec<(String, i64)> = item_totals_by_user
        .iter()
        .map(|(uid, &items_amt)| {
            let tax_amt = tax_map.get(uid).copied().unwrap_or(0);
            let tip_amt = tip_map.get(uid).copied().unwrap_or(0);
            (uid.clone(), items_amt + tax_amt + tip_amt)
        })
        .collect();

    let discount_shares = if receipt.discount_minor > 0 {
        distribute_proportional(receipt.discount_minor, &gross_weights)?
    } else {
        gross_weights
            .iter()
            .map(|(uid, _)| (uid.clone(), 0_i64))
            .collect()
    };
    let mut discount_map: BTreeMap<String, i64> = discount_shares.into_iter().collect();

    let mut per_user = Vec::with_capacity(item_totals_by_user.len());
    let mut check_total: i128 = 0;
    for (uid, items_minor) in item_totals_by_user {
        let tax_minor = tax_map.remove(&uid).unwrap_or(0);
        let tip_minor = tip_map.remove(&uid).unwrap_or(0);
        let discount_minor = discount_map.remove(&uid).unwrap_or(0);
        let total_minor = items_minor + tax_minor + tip_minor - discount_minor;
        if total_minor < 0 {
            return Err(CoreError::Internal(format!(
                "itemized breakdown produced negative share for '{uid}'"
            )));
        }
        check_total += total_minor as i128;
        per_user.push(ItemizedUserBreakdown {
            user_id: uid,
            items_minor,
            tax_minor,
            tip_minor,
            discount_minor,
            total_minor,
        });
    }

    if check_total != net_total_minor as i128 {
        return Err(CoreError::Internal(format!(
            "itemized breakdown invariant violated: {check_total} != {net_total_minor}"
        )));
    }

    Ok(ItemizedBreakdown {
        subtotal_minor,
        tax_minor: receipt.tax_minor,
        tip_minor: receipt.tip_minor,
        discount_minor: receipt.discount_minor,
        total_minor: net_total_minor,
        per_user,
    })
}
