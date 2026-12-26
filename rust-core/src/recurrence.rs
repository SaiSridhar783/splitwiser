use crate::models::{format_date, parse_date, CoreError, RecurrenceFrequency};
use chrono::{Datelike, Duration, NaiveDate};

/// Returns true if `year` is a Gregorian leap year.
pub fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
}

/// Returns the number of days in `(year, month)` where `month` is `1..=12`.
pub fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 30,
    }
}

/// Advances `current` by one `frequency` interval, clamping month-end and Feb 29
/// dates against `anchor_day` so schedules like Jan 31 -> Feb 28 -> Mar 31 never drift.
pub fn advance_date(
    current: NaiveDate,
    frequency: RecurrenceFrequency,
    anchor_day: u32,
) -> Result<NaiveDate, CoreError> {
    let clamped_anchor = anchor_day.clamp(1, 31);
    match frequency {
        RecurrenceFrequency::Daily => current
            .checked_add_signed(Duration::days(1))
            .ok_or_else(|| CoreError::InvalidInput("recurring date overflow".to_string())),
        RecurrenceFrequency::Weekly => current
            .checked_add_signed(Duration::days(7))
            .ok_or_else(|| CoreError::InvalidInput("recurring date overflow".to_string())),
        RecurrenceFrequency::Biweekly => current
            .checked_add_signed(Duration::days(14))
            .ok_or_else(|| CoreError::InvalidInput("recurring date overflow".to_string())),
        RecurrenceFrequency::Monthly => {
            let (year, month) = if current.month() == 12 {
                (current.year() + 1, 1)
            } else {
                (current.year(), current.month() + 1)
            };
            let day = clamped_anchor.min(days_in_month(year, month));
            NaiveDate::from_ymd_opt(year, month, day).ok_or_else(|| {
                CoreError::InvalidInput(format!(
                    "invalid recurring monthly date {year:04}-{month:02}-{day:02}"
                ))
            })
        }
        RecurrenceFrequency::Yearly => {
            let year = current.year() + 1;
            let month = current.month();
            let day = clamped_anchor.min(days_in_month(year, month));
            NaiveDate::from_ymd_opt(year, month, day).ok_or_else(|| {
                CoreError::InvalidInput(format!(
                    "invalid recurring yearly date {year:04}-{month:02}-{day:02}"
                ))
            })
        }
    }
}

/// Computes all due occurrence dates (up to `max_occurrences`) in `[next_due_date, today]`
/// bounded by optional `end_date`, returning `(due_dates, next_due_date_after, exhausted)`.
pub fn collect_due_dates(
    next_due_date: &str,
    today_date: &str,
    end_date: Option<&str>,
    frequency: RecurrenceFrequency,
    anchor_day: u32,
    max_occurrences: usize,
) -> Result<(Vec<String>, String, bool), CoreError> {
    let mut cursor = parse_date(next_due_date)?;
    let today = parse_date(today_date)?;
    let end = match end_date {
        Some(raw) if !raw.trim().is_empty() => Some(parse_date(raw)?),
        _ => None,
    };

    let mut due = Vec::new();
    let mut exhausted = false;

    while cursor <= today && due.len() < max_occurrences {
        if let Some(end_d) = end {
            if cursor > end_d {
                exhausted = true;
                break;
            }
        }
        due.push(format_date(cursor));
        cursor = advance_date(cursor, frequency, anchor_day)?;
        if let Some(end_d) = end {
            if cursor > end_d {
                exhausted = true;
                break;
            }
        }
    }

    Ok((due, format_date(cursor), exhausted))
}
