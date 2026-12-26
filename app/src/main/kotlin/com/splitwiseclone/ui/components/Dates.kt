package com.splitwiseclone.ui.components

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val DayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val MonthYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val ShortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/** "Today", "Yesterday", "24 Dec", or "24 Dec 2025" for another year. */
fun friendlyDate(iso: String, today: LocalDate = LocalDate.now()): String {
    val date = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    return when {
        date == today -> "Today"
        date == today.minusDays(1) -> "Yesterday"
        date == today.plusDays(1) -> "Tomorrow"
        date.year == today.year -> date.format(DayMonth)
        else -> date.format(DayMonthYear)
    }
}

/** How far off a due date is: "Due today", "In 5 days", "3 days overdue". */
fun dueIn(iso: String, today: LocalDate = LocalDate.now()): String {
    val date = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> "Due today"
        days == 1L -> "Tomorrow"
        days == -1L -> "1 day overdue"
        days < 0L -> "${-days} days overdue"
        days <= 14L -> "In $days days"
        else -> friendlyDate(iso, today)
    }
}

/** "December 2026" from any ISO date or `YYYY-MM`. */
fun monthTitle(iso: String): String =
    runCatching { YearMonth.parse(iso.take(7)).format(MonthYear) }.getOrDefault(iso)

/** "Dec" from `YYYY-MM`. */
fun shortMonth(yearMonth: String): String =
    runCatching { YearMonth.parse(yearMonth).format(ShortMonth) }.getOrDefault(yearMonth)
