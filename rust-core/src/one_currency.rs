//! Balances in several currencies shown as one amount in the main currency, for people who would rather
//! have an estimate than a list. Only for showing: paying and settling use the real amounts.

use crate::currency::convert_minor_or_fallback;
use crate::models::{AppState, CurrencyAmount, DebtEdge, FxRatesSnapshot, GroupTotals, MemberBalance};
use std::collections::BTreeMap;

pub struct OneCurrency<'a> {
    main: &'a str,
    rates: &'a FxRatesSnapshot,
}

impl<'a> OneCurrency<'a> {
    /// None when the person wants to see each currency.
    pub fn wanted(state: &'a AppState) -> Option<Self> {
        state.settings.single_currency.then(|| OneCurrency { main: &state.settings.default_currency, rates: &state.fx_rates })
    }

    fn convert(&self, minor: i64, currency: &str) -> i64 {
        convert_minor_or_fallback(minor, currency, self.main, self.rates)
    }

    /// One amount. It stays in the list even if it comes to zero: "about even" is not "settled up".
    pub fn amounts(&self, amounts: Vec<CurrencyAmount>) -> Vec<CurrencyAmount> {
        if amounts.iter().all(|a| a.currency == self.main) {
            return amounts;
        }
        let amount_minor = amounts.iter().map(|a| self.convert(a.amount_minor, &a.currency)).sum();
        vec![CurrencyAmount { currency: self.main.to_string(), amount_minor, approximate: true }]
    }

    /// One balance per person.
    pub fn members(&self, balances: Vec<MemberBalance>) -> Vec<MemberBalance> {
        let mut merged: Vec<MemberBalance> = Vec::new();
        for b in balances {
            let foreign = b.currency != self.main && [b.net_minor, b.paid_minor, b.owed_minor] != [0; 3];
            let b = MemberBalance {
                net_minor: self.convert(b.net_minor, &b.currency),
                paid_minor: self.convert(b.paid_minor, &b.currency),
                owed_minor: self.convert(b.owed_minor, &b.currency),
                currency: self.main.to_string(),
                approximate: foreign,
                user_id: b.user_id,
            };
            match merged.iter_mut().find(|m| m.user_id == b.user_id) {
                Some(m) => {
                    m.net_minor += b.net_minor;
                    m.paid_minor += b.paid_minor;
                    m.owed_minor += b.owed_minor;
                    m.approximate |= b.approximate;
                }
                None => merged.push(b),
            }
        }
        merged
    }

    /// At most one debt between two people: what they owe each other in different currencies is set off.
    pub fn debts(&self, debts: &[DebtEdge]) -> Vec<DebtEdge> {
        let mut pairs: BTreeMap<(&str, &str), DebtEdge> = BTreeMap::new();
        for d in debts {
            let (from, to) = (d.from_user_id.as_str(), d.to_user_id.as_str());
            let sign = if from < to { 1 } else { -1 };
            let pair = pairs.entry((from.min(to), from.max(to))).or_insert_with(|| DebtEdge {
                from_user_id: from.min(to).to_string(),
                to_user_id: from.max(to).to_string(),
                currency: self.main.to_string(),
                amount_minor: 0,
                group_id: d.group_id.clone(),
                approximate: false,
            });
            pair.amount_minor += sign * self.convert(d.amount_minor, &d.currency);
            pair.approximate |= d.currency != self.main;
        }
        let mut all: Vec<DebtEdge> = pairs.into_values().filter(|d| d.amount_minor != 0).collect();
        for d in all.iter_mut().filter(|d| d.amount_minor < 0) {
            std::mem::swap(&mut d.from_user_id, &mut d.to_user_id);
            d.amount_minor = -d.amount_minor;
        }
        all.sort_by_key(|d| std::cmp::Reverse(d.amount_minor));
        all
    }

    pub fn totals(&self, all: Vec<GroupTotals>) -> Vec<GroupTotals> {
        if all.iter().all(|t| t.currency == self.main) {
            return all;
        }
        let mut sum = GroupTotals { currency: self.main.to_string(), approximate: true, ..GroupTotals::default() };
        for t in &all {
            let convert = |minor| self.convert(minor, &t.currency);
            sum.spent_minor += convert(t.spent_minor);
            sum.you_paid_minor += convert(t.you_paid_minor);
            sum.your_share_minor += convert(t.your_share_minor);
            sum.payments_made_minor += convert(t.payments_made_minor);
            sum.payments_received_minor += convert(t.payments_received_minor);
            for m in &t.members {
                let (paid, share) = (convert(m.paid_minor), convert(m.share_minor));
                match sum.members.iter_mut().find(|x| x.user_id == m.user_id) {
                    Some(x) => {
                        x.paid_minor += paid;
                        x.share_minor += share;
                    }
                    None => sum.members.push(crate::models::MemberTotals { paid_minor: paid, share_minor: share, ..m.clone() }),
                }
            }
        }
        sum.sort_members();
        sum.work_out_balance_change();
        vec![sum]
    }
}
