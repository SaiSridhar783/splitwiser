package com.splitwiseclone.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.CurrencyAmount

/** Switches between one amount in the main currency and one for each. Only there when that makes a difference. */
@Composable
fun OneCurrencyButton(balances: List<CurrencyAmount>, mainCurrency: String, onChange: (Boolean) -> Unit) {
    val isOn = balances.any { it.approximate }
    if (!isOn && balances.none { it.currency != mainCurrency && it.amountMinor != 0L }) return
    TextButton(onClick = { onChange(!isOn) }, contentPadding = PaddingValues(0.dp)) {
        Text(if (isOn) "Show each currency" else "Show all in ${currencyLabel(mainCurrency)}")
    }
}
