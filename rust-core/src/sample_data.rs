use crate::activity::{expense_user_net_impact, make_activity_at, settlement_user_net_impact};
use crate::currency::{default_fx_rates, format_minor_amount};
use crate::models::{
    ActivityType, AdjustmentSplitItem, AppSettings, AppState, Budget, CoreError, ExactSplitItem, Expense,
    ExpenseCategory, ExpenseComment, ExpensePayer, Group, GroupType, ItemizedLineItemInput,
    ItemizedReceiptInput, PaymentMethod, PercentSplitItem, RecurrenceFrequency, RecurringRule,
    Settlement, SharesSplitItem, SplitInput, ThemeMode, User, CURRENT_SCHEMA_VERSION,
    CURRENT_USER_ID, INVITE_LINK_PREFIX,
};
use crate::splits::{compute_shares, validate_and_normalize_payers};

pub fn build_sample_state() -> Result<AppState, CoreError> {
    let users = vec![
        User {
            id: CURRENT_USER_ID.to_string(),
            name: "You".to_string(),
            email: Some("you@example.com".to_string()),
            phone: Some("+1-555-0100".to_string()),
            upi_id: Some("you@okhdfcbank".to_string()),
            avatar_color: "#1CC29F".to_string(),
            is_current_user: true,
            created_at: "2026-10-01T08:00:00Z".to_string(),
        },
        User {
            id: "u_alex".to_string(),
            name: "Alex Rivera".to_string(),
            email: Some("alex@example.com".to_string()),
            phone: Some("+1-555-0101".to_string()),
            upi_id: Some("alex.rivera@upi".to_string()),
            avatar_color: "#FF652F".to_string(),
            is_current_user: false,
            created_at: "2026-10-01T08:05:00Z".to_string(),
        },
        User {
            id: "u_maya".to_string(),
            name: "Maya Chen".to_string(),
            email: Some("maya@example.com".to_string()),
            phone: Some("+1-555-0102".to_string()),
            upi_id: Some("maya.chen@okaxis".to_string()),
            avatar_color: "#5B6EF5".to_string(),
            is_current_user: false,
            created_at: "2026-10-01T08:10:00Z".to_string(),
        },
        User {
            id: "u_rohan".to_string(),
            name: "Rohan Mehta".to_string(),
            email: Some("rohan@example.com".to_string()),
            phone: Some("+91-9876543210".to_string()),
            upi_id: Some("rohan.mehta@ybl".to_string()),
            avatar_color: "#F5A623".to_string(),
            is_current_user: false,
            created_at: "2026-10-01T08:15:00Z".to_string(),
        },
        User {
            id: "u_priya".to_string(),
            name: "Priya Nair".to_string(),
            email: Some("priya@example.com".to_string()),
            phone: Some("+91-9876501234".to_string()),
            upi_id: Some("priya.nair@okicici".to_string()),
            avatar_color: "#8E44AD".to_string(),
            is_current_user: false,
            created_at: "2026-10-01T08:20:00Z".to_string(),
        },
    ];

    let groups = vec![
        Group {
            id: "g_goa".to_string(),
            name: "Goa Beach Trip".to_string(),
            group_type: GroupType::Trip,
            member_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_alex".to_string(),
                "u_maya".to_string(),
                "u_rohan".to_string(),
            ],
            simplify_debts: true,
            default_split_mode: crate::models::SplitMode::Equal,
            default_currency: "INR".to_string(),
            invite_code: "GOA2026A".to_string(),
            invite_link: format!("{INVITE_LINK_PREFIX}GOA2026A"),
            is_archived: false,
            created_at: "2026-11-10T09:00:00Z".to_string(),
            updated_at: "2026-12-18T14:00:00Z".to_string(),
        },
        Group {
            id: "g_apt".to_string(),
            name: "Apartment 4B".to_string(),
            group_type: GroupType::Home,
            member_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_alex".to_string(),
                "u_priya".to_string(),
            ],
            simplify_debts: true,
            default_split_mode: crate::models::SplitMode::Shares,
            default_currency: "USD".to_string(),
            invite_code: "APT4B001".to_string(),
            invite_link: format!("{INVITE_LINK_PREFIX}APT4B001"),
            is_archived: false,
            created_at: "2026-10-02T10:00:00Z".to_string(),
            updated_at: "2026-12-20T12:00:00Z".to_string(),
        },
        Group {
            id: "g_couple".to_string(),
            name: "Maya & Me".to_string(),
            group_type: GroupType::Couple,
            member_ids: vec![CURRENT_USER_ID.to_string(), "u_maya".to_string()],
            simplify_debts: false,
            default_split_mode: crate::models::SplitMode::Percent,
            default_currency: "USD".to_string(),
            invite_code: "MAYA2026".to_string(),
            invite_link: format!("{INVITE_LINK_PREFIX}MAYA2026"),
            is_archived: false,
            created_at: "2026-10-05T11:00:00Z".to_string(),
            updated_at: "2026-12-19T18:00:00Z".to_string(),
        },
        Group {
            id: "g_euro".to_string(),
            name: "Tokyo & Paris".to_string(),
            group_type: GroupType::Trip,
            member_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_maya".to_string(),
                "u_rohan".to_string(),
            ],
            simplify_debts: true,
            default_split_mode: crate::models::SplitMode::Equal,
            default_currency: "EUR".to_string(),
            invite_code: "TYOPAR26".to_string(),
            invite_link: format!("{INVITE_LINK_PREFIX}TYOPAR26"),
            is_archived: false,
            created_at: "2026-10-20T07:00:00Z".to_string(),
            updated_at: "2026-11-28T16:30:00Z".to_string(),
        },
    ];

    let mut expenses = Vec::new();
    let mut activities = Vec::new();

    activities.push(make_activity_at(
        "act_s_g_apt",
        ActivityType::GroupCreated,
        "2026-10-02T10:00:00Z",
        CURRENT_USER_ID,
        Some("g_apt".to_string()),
        None,
        None,
        "You created group \"Apartment 4B\"",
        None,
        None,
    ));
    activities.push(make_activity_at(
        "act_s_g_goa",
        ActivityType::GroupCreated,
        "2026-11-10T09:00:00Z",
        CURRENT_USER_ID,
        Some("g_goa".to_string()),
        None,
        None,
        "You created group \"Goa Beach Trip\"",
        None,
        None,
    ));

    // 1. Apartment 4B - Rent (Shares 2:1:1, recurring)
    let e_rent = make_exp(
        "exp_rent_nov",
        Some("g_apt"),
        "Monthly Rent (November)",
        240_000,
        "USD",
        ExpenseCategory::Rent,
        "2026-11-01",
        "Master bedroom pays 2 shares",
        vec![ExpensePayer {
            user_id: CURRENT_USER_ID.to_string(),
            paid_minor: 240_000,
        }],
        SplitInput::Shares {
            items: vec![
                SharesSplitItem {
                    user_id: CURRENT_USER_ID.to_string(),
                    weight: 2,
                },
                SharesSplitItem {
                    user_id: "u_alex".to_string(),
                    weight: 1,
                },
                SharesSplitItem {
                    user_id: "u_priya".to_string(),
                    weight: 1,
                },
            ],
        },
        Some("rec_rent"),
        CURRENT_USER_ID,
        "2026-11-01T09:00:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_rent, "act_s_e1", "You added \"Monthly Rent (November)\"");
    expenses.push(e_rent);

    // 2. Apartment 4B - Groceries (Equal)
    let e_groc = make_exp(
        "exp_groceries",
        Some("g_apt"),
        "Trader Joe's Weekly Run",
        13_540,
        "USD",
        ExpenseCategory::Groceries,
        "2026-12-08",
        "Produce, snacks, oat milk",
        vec![ExpensePayer {
            user_id: "u_alex".to_string(),
            paid_minor: 13_540,
        }],
        SplitInput::Equal {
            participant_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_alex".to_string(),
                "u_priya".to_string(),
            ],
        },
        None,
        "u_alex",
        "2026-12-08T18:15:00Z",
        vec![ExpenseComment {
            id: "cmt_1".to_string(),
            author_id: "u_priya".to_string(),
            body: "Thanks for grabbing the cold brew too!".to_string(),
            created_at: "2026-12-08T19:00:00Z".to_string(),
        }],
        false,
    )?;
    push_exp_activity(&mut activities, &e_groc, "act_s_e2", "Alex Rivera added \"Trader Joe's Weekly Run\"");
    expenses.push(e_groc);

    // 3. Goa - Beach Villa (Exact + Multi-payer!)
    let e_villa = make_exp(
        "exp_goa_villa",
        Some("g_goa"),
        "Beachfront Villa (3 Nights)",
        2_400_000, // INR 24,000.00
        "INR",
        ExpenseCategory::Hotel,
        "2026-12-12",
        "Rohan paid deposit, You paid balance",
        vec![
            ExpensePayer {
                user_id: CURRENT_USER_ID.to_string(),
                paid_minor: 1_400_000,
            },
            ExpensePayer {
                user_id: "u_rohan".to_string(),
                paid_minor: 1_000_000,
            },
        ],
        SplitInput::Exact {
            items: vec![
                ExactSplitItem {
                    user_id: CURRENT_USER_ID.to_string(),
                    amount_minor: 650_000,
                },
                ExactSplitItem {
                    user_id: "u_alex".to_string(),
                    amount_minor: 650_000,
                },
                ExactSplitItem {
                    user_id: "u_maya".to_string(),
                    amount_minor: 550_000,
                },
                ExactSplitItem {
                    user_id: "u_rohan".to_string(),
                    amount_minor: 550_000,
                },
            ],
        },
        None,
        CURRENT_USER_ID,
        "2026-12-12T15:00:00Z",
        vec![ExpenseComment {
            id: "cmt_2".to_string(),
            author_id: "u_rohan".to_string(),
            body: "Ocean view room had a slightly higher tariff.".to_string(),
            created_at: "2026-12-12T15:40:00Z".to_string(),
        }],
        false,
    )?;
    push_exp_activity(&mut activities, &e_villa, "act_s_e3", "You added \"Beachfront Villa (3 Nights)\"");
    expenses.push(e_villa);

    // 4. Goa - Seafood Dinner (Itemized Receipt with tax, tip, discount!)
    let receipt = ItemizedReceiptInput {
        items: vec![
            ItemizedLineItemInput {
                name: "Goan Fish Curry".to_string(),
                amount_minor: 120_000,
                quantity: 2,
                assigned_user_ids: vec![CURRENT_USER_ID.to_string(), "u_rohan".to_string()],
            },
            ItemizedLineItemInput {
                name: "Veg Xacuti Platter".to_string(),
                amount_minor: 90_000,
                quantity: 1,
                assigned_user_ids: vec!["u_maya".to_string(), "u_alex".to_string()],
            },
            ItemizedLineItemInput {
                name: "Garlic Naan Basket".to_string(),
                amount_minor: 40_000,
                quantity: 2,
                assigned_user_ids: vec![
                    CURRENT_USER_ID.to_string(),
                    "u_alex".to_string(),
                    "u_maya".to_string(),
                    "u_rohan".to_string(),
                ],
            },
            ItemizedLineItemInput {
                name: "Fresh Lime Soda".to_string(),
                amount_minor: 30_000,
                quantity: 3,
                assigned_user_ids: vec![
                    CURRENT_USER_ID.to_string(),
                    "u_alex".to_string(),
                    "u_maya".to_string(),
                ],
            },
        ],
        tax_minor: 14_000,     // 5% GST
        tip_minor: 20_000,     // service tip
        discount_minor: 14_000, // promo code
    };
    let e_dinner = make_exp(
        "exp_goa_dinner",
        Some("g_goa"),
        "Thalassa Sunset Dinner",
        300_000, // 280000 + 14000 + 20000 - 14000
        "INR",
        ExpenseCategory::Dining,
        "2026-12-13",
        "Itemized receipt with 5% GST & promo discount",
        vec![ExpensePayer {
            user_id: "u_rohan".to_string(),
            paid_minor: 300_000,
        }],
        SplitInput::Itemized { receipt },
        None,
        "u_rohan",
        "2026-12-13T21:30:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_dinner, "act_s_e4", "Rohan Mehta added \"Thalassa Sunset Dinner\"");
    expenses.push(e_dinner);

    // 5. Goa - Airport Cab (Adjustment split)
    let e_cab = make_exp(
        "exp_goa_cab",
        Some("g_goa"),
        "Airport Taxi & Toll",
        180_000,
        "INR",
        ExpenseCategory::Transportation,
        "2026-12-14",
        "Alex paid extra +₹400 for luggage carrier",
        vec![ExpensePayer {
            user_id: "u_maya".to_string(),
            paid_minor: 180_000,
        }],
        SplitInput::Adjustment {
            items: vec![
                AdjustmentSplitItem {
                    user_id: CURRENT_USER_ID.to_string(),
                    adjustment_minor: 0,
                },
                AdjustmentSplitItem {
                    user_id: "u_alex".to_string(),
                    adjustment_minor: 40_000,
                },
                AdjustmentSplitItem {
                    user_id: "u_maya".to_string(),
                    adjustment_minor: 0,
                },
                AdjustmentSplitItem {
                    user_id: "u_rohan".to_string(),
                    adjustment_minor: 0,
                },
            ],
        },
        None,
        "u_maya",
        "2026-12-14T11:10:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_cab, "act_s_e5", "Maya Chen added \"Airport Taxi & Toll\"");
    expenses.push(e_cab);

    // 6. Couple - Weekend Brunch (Percent split 60/40)
    let e_brunch = make_exp(
        "exp_couple_brunch",
        Some("g_couple"),
        "Weekend Brunch",
        8_400,
        "USD",
        ExpenseCategory::Dining,
        "2026-12-19",
        "60/40 split",
        vec![ExpensePayer {
            user_id: CURRENT_USER_ID.to_string(),
            paid_minor: 8_400,
        }],
        SplitInput::Percent {
            items: vec![
                PercentSplitItem {
                    user_id: CURRENT_USER_ID.to_string(),
                    percent_bp: 6_000,
                },
                PercentSplitItem {
                    user_id: "u_maya".to_string(),
                    percent_bp: 4_000,
                },
            ],
        },
        None,
        CURRENT_USER_ID,
        "2026-12-19T12:30:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_brunch, "act_s_e6", "You added \"Weekend Brunch\"");
    expenses.push(e_brunch);

    // 7. Tokyo & Paris - EUR museum tickets
    let e_museum = make_exp(
        "exp_euro_louvre",
        Some("g_euro"),
        "Louvre Timed Entry Tickets",
        6_600, // EUR 66.00
        "EUR",
        ExpenseCategory::Entertainment,
        "2026-11-22",
        "Three adult tickets",
        vec![ExpensePayer {
            user_id: "u_maya".to_string(),
            paid_minor: 6_600,
        }],
        SplitInput::Equal {
            participant_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_maya".to_string(),
                "u_rohan".to_string(),
            ],
        },
        None,
        "u_maya",
        "2026-11-22T10:00:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_museum, "act_s_e7", "Maya Chen added \"Louvre Timed Entry Tickets\"");
    expenses.push(e_museum);

    // 8. Tokyo & Paris - JPY zero-decimal ramen
    let e_ramen = make_exp(
        "exp_tokyo_ramen",
        Some("g_euro"),
        "Shinjuku Ramen Bar",
        4_500, // JPY 4500 (minor_units = 0)
        "JPY",
        ExpenseCategory::Dining,
        "2026-11-25",
        "Zero-decimal currency demo",
        vec![ExpensePayer {
            user_id: CURRENT_USER_ID.to_string(),
            paid_minor: 4_500,
        }],
        SplitInput::Equal {
            participant_ids: vec![
                CURRENT_USER_ID.to_string(),
                "u_maya".to_string(),
                "u_rohan".to_string(),
            ],
        },
        None,
        CURRENT_USER_ID,
        "2026-11-25T20:15:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_ramen, "act_s_e8", "You added \"Shinjuku Ramen Bar\"");
    expenses.push(e_ramen);

    // 9. Non-group direct expense with Priya
    let e_concert = make_exp(
        "exp_direct_concert",
        None,
        "Indie Concert Tickets",
        15_000,
        "USD",
        ExpenseCategory::Movies,
        "2026-12-16",
        "Front balcony seats",
        vec![ExpensePayer {
            user_id: CURRENT_USER_ID.to_string(),
            paid_minor: 15_000,
        }],
        SplitInput::Equal {
            participant_ids: vec![CURRENT_USER_ID.to_string(), "u_priya".to_string()],
        },
        None,
        CURRENT_USER_ID,
        "2026-12-16T14:20:00Z",
        vec![],
        false,
    )?;
    push_exp_activity(&mut activities, &e_concert, "act_s_e9", "You added \"Indie Concert Tickets\"");
    expenses.push(e_concert);

    // 10. Soft-deleted expense (ready to demonstrate Undo/Restore in Activity feed)
    let e_deleted = make_exp(
        "exp_deleted_dup",
        Some("g_apt"),
        "Duplicate Coffee Entry",
        1_250,
        "USD",
        ExpenseCategory::Dining,
        "2026-12-17",
        "Accidentally entered twice",
        vec![ExpensePayer {
            user_id: CURRENT_USER_ID.to_string(),
            paid_minor: 1_250,
        }],
        SplitInput::Equal {
            participant_ids: vec![CURRENT_USER_ID.to_string(), "u_alex".to_string()],
        },
        None,
        CURRENT_USER_ID,
        "2026-12-17T09:10:00Z",
        vec![],
        true,
    )?;
    activities.push(make_activity_at(
        "act_s_e10_del",
        ActivityType::ExpenseDeleted,
        "2026-12-17T09:12:00Z",
        CURRENT_USER_ID,
        Some("g_apt".to_string()),
        Some(e_deleted.id.clone()),
        None,
        format!(
            "You deleted \"Duplicate Coffee Entry\" ({})",
            format_minor_amount(e_deleted.total_minor, &e_deleted.currency)
        ),
        Some(e_deleted.currency.clone()),
        Some(-expense_user_net_impact(&e_deleted, CURRENT_USER_ID)),
    ));
    expenses.push(e_deleted);

    // Settlements
    let settlements = vec![
        Settlement {
            id: "st_goa_upi".to_string(),
            group_id: Some("g_goa".to_string()),
            from_user_id: "u_alex".to_string(),
            to_user_id: CURRENT_USER_ID.to_string(),
            amount_minor: 300_000, // INR 3,000.00 partial UPI settlement
            currency: "INR".to_string(),
            payment_method: PaymentMethod::Upi,
            date: "2026-12-15".to_string(),
            note: "Partial villa share via UPI".to_string(),
            created_at: "2026-12-15T10:00:00Z".to_string(),
            updated_at: "2026-12-15T10:00:00Z".to_string(),
            is_deleted: false,
            deleted_at: None,
        },
        Settlement {
            id: "st_apt_venmo".to_string(),
            group_id: Some("g_apt".to_string()),
            from_user_id: "u_priya".to_string(),
            to_user_id: CURRENT_USER_ID.to_string(),
            amount_minor: 60_000, // USD 600.00 rent share
            currency: "USD".to_string(),
            payment_method: PaymentMethod::Venmo,
            date: "2026-12-03".to_string(),
            note: "November rent via Venmo".to_string(),
            created_at: "2026-12-03T16:45:00Z".to_string(),
            updated_at: "2026-12-03T16:45:00Z".to_string(),
            is_deleted: false,
            deleted_at: None,
        },
    ];

    for (i, st) in settlements.iter().enumerate() {
        activities.push(make_activity_at(
            format!("act_s_st_{i}"),
            ActivityType::SettlementAdded,
            st.created_at.clone(),
            st.from_user_id.clone(),
            st.group_id.clone(),
            None,
            Some(st.id.clone()),
            format!(
                "{} paid You {} ({})",
                if st.from_user_id == "u_alex" {
                    "Alex Rivera"
                } else {
                    "Priya Nair"
                },
                format_minor_amount(st.amount_minor, &st.currency),
                st.payment_method.label()
            ),
            Some(st.currency.clone()),
            Some(settlement_user_net_impact(st, CURRENT_USER_ID)),
        ));
    }

    let recurring_rules = vec![
        RecurringRule {
            id: "rec_rent".to_string(),
            group_id: Some("g_apt".to_string()),
            description: "Monthly Rent".to_string(),
            total_minor: 240_000,
            currency: "USD".to_string(),
            category: ExpenseCategory::Rent,
            notes: "Master bedroom pays 2 shares".to_string(),
            payers: vec![ExpensePayer {
                user_id: CURRENT_USER_ID.to_string(),
                paid_minor: 240_000,
            }],
            split_input: SplitInput::Shares {
                items: vec![
                    SharesSplitItem {
                        user_id: CURRENT_USER_ID.to_string(),
                        weight: 2,
                    },
                    SharesSplitItem {
                        user_id: "u_alex".to_string(),
                        weight: 1,
                    },
                    SharesSplitItem {
                        user_id: "u_priya".to_string(),
                        weight: 1,
                    },
                ],
            },
            frequency: RecurrenceFrequency::Monthly,
            start_date: "2026-11-01".to_string(),
            anchor_day: 1,
            next_due_date: "2026-12-01".to_string(),
            end_date: None,
            active: true,
            last_generated_date: Some("2026-11-01".to_string()),
            created_by: CURRENT_USER_ID.to_string(),
            created_at: "2026-10-02T10:15:00Z".to_string(),
            updated_at: "2026-11-01T09:00:00Z".to_string(),
        },
        RecurringRule {
            id: "rec_internet".to_string(),
            group_id: Some("g_apt".to_string()),
            description: "Gigabit Fiber Internet".to_string(),
            total_minor: 9_000,
            currency: "USD".to_string(),
            category: ExpenseCategory::Internet,
            notes: "Auto-billed on the 15th".to_string(),
            payers: vec![ExpensePayer {
                user_id: "u_alex".to_string(),
                paid_minor: 9_000,
            }],
            split_input: SplitInput::Equal {
                participant_ids: vec![
                    CURRENT_USER_ID.to_string(),
                    "u_alex".to_string(),
                    "u_priya".to_string(),
                ],
            },
            frequency: RecurrenceFrequency::Monthly,
            start_date: "2026-10-15".to_string(),
            anchor_day: 15,
            next_due_date: "2026-12-15".to_string(),
            end_date: None,
            active: true,
            last_generated_date: Some("2026-11-15".to_string()),
            created_by: "u_alex".to_string(),
            created_at: "2026-10-15T08:00:00Z".to_string(),
            updated_at: "2026-11-15T08:00:00Z".to_string(),
        },
    ];

    Ok(AppState {
        schema_version: CURRENT_SCHEMA_VERSION,
        users,
        groups,
        expenses,
        settlements,
        recurring_rules,
        activities,
        settings: AppSettings {
            default_currency: "INR".to_string(),
            theme_mode: ThemeMode::System,
            app_lock_enabled: false,
            reminders_enabled: true,
            reminder_interval_hours: 24,
            single_currency: false,
        },
        fx_rates: default_fx_rates(),
        shared_groups: Vec::new(),
        account_id: None,
        leaving: Default::default(),
        budgets: vec![
            make_budget("bud_all", None, 150_000),
            make_budget("bud_dining", Some(ExpenseCategory::Dining), 12_000),
            make_budget("bud_groceries", Some(ExpenseCategory::Groceries), 20_000),
        ],
    })
}

fn make_budget(id: &str, category: Option<ExpenseCategory>, amount_minor: i64) -> Budget {
    Budget {
        id: id.to_string(),
        category,
        amount_minor,
        currency: "USD".to_string(),
        created_at: "2026-12-01T09:00:00Z".to_string(),
        updated_at: "2026-12-01T09:00:00Z".to_string(),
    }
}

#[allow(clippy::too_many_arguments)]
fn make_exp(
    id: &str,
    group_id: Option<&str>,
    description: &str,
    total_minor: i64,
    currency: &str,
    category: ExpenseCategory,
    date: &str,
    notes: &str,
    payers: Vec<ExpensePayer>,
    split_input: SplitInput,
    recurring_rule_id: Option<&str>,
    created_by: &str,
    created_at: &str,
    comments: Vec<ExpenseComment>,
    is_deleted: bool,
) -> Result<Expense, CoreError> {
    let norm_payers = validate_and_normalize_payers(&payers, total_minor, currency)?;
    let computed = compute_shares(total_minor, &split_input, currency)?;
    Ok(Expense {
        id: id.to_string(),
        group_id: group_id.map(|s| s.to_string()),
        description: description.to_string(),
        total_minor,
        currency: currency.to_string(),
        category,
        date: date.to_string(),
        notes: notes.to_string(),
        receipt_uri: None,
        payers: norm_payers,
        split_mode: computed.split_mode,
        shares: computed.shares,
        itemized: computed.itemized,
        comments,
        recurring_rule_id: recurring_rule_id.map(|s| s.to_string()),
        created_by: created_by.to_string(),
        created_at: created_at.to_string(),
        updated_at: created_at.to_string(),
        is_deleted,
        deleted_at: if is_deleted {
            Some("2026-12-17T09:12:00Z".to_string())
        } else {
            None
        },
    })
}

fn push_exp_activity(
    activities: &mut Vec<crate::models::ActivityItem>,
    exp: &Expense,
    act_id: &str,
    prefix: &str,
) {
    activities.push(make_activity_at(
        act_id,
        ActivityType::ExpenseAdded,
        exp.created_at.clone(),
        exp.created_by.clone(),
        exp.group_id.clone(),
        Some(exp.id.clone()),
        None,
        format!("{prefix} ({})", format_minor_amount(exp.total_minor, &exp.currency)),
        Some(exp.currency.clone()),
        Some(expense_user_net_impact(exp, CURRENT_USER_ID)),
    ));
}
