package com.splitwiseclone.bridge

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin money formatting and decimal-to-minor-unit parsing utility backed by ISO 4217
 * currency minor-unit digits. Safe to call on Android or in JVM unit tests.
 */
object MoneyFormatter {

    private val zeroDecimalCurrencies = setOf(
        "JPY", "KRW", "VND", "CLP", "ISK", "UGX", "RWF", "PYG", "XAF", "XOF", "XPF", "GNF", "KMF",
    )

    private val threeDecimalCurrencies = setOf(
        "BHD", "IQD", "JOD", "KWD", "LYD", "OMR", "TND",
    )

    private val symbolsByCode = mapOf(
        "USD" to "$",
        "EUR" to "€",
        "GBP" to "£",
        "INR" to "₹",
        "JPY" to "¥",
        "CNY" to "¥",
        "CAD" to "CA$",
        "AUD" to "A$",
        "NZD" to "NZ$",
        "CHF" to "CHF ",
        "SGD" to "S$",
        "HKD" to "HK$",
        "KRW" to "₩",
        "BRL" to "R$",
        "MXN" to "MX$",
        "ZAR" to "R",
        "AED" to "AED ",
        "SAR" to "SAR ",
        "THB" to "฿",
        "PHP" to "₱",
        "IDR" to "Rp ",
        "MYR" to "RM ",
        "VND" to "₫",
        "PLN" to "zł ",
        "SEK" to "kr ",
        "NOK" to "kr ",
        "DKK" to "kr ",
        "TRY" to "₺",
        "RUB" to "₽",
        "BHD" to "BD ",
        "KWD" to "KD ",
        "OMR" to "OMR ",
    )

    /** Returns ISO 4217 minor-unit decimal places (0, 2, or 3) for [currencyCode]. */
    fun minorUnitDigits(currencyCode: String): Int {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        return when {
            code in zeroDecimalCurrencies -> 0
            code in threeDecimalCurrencies -> 3
            else -> runCatching {
                Currency.getInstance(code).defaultFractionDigits.takeIf { it >= 0 } ?: 2
            }.getOrDefault(2)
        }
    }

    /** Returns a compact currency symbol or code prefix for [currencyCode]. */
    fun currencySymbol(currencyCode: String): String {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        return symbolsByCode[code] ?: runCatching {
            Currency.getInstance(code).getSymbol(Locale.US)
        }.getOrDefault("$code ")
    }

    /**
     * Formats an exact minor-unit amount (e.g. `1250` USD -> `"$12.50"`).
     * Negative values render with a leading minus unless [absolute] is true.
     * Positive values render with a leading `+` when [showPlusSign] is true.
     */
    fun format(
        amountMinor: Long,
        currencyCode: String,
        minorUnitDigits: Int = minorUnitDigits(currencyCode),
        showPlusSign: Boolean = false,
        absolute: Boolean = false,
    ): String {
        val code = currencyCode.trim().uppercase(Locale.ROOT)
        val digits = minorUnitDigits.coerceIn(0, 6)
        val absValue = if (amountMinor == Long.MIN_VALUE) {
            BigDecimal.valueOf(Long.MIN_VALUE).abs().movePointLeft(digits)
        } else {
            BigDecimal.valueOf(abs(amountMinor)).movePointLeft(digits)
        }

        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = digits
            maximumFractionDigits = digits
            isGroupingUsed = true
        }
        val formattedNumber = nf.format(absValue)
        val symbol = currencySymbol(code)

        val sign = when {
            absolute -> ""
            amountMinor < 0L -> "-"
            amountMinor > 0L && showPlusSign -> "+"
            else -> ""
        }
        return "$sign$symbol$formattedNumber"
    }

    /** Formats a minor-unit amount as a plain editable decimal string without currency symbols. */
    fun toPlainDecimal(
        amountMinor: Long,
        currencyCode: String,
        minorUnitDigits: Int = minorUnitDigits(currencyCode),
    ): String {
        val digits = minorUnitDigits.coerceIn(0, 6)
        return BigDecimal.valueOf(amountMinor)
            .movePointLeft(digits)
            .setScale(digits, RoundingMode.HALF_UP)
            .toPlainString()
    }

    /**
     * Parses a user-entered decimal string (e.g. `"12.50"`, `"1,234.5"`) into exact minor units.
     * Returns `null` if blank, invalid, or overflowing `Long`.
     */
    fun parseToMinorUnits(
        input: String,
        currencyCode: String,
        minorUnitDigits: Int = minorUnitDigits(currencyCode),
    ): Long? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        val digits = minorUnitDigits.coerceIn(0, 6)
        return runCatching {
            val decimal = BigDecimal(cleaned)
            decimal.movePointRight(digits)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()
    }

    /** Common supported currency codes for picker chips and dropdowns. */
    val commonCurrencies: List<String> = listOf(
        "USD", "INR", "EUR", "GBP", "CAD", "AUD", "JPY", "SGD", "AED", "CHF", "MXN", "BRL", "KRW", "KWD",
    )
}
