use splitwise_core_engine::itemized::compute_itemized_breakdown;
use splitwise_core_engine::models::{
    AdjustmentSplitItem, ExactSplitItem, ExpensePayer, ItemizedLineItemInput,
    ItemizedReceiptInput, PercentSplitItem, SharesSplitItem, SplitInput, SplitMode,
};
use splitwise_core_engine::splits::{compute_shares, validate_and_normalize_payers};

#[test]
fn equal_split_conserves_exact_pennies_deterministically() {
    let input = SplitInput::Equal {
        participant_ids: vec!["u_c".into(), "u_a".into(), "u_b".into()],
    };
    let out = compute_shares(1000, &input, "INR").expect("equal split should succeed");
    assert_eq!(out.split_mode, SplitMode::Equal);
    let sum: i64 = out.shares.iter().map(|s| s.owed_minor).sum();
    assert_eq!(sum, 1000);
    // Sorted by user_id ascending: u_a gets remainder +1 penny.
    assert_eq!(out.shares[0].user_id, "u_a");
    assert_eq!(out.shares[0].owed_minor, 334);
    assert_eq!(out.shares[1].user_id, "u_b");
    assert_eq!(out.shares[1].owed_minor, 333);
    assert_eq!(out.shares[2].user_id, "u_c");
    assert_eq!(out.shares[2].owed_minor, 333);
}

#[test]
fn exact_split_validates_sum_and_rejects_mismatch() {
    let ok = SplitInput::Exact {
        items: vec![
            ExactSplitItem {
                user_id: "u_b".into(),
                amount_minor: 601,
            },
            ExactSplitItem {
                user_id: "u_a".into(),
                amount_minor: 399,
            },
        ],
    };
    let out = compute_shares(1000, &ok, "INR").expect("exact split should match");
    assert_eq!(out.shares.iter().map(|s| s.owed_minor).sum::<i64>(), 1000);

    let bad = SplitInput::Exact {
        items: vec![
            ExactSplitItem {
                user_id: "u_b".into(),
                amount_minor: 600,
            },
            ExactSplitItem {
                user_id: "u_a".into(),
                amount_minor: 399,
            },
        ],
    };
    assert!(compute_shares(1000, &bad, "INR").is_err());
}

#[test]
fn percent_split_handles_thirds_and_rejects_non_100() {
    let thirds = SplitInput::Percent {
        items: vec![
            PercentSplitItem {
                user_id: "u_1".into(),
                percent_bp: 3333,
            },
            PercentSplitItem {
                user_id: "u_2".into(),
                percent_bp: 3333,
            },
            PercentSplitItem {
                user_id: "u_3".into(),
                percent_bp: 3334,
            },
        ],
    };
    let out = compute_shares(10_000, &thirds, "INR").expect("percent split should succeed");
    let sum: i64 = out.shares.iter().map(|s| s.owed_minor).sum();
    assert_eq!(sum, 10_000);

    let invalid = SplitInput::Percent {
        items: vec![
            PercentSplitItem {
                user_id: "u_1".into(),
                percent_bp: 5000,
            },
            PercentSplitItem {
                user_id: "u_2".into(),
                percent_bp: 4999,
            },
        ],
    };
    assert!(compute_shares(1000, &invalid, "INR").is_err());
}

#[test]
fn shares_split_proportional_with_zero_weight_safe() {
    let input = SplitInput::Shares {
        items: vec![
            SharesSplitItem {
                user_id: "u_a".into(),
                weight: 2,
            },
            SharesSplitItem {
                user_id: "u_b".into(),
                weight: 1,
            },
            SharesSplitItem {
                user_id: "u_c".into(),
                weight: 0,
            },
        ],
    };
    let out = compute_shares(100, &input, "INR").expect("shares split should succeed");
    assert_eq!(out.shares.iter().map(|s| s.owed_minor).sum::<i64>(), 100);
    assert_eq!(out.shares[0].owed_minor, 67);
    assert_eq!(out.shares[1].owed_minor, 33);
    assert_eq!(out.shares[2].owed_minor, 0);
}

#[test]
fn adjustment_split_handles_signed_deltas_and_guards_negative_share() {
    let input = SplitInput::Adjustment {
        items: vec![
            AdjustmentSplitItem {
                user_id: "u_a".into(),
                adjustment_minor: 500,
            },
            AdjustmentSplitItem {
                user_id: "u_b".into(),
                adjustment_minor: -200,
            },
            AdjustmentSplitItem {
                user_id: "u_c".into(),
                adjustment_minor: 0,
            },
        ],
    };
    // remaining = 1000 - 300 = 700 -> base = [234, 233, 233] -> [734, 33, 233]
    let out = compute_shares(1000, &input, "INR").expect("adjustment split should succeed");
    assert_eq!(out.shares.iter().map(|s| s.owed_minor).sum::<i64>(), 1000);
    assert_eq!(out.shares[0].owed_minor, 734);
    assert_eq!(out.shares[1].owed_minor, 33);
    assert_eq!(out.shares[2].owed_minor, 233);

    let too_negative = SplitInput::Adjustment {
        items: vec![
            AdjustmentSplitItem {
                user_id: "u_a".into(),
                adjustment_minor: -500,
            },
            AdjustmentSplitItem {
                user_id: "u_b".into(),
                adjustment_minor: 0,
            },
        ],
    };
    // remaining = 1000 - (-500) = 1500 -> base 750 each -> u_a = 250 (>= 0), valid
    assert!(compute_shares(1000, &too_negative, "INR").is_ok());

    let really_negative = SplitInput::Adjustment {
        items: vec![
            AdjustmentSplitItem {
                user_id: "u_a".into(),
                adjustment_minor: -600,
            },
            AdjustmentSplitItem {
                user_id: "u_b".into(),
                adjustment_minor: 500,
            },
        ],
    };
    // remaining = 1100 -> base 550 each -> u_a = -50 (< 0), rejected!
    assert!(compute_shares(1000, &really_negative, "INR").is_err());
}

#[test]
fn multi_payer_validation_exact_sum() {
    let ok = vec![
        ExpensePayer {
            user_id: "u_1".into(),
            paid_minor: 450,
        },
        ExpensePayer {
            user_id: "u_2".into(),
            paid_minor: 550,
        },
    ];
    let norm = validate_and_normalize_payers(&ok, 1000, "INR").expect("valid multi-payer");
    assert_eq!(norm.len(), 2);
    assert_eq!(norm.iter().map(|p| p.paid_minor).sum::<i64>(), 1000);

    let bad = vec![
        ExpensePayer {
            user_id: "u_1".into(),
            paid_minor: 400,
        },
        ExpensePayer {
            user_id: "u_2".into(),
            paid_minor: 550,
        },
    ];
    assert!(validate_and_normalize_payers(&bad, 1000, "INR").is_err());
}

#[test]
fn itemized_receipt_prorates_tax_tip_and_discount_to_exact_pennies() {
    let receipt = ItemizedReceiptInput {
        items: vec![
            ItemizedLineItemInput {
                name: "Steak".into(),
                amount_minor: 3333,
                quantity: 1,
                assigned_user_ids: vec!["u_a".into()],
            },
            ItemizedLineItemInput {
                name: "Salad".into(),
                amount_minor: 1111,
                quantity: 1,
                assigned_user_ids: vec!["u_b".into(), "u_c".into()],
            },
            ItemizedLineItemInput {
                name: "Shared Fries".into(),
                amount_minor: 557,
                quantity: 1,
                assigned_user_ids: vec!["u_a".into(), "u_b".into(), "u_c".into()],
            },
        ],
        tax_minor: 413,
        tip_minor: 777,
        discount_minor: 299,
    };

    let breakdown = compute_itemized_breakdown(&receipt).expect("itemized should succeed");
    assert_eq!(breakdown.subtotal_minor, 5001);
    assert_eq!(breakdown.total_minor, 5001 + 413 + 777 - 299);
    assert_eq!(
        breakdown.per_user.iter().map(|u| u.items_minor).sum::<i64>(),
        5001
    );
    assert_eq!(
        breakdown.per_user.iter().map(|u| u.tax_minor).sum::<i64>(),
        413
    );
    assert_eq!(
        breakdown.per_user.iter().map(|u| u.tip_minor).sum::<i64>(),
        777
    );
    assert_eq!(
        breakdown
            .per_user
            .iter()
            .map(|u| u.discount_minor)
            .sum::<i64>(),
        299
    );
    assert_eq!(
        breakdown.per_user.iter().map(|u| u.total_minor).sum::<i64>(),
        breakdown.total_minor
    );
    assert!(breakdown.per_user.iter().all(|u| u.total_minor >= 0));
}

#[test]
fn itemized_full_discount_matching_gross_rejected_and_large_valid_discount_non_negative() {
    let exact_zero = ItemizedReceiptInput {
        items: vec![ItemizedLineItemInput {
            name: "Tea".into(),
            amount_minor: 1000,
            quantity: 1,
            assigned_user_ids: vec!["u_a".into(), "u_b".into()],
        }],
        tax_minor: 0,
        tip_minor: 0,
        discount_minor: 1000,
    };
    assert!(compute_itemized_breakdown(&exact_zero).is_err());

    let big_discount = ItemizedReceiptInput {
        items: vec![
            ItemizedLineItemInput {
                name: "Item A".into(),
                amount_minor: 100,
                quantity: 1,
                assigned_user_ids: vec!["u_a".into()],
            },
            ItemizedLineItemInput {
                name: "Item B".into(),
                amount_minor: 900,
                quantity: 1,
                assigned_user_ids: vec!["u_b".into()],
            },
        ],
        tax_minor: 50,
        tip_minor: 50,
        discount_minor: 1099,
    };
    let breakdown = compute_itemized_breakdown(&big_discount).expect("net 1 penny should work");
    assert_eq!(breakdown.total_minor, 1);
    assert_eq!(
        breakdown.per_user.iter().map(|u| u.total_minor).sum::<i64>(),
        1
    );
    assert!(breakdown.per_user.iter().all(|u| u.total_minor >= 0));
}

/// People see these while they are still typing, so they say what is left to do and never use the
/// engine's own words.
#[test]
fn a_split_that_does_not_add_up_says_by_how_much() {
    let says = |json: serde_json::Value| {
        let input: SplitInput = serde_json::from_value(json).expect("valid input");
        compute_shares(100_000, &input, "INR").err().expect("does not add up").to_string()
    };
    let exact = |minor: i64| says(serde_json::json!({ "mode": "exact", "items": [{ "user_id": "a", "amount_minor": minor }] }));
    assert_eq!(exact(95_000), "₹50.00 left to split");
    assert_eq!(exact(102_000), "₹20.00 too much");
    let percent = |bp: &[i64]| {
        let items: Vec<_> = bp.iter().enumerate().map(|(i, bp)| serde_json::json!({ "user_id": i.to_string(), "percent_bp": bp })).collect();
        says(serde_json::json!({ "mode": "percent", "items": items }))
    };
    assert_eq!(percent(&[9_000]), "10% left to split");
    assert_eq!(percent(&[3_333, 3_333, 3_333]), "0.01% left to split");
    assert_eq!(percent(&[6_000, 4_550]), "5.5% too much");
    assert_eq!(
        says(serde_json::json!({ "mode": "adjustment", "items": [{ "user_id": "a", "adjustment_minor": 150_000 }] })),
        "The adjustments are ₹500.00 more than the total",
    );
    let paid = [ExpensePayer { user_id: "a".to_string(), paid_minor: 40_000 }];
    let unpaid = validate_and_normalize_payers(&paid, 100_000, "INR").expect_err("not all paid").to_string();
    assert_eq!(unpaid, "₹600.00 still to be paid by someone");
}
