package com.splitwiseclone.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.MoneyFormatter

/** Large amount with its currency beside it; tapping the currency opens the list underneath. */
@Composable
fun AmountField(
    amount: String,
    onAmountChange: (String) -> Unit,
    currency: String,
    onCurrencyChange: (String) -> Unit,
    currencies: List<CurrencyInfo>,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    caption: String? = null,
    /** Ready to type as soon as the screen opens. */
    autoFocus: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (autoFocus) focus.requestFocus() }
    var choosingCurrency by remember { mutableStateOf(false) }
    // Long amounts step down a size instead of running off the screen.
    val base = if (amount.length <= 8) {
        MaterialTheme.typography.displayLarge
    } else {
        MaterialTheme.typography.displaySmall
    }
    val style = base.copy(color = MaterialTheme.colorScheme.onBackground)

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChoiceChip(
                label = currency,
                selected = false,
                onClick = { choosingCurrency = !choosingCurrency },
                trailing = {
                    Icon(Icons.Default.KeyboardArrowDown, "Change currency", Modifier.size(18.dp))
                },
            )
            Spacer(Modifier.width(12.dp))
            Text(MoneyFormatter.currencySymbol(currency).trim(), style = style)
            BasicTextField(
                value = amount,
                onValueChange = onAmountChange,
                readOnly = readOnly,
                textStyle = style,
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .width(IntrinsicSize.Min)
                    .widthIn(min = 40.dp)
                    .focusRequester(focus)
                    .semantics { contentDescription = "Amount" },
                decorationBox = { field ->
                    if (amount.isEmpty()) {
                        Text("0", style = style, color = MaterialTheme.colorScheme.outline)
                    }
                    field()
                },
            )
        }
        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = choosingCurrency) {
            CurrencyChips(
                codes = remember(currencies) { currencyCodes(currencies, currency) },
                selected = currency,
                onSelect = {
                    onCurrencyChange(it)
                    choosingCurrency = false
                },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
