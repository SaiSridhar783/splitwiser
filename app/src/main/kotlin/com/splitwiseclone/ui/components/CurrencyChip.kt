package com.splitwiseclone.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.MoneyFormatter

fun currencyLabel(currencyCode: String): String {
    val code = currencyCode.uppercase()
    val symbol = MoneyFormatter.currencySymbol(code).trim()
    return if (symbol.equals(code, ignoreCase = true)) code else "$symbol $code"
}

/** The engine's currencies, with [first] moved to the front. */
fun currencyCodes(currencies: List<CurrencyInfo>, first: String): List<String> {
    val all = currencies.map { it.code }.ifEmpty { MoneyFormatter.commonCurrencies }
    return (listOf(first.uppercase()) + all).distinct()
}

@Composable
fun CurrencyChips(
    codes: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ChipRow(modifier) {
        codes.forEach { code ->
            ChoiceChip(
                label = currencyLabel(code),
                selected = selected.equals(code, ignoreCase = true),
                onClick = { onSelect(code) },
            )
        }
    }
}
