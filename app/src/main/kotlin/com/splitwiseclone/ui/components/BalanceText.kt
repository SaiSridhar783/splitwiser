package com.splitwiseclone.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.theme.SplitwiseTheme
import com.splitwiseclone.ui.theme.tabular

/** Green when money is coming to you, coral when you owe it, muted at zero. */
@Composable
fun balanceColor(amountMinor: Long): Color = when {
    amountMinor > 0L -> SplitwiseTheme.colors.owedColor
    amountMinor < 0L -> SplitwiseTheme.colors.oweColor
    else -> SplitwiseTheme.colors.settledColor
}

/** Without a sign, and with ≈ when exchange rates come into it. */
fun shownAmount(amountMinor: Long, currency: String, approximate: Boolean): String =
    (if (approximate) "≈ " else "") + MoneyFormatter.format(amountMinor, currency, absolute = true)

/** A signed balance as words plus an amount, so the direction never depends on colour alone. */
@Composable
fun BalanceText(
    amountMinor: Long,
    currency: String,
    modifier: Modifier = Modifier,
    labelPositive: String = "owes you",
    labelNegative: String = "you owe",
    labelZero: String = "settled up",
    amountStyle: TextStyle = MaterialTheme.typography.titleMedium,
    horizontalAlignment: Alignment.Horizontal = Alignment.End,
    approximate: Boolean = false,
) {
    val formatted = shownAmount(amountMinor, currency, approximate)
    val label = when {
        amountMinor > 0L -> labelPositive
        amountMinor < 0L -> labelNegative
        else -> labelZero
    }
    Column(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = if (amountMinor == 0L) labelZero else "$label $formatted"
        },
        horizontalAlignment = horizontalAlignment,
    ) {
        if (amountMinor != 0L) {
            Text(
                text = formatted,
                style = amountStyle.copy(fontWeight = FontWeight.SemiBold).tabular,
                color = balanceColor(amountMinor),
                maxLines = 1,
            )
        }
        // With no amount above it, the label is the headline wherever the amount would have been large.
        val headline = amountMinor == 0L && amountStyle.fontSize.value > 20f
        Text(
            text = label,
            style = if (headline) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** One [BalanceText] per amount; "settled up" when there is nothing outstanding. */
@Composable
fun BalancesColumn(
    balances: List<CurrencyAmount>,
    fallbackCurrency: String,
    modifier: Modifier = Modifier,
    labelPositive: String = "owes you",
    labelNegative: String = "you owe",
    labelZero: String = "settled up",
    amountStyle: TextStyle = MaterialTheme.typography.titleMedium,
    horizontalAlignment: Alignment.Horizontal = Alignment.End,
) {
    val open = balances.filter { it.amountMinor != 0L }
        .ifEmpty { listOf(CurrencyAmount(fallbackCurrency, 0L)) }
    Column(modifier = modifier, horizontalAlignment = horizontalAlignment) {
        open.forEach { balance ->
            BalanceText(
                amountMinor = balance.amountMinor,
                currency = balance.currency,
                labelPositive = labelPositive,
                labelNegative = labelNegative,
                labelZero = if (balances.any { it.approximate }) "about even" else labelZero,
                amountStyle = amountStyle,
                horizontalAlignment = horizontalAlignment,
                approximate = balance.approximate,
            )
        }
    }
}

/**
 * A balance for a list row. Several currencies are added up at the saved exchange rates so every
 * row stays the same height; opening the row shows each one exactly.
 */
@Composable
fun RowBalance(
    balances: List<CurrencyAmount>,
    convertedMinor: Long,
    displayCurrency: String,
    labelPositive: String = "owes you",
    labelNegative: String = "you owe",
) {
    val open = balances.filter { it.amountMinor != 0L }
    val single = open.singleOrNull()
    val approximate = open.size > 1 || balances.any { it.approximate }
    BalanceText(
        amountMinor = if (open.size > 1) convertedMinor else single?.amountMinor ?: 0L,
        currency = if (open.size > 1) displayCurrency else single?.currency ?: displayCurrency,
        labelPositive = labelPositive,
        labelNegative = labelNegative,
        labelZero = if (approximate) "about even" else "settled up",
        amountStyle = MaterialTheme.typography.titleSmall,
        approximate = approximate,
    )
}

/** "4 currencies" when a [RowBalance] is an estimate, so the ≈ explains itself. */
fun currencyNote(balances: List<CurrencyAmount>): String? =
    balances.count { it.amountMinor != 0L }.takeIf { it > 1 }?.let { "$it currencies" }
