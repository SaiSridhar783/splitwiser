package com.splitwiseclone.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.BudgetStatus
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ChipFlow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.CurrencyChips
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.Meter
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.categoryIcon
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.currencyCodes
import com.splitwiseclone.ui.components.monthTitle
import com.splitwiseclone.ui.theme.SplitwiseTheme
import com.splitwiseclone.ui.theme.tabular

private const val NEARLY_USED_BP = 8_000L
private const val FULLY_USED_BP = 10_000L

private fun budgetName(category: ExpenseCategory?): String =
    category?.let(::categoryLabel) ?: "All spending"

/** How much of a budget is gone. The wording carries the state; the colour only reinforces it. */
@Composable
fun BudgetRow(
    status: BudgetStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val budget = status.budget
    val over = status.usedBp > FULLY_USED_BP
    val color = when {
        over -> SplitwiseTheme.colors.oweColor
        status.usedBp >= NEARLY_USED_BP -> SplitwiseTheme.colors.warningColor
        else -> MaterialTheme.colorScheme.primary
    }
    val left = MoneyFormatter.format(status.remainingMinor, budget.currency, absolute = true)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (budget.category != null) {
                CategoryBadge(budget.category)
            } else {
                IconTile(Icons.Default.PieChart)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(budgetName(budget.category), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle ?: "${status.usedBp / 100}% used",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (over) "$left over" else "$left left",
                    style = MaterialTheme.typography.titleSmall.tabular,
                    color = if (over) color else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "of ${MoneyFormatter.format(budget.amountMinor, budget.currency)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Meter(fraction = status.usedBp / FULLY_USED_BP.toFloat(), color = color)
    }
}

@Composable
fun BudgetsScreen(
    container: AppContainer,
    onNavigateBack: () -> Unit,
    onDataChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: BudgetsViewModel = viewModel(
        factory = remember(container.engine) { BudgetsViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<BudgetStatus?>(null) }
    var creating by remember { mutableStateOf(false) }
    val closeDialog = {
        editing = null
        creating = false
        vm.clearError()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            AppTopBar(title = "Budgets", onBack = onNavigateBack) {
                IconButton(onClick = { creating = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Add budget")
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            ) {
                if (state.budgets.isEmpty()) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.PieChart,
                                title = "Plan the month",
                                subtitle = "Set a limit for everything, or for one category like dining. " +
                                    "Only your own share of each bill counts towards it.",
                                actionLabel = "Add a budget",
                                onAction = { creating = true },
                            )
                        }
                    }
                } else {
                    item(key = "month") {
                        MonthSwitcher(
                            title = monthTitle(state.month.toString()),
                            onPrevious = { vm.changeMonth(-1) },
                            onNext = { vm.changeMonth(1) },
                        )
                    }
                    cardItems(state.budgets, key = { it.budget.id }) { status ->
                        BudgetRow(status = status, onClick = { editing = status })
                    }
                    item(key = "note") {
                        Text(
                            text = "Counts your own share of each expense, not the full bill.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp),
                        )
                    }
                }
                if (state.errorMessage != null && editing == null && !creating) {
                    item(key = "error") {
                        ErrorBanner(state.errorMessage.orEmpty(), onDismiss = vm::clearError)
                    }
                }
            }
            if (state.isLoading) BusyIndicator()
        }
    }

    if (creating || editing != null) {
        BudgetDialog(
            existing = editing,
            taken = state.budgets.map { it.budget.category },
            defaultCurrency = state.defaultCurrency,
            currencies = state.currencies,
            errorMessage = state.errorMessage,
            onSave = { category, amount, currency ->
                vm.save(category, amount, currency) {
                    closeDialog()
                    onDataChanged()
                }
            },
            onDelete = { id ->
                vm.delete(id) {
                    closeDialog()
                    onDataChanged()
                }
            },
            onDismiss = closeDialog,
        )
    }
}

@Composable
private fun MonthSwitcher(title: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
        }
    }
}

@Composable
private fun BudgetDialog(
    existing: BudgetStatus?,
    taken: List<ExpenseCategory?>,
    defaultCurrency: String,
    currencies: List<CurrencyInfo>,
    errorMessage: String?,
    onSave: (ExpenseCategory?, String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val budget = existing?.budget
    val choices = remember(taken) { (listOf(null) + ExpenseCategory.entries).filter { it !in taken } }
    var category by remember { mutableStateOf(if (budget != null) budget.category else choices.firstOrNull()) }
    var currency by remember { mutableStateOf(budget?.currency ?: defaultCurrency) }
    var amount by remember {
        mutableStateOf(budget?.let { MoneyFormatter.toPlainDecimal(it.amountMinor, it.currency) }.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (budget == null) "New budget" else "${budgetName(budget.category)} budget") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AppTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = "Limit each month",
                    prefix = MoneyFormatter.currencySymbol(currency),
                    error = errorMessage,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                CurrencyChips(
                    codes = remember(currencies) { currencyCodes(currencies, currency) },
                    selected = currency,
                    onSelect = { currency = it },
                )
                if (budget == null) {
                    Text("Covers", style = MaterialTheme.typography.titleSmall)
                    ChipFlow {
                        choices.forEach { choice ->
                            ChoiceChip(
                                label = budgetName(choice),
                                icon = choice?.let(::categoryIcon) ?: Icons.Default.PieChart,
                                selected = category == choice,
                                onClick = { category = choice },
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    SecondaryButton(
                        text = "Remove this budget",
                        onClick = { onDelete(budget.id) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(category, amount, currency) }, enabled = amount.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
