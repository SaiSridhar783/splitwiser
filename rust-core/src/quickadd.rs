//! Turns one line such as `Dinner 1200 with Alex and Maya in Goa yesterday` into an expense draft.
//! Each step consumes the words it understands; whatever is left becomes the description.

use crate::categorize::suggest_category;
use crate::currency::{currency_minor_units, find_currency};
use crate::models::{format_date, AppState, CoreError, ExpenseCategory, Group, QuickAddDraft, User};
use chrono::{Datelike, Duration, NaiveDate, Weekday};

struct Token {
    raw: String,
    lower: String,
    used: bool,
}

pub fn parse_quick_add(
    state: &AppState,
    text: &str,
    today: NaiveDate,
) -> Result<QuickAddDraft, CoreError> {
    let me = state
        .users
        .iter()
        .find(|u| u.is_current_user)
        .ok_or_else(|| CoreError::Internal("current user record is missing".to_string()))?;

    let mut toks = tokenize(text);
    if toks.is_empty() {
        return Err(CoreError::InvalidInput("type something to add".to_string()));
    }

    let mut unmatched_names = Vec::new();
    let date = take_date(&mut toks, today).unwrap_or(today);
    let payer = take_payer(&mut toks, &state.users, &mut unmatched_names);
    let people = take_people(&mut toks, &state.users, &mut unmatched_names);
    let group = take_group(&mut toks, &state.groups);

    let default_currency = group
        .map(|g| g.default_currency.as_str())
        .unwrap_or(&state.settings.default_currency);
    let (amount_minor, currency) = match take_amount(&mut toks, default_currency) {
        Some((amount, currency)) => (Some(amount), currency),
        None => (None, default_currency.to_string()),
    };

    let description = remaining_description(&toks);
    let category =
        suggest_category(state, &description).unwrap_or(ExpenseCategory::General);

    let mut participant_ids = vec![me.id.clone()];
    if people.is_empty() {
        if let Some(g) = group {
            participant_ids = g.member_ids.clone();
        }
    }
    for id in people.into_iter().chain(payer.clone()) {
        if !participant_ids.contains(&id) {
            participant_ids.push(id);
        }
    }

    // Someone outside the group cannot be on a group expense, so say so instead of dropping them.
    if let Some(g) = group {
        participant_ids.retain(|id| {
            let is_member = g.member_ids.contains(id);
            if !is_member {
                if let Some(u) = state.users.iter().find(|u| &u.id == id) {
                    unmatched_names.push(u.name.clone());
                }
            }
            is_member
        });
    }

    let payer_id = payer
        .filter(|id| participant_ids.contains(id))
        .unwrap_or_else(|| me.id.clone());

    Ok(QuickAddDraft {
        description,
        amount_minor,
        currency,
        category,
        date: format_date(date),
        group_id: group.map(|g| g.id.clone()),
        participant_ids,
        payer_id,
        unmatched_names,
    })
}

fn tokenize(text: &str) -> Vec<Token> {
    let chars: Vec<char> = text.chars().collect();
    let mut spaced = String::with_capacity(text.len() + 8);
    for (i, &ch) in chars.iter().enumerate() {
        let between_digits = i > 0
            && chars[i - 1].is_ascii_digit()
            && chars.get(i + 1).is_some_and(|c| c.is_ascii_digit());
        if ch == '&' || (ch == ',' && !between_digits) {
            spaced.push(' ');
            spaced.push(ch);
            spaced.push(' ');
        } else {
            spaced.push(ch);
        }
    }
    spaced
        .split_whitespace()
        .map(|raw| Token {
            raw: raw.to_string(),
            lower: raw
                .to_lowercase()
                .trim_end_matches(['.', ';', '!', '?', ':'])
                .to_string(),
            used: false,
        })
        .collect()
}

fn word(toks: &[Token], i: usize) -> &str {
    toks.get(i).filter(|t| !t.used).map_or("", |t| t.lower.as_str())
}

fn mark(toks: &mut [Token], from: usize, len: usize) {
    for tok in toks.iter_mut().skip(from).take(len) {
        tok.used = true;
    }
}

// ── Dates ────────────────────────────────────────────────────────────────────

fn take_date(toks: &mut [Token], today: NaiveDate) -> Option<NaiveDate> {
    for i in 0..toks.len() {
        if let Some((date, len)) = date_at(toks, i, today) {
            mark(toks, i, len);
            if i > 0 && word(toks, i - 1) == "on" {
                mark(toks, i - 1, 1);
            }
            return Some(date);
        }
    }
    None
}

fn date_at(toks: &[Token], i: usize, today: NaiveDate) -> Option<(NaiveDate, usize)> {
    let (a, b, c) = (word(toks, i), word(toks, i + 1), word(toks, i + 2));
    match a {
        "today" => return Some((today, 1)),
        "yesterday" => return Some((today - Duration::days(1), 1)),
        "last" => {
            let back = days_back_to(weekday(b, true)?, today);
            let back = if back == 0 { 7 } else { back };
            return Some((today - Duration::days(back), 2));
        }
        _ => {}
    }
    if let Ok(date) = NaiveDate::parse_from_str(a, "%Y-%m-%d") {
        return Some((date, 1));
    }
    if c == "ago" && (b == "days" || b == "day") {
        let days: i64 = a.parse().ok().filter(|d| (0..=3650).contains(d))?;
        return Some((today - Duration::days(days), 3));
    }
    // Short forms like "sat" or "sun" are also ordinary words, so they need an "on" in front.
    let after_on = i > 0 && word(toks, i - 1) == "on";
    if let Some(day) = weekday(a, after_on) {
        return Some((today - Duration::days(days_back_to(day, today)), 1));
    }
    let (day, month) = match (day_number(a), month_number(b)) {
        // In "5 dec 1st" the 5 is a price; the date starts at "dec".
        (Some(_), Some(_)) if c.parse::<u32>().is_err() && day_number(c).is_some() => return None,
        (Some(d), Some(m)) => (d, m),
        _ => (day_number(b)?, month_number(a)?),
    };
    if let Some(year) = c.parse::<i32>().ok().filter(|y| (2000..=2100).contains(y)) {
        return Some((NaiveDate::from_ymd_opt(year, month, day)?, 3));
    }
    let this_year = NaiveDate::from_ymd_opt(today.year(), month, day);
    match this_year.filter(|d| *d <= today) {
        Some(date) => Some((date, 2)),
        None => Some((NaiveDate::from_ymd_opt(today.year() - 1, month, day)?, 2)),
    }
}

fn days_back_to(day: Weekday, today: NaiveDate) -> i64 {
    let from = today.weekday().num_days_from_monday() as i64;
    let to = day.num_days_from_monday() as i64;
    (from - to).rem_euclid(7)
}

fn weekday(text: &str, allow_short: bool) -> Option<Weekday> {
    let is_full = matches!(
        text,
        "monday" | "tuesday" | "wednesday" | "thursday" | "friday" | "saturday" | "sunday"
    );
    if !is_full && !allow_short {
        return None;
    }
    text.parse().ok()
}

fn day_number(text: &str) -> Option<u32> {
    let digits = ["st", "nd", "rd", "th"]
        .iter()
        .find_map(|suffix| text.strip_suffix(suffix))
        .unwrap_or(text);
    digits.parse().ok().filter(|d| (1..=31).contains(d))
}

fn month_number(text: &str) -> Option<u32> {
    text.parse::<chrono::Month>()
        .ok()
        .map(|m| m.number_from_month())
}

// ── People ───────────────────────────────────────────────────────────────────

/// Matches a full name, or a first name that only one person has.
fn person_at(toks: &[Token], i: usize, users: &[User]) -> Option<(String, usize)> {
    let first = word(toks, i);
    if first.is_empty() {
        return None;
    }
    if matches!(first, "me" | "i" | "myself") {
        return users.iter().find(|u| u.is_current_user).map(|u| (u.id.clone(), 1));
    }
    let full = users
        .iter()
        .filter_map(|u| {
            let name = u.name.to_lowercase();
            let parts: Vec<&str> = name.split_whitespace().collect();
            let matches = !parts.is_empty()
                && parts.iter().enumerate().all(|(k, part)| word(toks, i + k) == *part);
            matches.then(|| (u.id.clone(), parts.len()))
        })
        .max_by_key(|(_, len)| *len);
    if full.is_some() {
        return full;
    }
    let mut by_first_name = users
        .iter()
        .filter(|u| u.name.to_lowercase().split_whitespace().next() == Some(first));
    match (by_first_name.next(), by_first_name.next()) {
        (Some(only), None) => Some((only.id.clone(), 1)),
        _ => None,
    }
}

fn looks_like_name(toks: &[Token], i: usize) -> bool {
    !word(toks, i).is_empty() && toks[i].raw.starts_with(char::is_uppercase)
}

fn take_payer(
    toks: &mut [Token],
    users: &[User],
    unmatched: &mut Vec<String>,
) -> Option<String> {
    for i in 0..toks.len() {
        if word(toks, i) == "paid" && word(toks, i + 1) == "by" {
            if let Some((id, len)) = person_at(toks, i + 2, users) {
                mark(toks, i, 2 + len);
                return Some(id);
            }
            if looks_like_name(toks, i + 2) {
                unmatched.push(toks[i + 2].raw.clone());
                mark(toks, i, 3);
                return None;
            }
        }
        if let Some((id, len)) = person_at(toks, i, users) {
            if word(toks, i + len) == "paid" {
                mark(toks, i, len + 1);
                return Some(id);
            }
        }
    }
    None
}

fn take_people(
    toks: &mut [Token],
    users: &[User],
    unmatched: &mut Vec<String>,
) -> Vec<String> {
    let mut ids = Vec::new();
    let Some(with) = (0..toks.len()).find(|&i| {
        word(toks, i) == "with" && (person_at(toks, i + 1, users).is_some() || looks_like_name(toks, i + 1))
    }) else {
        return ids;
    };
    mark(toks, with, 1);

    let mut i = with + 1;
    loop {
        if let Some((id, len)) = person_at(toks, i, users) {
            if !ids.contains(&id) {
                ids.push(id);
            }
            mark(toks, i, len);
            i += len;
        } else {
            unmatched.push(toks[i].raw.clone());
            mark(toks, i, 1);
            i += 1;
        }

        let mut next = i;
        while matches!(word(toks, next), "," | "and" | "&") {
            next += 1;
        }
        let continues =
            next > i && (person_at(toks, next, users).is_some() || looks_like_name(toks, next));
        if !continues {
            return ids;
        }
        mark(toks, i, next - i);
        i = next;
    }
}

// ── Groups ───────────────────────────────────────────────────────────────────

fn take_group<'a>(toks: &mut [Token], groups: &'a [Group]) -> Option<&'a Group> {
    for i in 0..toks.len() {
        if let Some(tag) = word(toks, i).strip_prefix('#').map(str::to_string) {
            if let Some(group) = group_by_first_word(&tag, groups) {
                mark(toks, i, 1);
                return Some(group);
            }
        }
        if !matches!(word(toks, i), "in" | "for") {
            continue;
        }
        let first = word(toks, i + 1).to_string();
        let Some(group) = group_by_first_word(&first, groups) else {
            continue;
        };
        // "in goa trip" should use up "trip" too when the group is called "Goa Beach Trip".
        let name = group.name.to_lowercase();
        let extra = (i + 2..toks.len())
            .take_while(|&k| name.split_whitespace().any(|part| part == word(toks, k)))
            .count();
        mark(toks, i, 2 + extra);
        return Some(group);
    }
    None
}

fn group_by_first_word<'a>(first: &str, groups: &'a [Group]) -> Option<&'a Group> {
    if first.is_empty() {
        return None;
    }
    let mut matches = groups.iter().filter(|g| {
        !g.is_archived && g.name.to_lowercase().split_whitespace().next() == Some(first)
    });
    match (matches.next(), matches.next()) {
        (Some(only), None) => Some(only),
        _ => None,
    }
}

// ── Amounts ──────────────────────────────────────────────────────────────────

/// Prefers a number written with a currency, otherwise the largest number on the line,
/// so "2 coffees 300" reads as 300.
fn take_amount(toks: &mut [Token], default_currency: &str) -> Option<(i64, String)> {
    struct Found {
        start: usize,
        len: usize,
        minor: i64,
        currency: Option<String>,
    }

    let mut best: Option<Found> = None;
    for i in 0..toks.len() {
        let text = word(toks, i);
        let (mut currency, number) = split_currency(text, default_currency);
        let Some((mantissa, thousands)) = parse_number(number) else {
            continue;
        };
        let (mut start, mut len) = (i, 1);
        if currency.is_none() {
            if let Some(code) = currency_word(word(toks, i + 1), default_currency) {
                currency = Some(code);
                len = 2;
            } else if i > 0 {
                if let Some(code) = currency_word(word(toks, i - 1), default_currency) {
                    currency = Some(code);
                    (start, len) = (i - 1, 2);
                }
            }
        }
        let units = currency_minor_units(currency.as_deref().unwrap_or(default_currency));
        let Some(minor) = to_minor(&mantissa, thousands, units).filter(|m| *m > 0) else {
            continue;
        };
        let better = match &best {
            None => true,
            Some(b) => (currency.is_some(), minor) > (b.currency.is_some(), b.minor),
        };
        if better {
            best = Some(Found { start, len, minor, currency });
        }
    }

    let found = best?;
    mark(toks, found.start, found.len);
    Some((
        found.minor,
        found.currency.unwrap_or_else(|| default_currency.to_string()),
    ))
}

fn dollar(default_currency: &str) -> String {
    match default_currency {
        "CAD" | "AUD" | "SGD" => default_currency.to_string(),
        _ => "USD".to_string(),
    }
}

fn currency_word(text: &str, default_currency: &str) -> Option<String> {
    match text {
        "" => None,
        "₹" | "rs" | "rupee" | "rupees" => Some("INR".to_string()),
        "$" | "dollar" | "dollars" | "bucks" => Some(dollar(default_currency)),
        "€" | "euro" | "euros" => Some("EUR".to_string()),
        "£" | "pound" | "pounds" => Some("GBP".to_string()),
        "¥" | "yen" => Some("JPY".to_string()),
        _ => find_currency(text).map(|info| info.code),
    }
}

/// Splits "₹500", "rs.500" or "500inr" into a currency and the bare number.
fn split_currency<'a>(text: &'a str, default_currency: &str) -> (Option<String>, &'a str) {
    let is_number_char = |c: char| c.is_ascii_digit() || matches!(c, '.' | ',');
    let start = text.find(|c: char| c.is_ascii_digit()).unwrap_or(0);
    if start > 0 {
        let prefix = text[..start].trim_end_matches('.');
        return match currency_word(prefix, default_currency) {
            Some(code) => (Some(code), &text[start..]),
            None => (None, text),
        };
    }
    let end = text.find(|c: char| !is_number_char(c)).unwrap_or(text.len());
    match currency_word(&text[end..], default_currency) {
        Some(code) => (Some(code), &text[..end]),
        None => (None, text),
    }
}

/// Accepts "1200", "1,200.50" and "1.5k"; returns the digits and whether to multiply by 1000.
fn parse_number(text: &str) -> Option<(String, bool)> {
    let (digits, thousands) = match text.strip_suffix('k') {
        Some(rest) => (rest, true),
        None => (text, false),
    };
    let clean = digits.replace(',', "");
    let valid = clean.starts_with(|c: char| c.is_ascii_digit())
        && clean.chars().all(|c| c.is_ascii_digit() || c == '.')
        && clean.matches('.').count() <= 1;
    valid.then_some((clean, thousands))
}

fn to_minor(number: &str, thousands: bool, units: u8) -> Option<i64> {
    let (whole, frac) = number.split_once('.').unwrap_or((number, ""));
    let scale = units as usize + if thousands { 3 } else { 0 };
    let kept: String = frac.chars().chain(std::iter::repeat('0')).take(scale).collect();
    let round_up = frac.chars().nth(scale).is_some_and(|c| c >= '5');
    let minor: i64 = format!("{whole}{kept}").parse().ok()?;
    minor.checked_add(round_up as i64)
}

// ── Description ──────────────────────────────────────────────────────────────

fn remaining_description(toks: &[Token]) -> String {
    const LEADING: &[&str] = &["for", "on", "at", "in", "of", "paid", "spent", "add", ",", "-", "and", "&"];
    const TRAILING: &[&str] = &["for", "on", "at", "in", "of", "split", "equally", ",", "-", "and", "&", "with"];

    let mut words: Vec<&Token> = toks.iter().filter(|t| !t.used).collect();
    while words.first().is_some_and(|t| LEADING.contains(&t.lower.as_str())) {
        words.remove(0);
    }
    while words.last().is_some_and(|t| TRAILING.contains(&t.lower.as_str())) {
        words.pop();
    }
    let joined = words
        .iter()
        .map(|t| t.raw.as_str())
        .collect::<Vec<_>>()
        .join(" ")
        .replace(" ,", ",");
    let mut chars = joined.chars();
    match chars.next() {
        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
        None => String::new(),
    }
}
