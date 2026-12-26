package com.splitwiseclone.ui.components

import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.splitwiseclone.bridge.MoneyFormatter

/**
 * Compact ISO 4217 currency selector/display chip.
 */
@Composable
fun CurrencyChip(
    currencyCode: String,
    selected: Boolean = false,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val code = currencyCode.uppercase()
    val symbol = MoneyFormatter.currencySymbol(code).trim()
    val label = if (symbol.equals(code, ignoreCase = true)) code else "$symbol $code"

    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
            )
        },
    )
}
