package com.splitwiseclone.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.theme.SplitwiseTheme

/**
 * Displays a signed net balance using Emerald for owed-to-you (`> 0`),
 * Coral for you-owe (`< 0`), and muted slate for settled (`== 0`).
 */
@Composable
fun BalanceText(
    amountMinor: Long,
    currency: String,
    modifier: Modifier = Modifier,
    labelPositive: String = "owes you",
    labelNegative: String = "you owe",
    labelZero: String = "settled up",
    showLabel: Boolean = true,
    amountStyle: TextStyle = MaterialTheme.typography.titleMedium,
    labelStyle: TextStyle = MaterialTheme.typography.labelSmall,
    horizontalAlignment: Alignment.Horizontal = Alignment.End,
    minorUnitDigits: Int = MoneyFormatter.minorUnitDigits(currency),
) {
    val extended = SplitwiseTheme.colors
    val color = when {
        amountMinor > 0L -> extended.owedColor
        amountMinor < 0L -> extended.oweColor
        else -> extended.settledColor
    }
    val formatted = MoneyFormatter.format(
        amountMinor = amountMinor,
        currencyCode = currency,
        minorUnitDigits = minorUnitDigits,
        absolute = true,
    )
    val label = when {
        amountMinor > 0L -> labelPositive
        amountMinor < 0L -> labelNegative
        else -> labelZero
    }
    val spoken = if (amountMinor == 0L) labelZero else "$label $formatted"

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = spoken
        },
        horizontalAlignment = horizontalAlignment,
    ) {
        if (showLabel) {
            Text(
                text = label,
                style = labelStyle,
                color = color,
            )
        }
        if (amountMinor != 0L || !showLabel) {
            Text(
                text = formatted,
                style = amountStyle.copy(fontWeight = FontWeight.SemiBold),
                color = color,
                maxLines = 1,
            )
        }
    }
}
