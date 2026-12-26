package com.splitwiseclone.ui.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.SearchField
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.categoryIcon
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.currencyCodes
import com.splitwiseclone.ui.components.currencyLabel
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.expenses.ExpenseRow

@Composable
fun SearchScreen(
    container: AppContainer,
    initialGroupId: String? = null,
    initialFriendId: String? = null,
    onOpenExpense: (String) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.factory(container.engine))
    val state by vm.uiState.collectAsStateWithLifecycle()
    val usersById = remember(state.friends) { state.friends.associateBy { it.id } }

    LaunchedEffect(Unit) { vm.initialize(initialGroupId, initialFriendId) }

    Scaffold(
        modifier = modifier,
        topBar = {
            AppTopBar(title = "Search", onBack = onNavigateBack) {
                IconButton(onClick = vm::toggleFiltersExpanded) {
                    val count = state.activeFilterCount
                    BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = if (count > 0) "Filters, $count on" else "Filters",
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                item(key = "search") {
                    SearchField(
                        value = state.query,
                        onValueChange = vm::updateQuery,
                        placeholder = "Description, note or person",
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.executeSearch() }),
                    )
                }
                item(key = "filters") {
                    AnimatedVisibility(visible = state.showFilters) {
                        Filters(state = state, vm = vm, modifier = Modifier.padding(top = 12.dp))
                    }
                }
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(message, Modifier.padding(top = 12.dp), onDismiss = vm::clearError)
                    }
                }

                if (state.results.isEmpty()) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            val narrowed = state.query.isNotBlank() || state.activeFilterCount > 0
                            EmptyStateView(
                                icon = Icons.Default.SearchOff,
                                title = "No expenses found",
                                subtitle = if (narrowed) {
                                    "Try fewer words or clear the filters."
                                } else {
                                    "Expenses you add can be searched here."
                                },
                                actionLabel = if (narrowed) "Clear search" else null,
                                onAction = if (narrowed) vm::clearFilters else null,
                            )
                        }
                    }
                } else {
                    item(key = "count") {
                        val total = state.totalsByCurrency().joinToString(" + ") { (currency, amount) ->
                            MoneyFormatter.format(amount, currency)
                        }
                        val count = state.results.size
                        Column {
                            SectionHeader(if (count == 1) "1 expense" else "$count expenses")
                            if (total.isNotEmpty()) {
                                Text(
                                    text = total,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
                                )
                            }
                        }
                    }
                    cardItems(state.results, key = { it.id }) { expense ->
                        ExpenseRow(
                            expense = expense,
                            currentUserId = state.currentUserId,
                            usersById = usersById,
                            context = listOfNotNull(friendlyDate(expense.date), state.groupName(expense.groupId))
                                .joinToString(" · "),
                            onClick = { onOpenExpense(expense.id) },
                        )
                    }
                }
            }
            if (state.isLoading) BusyIndicator()
        }
    }
}

@Composable
private fun Filters(state: SearchUiState, vm: SearchViewModel, modifier: Modifier = Modifier) {
    val currency = state.selectedCurrency ?: state.defaultCurrency
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    ListCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DropdownField(
                    label = "Group",
                    selected = state.groupName(state.selectedGroupId) ?: "Any",
                    options = listOf(null to "Any") + state.groups.map { it.group.id to it.group.name },
                    onSelect = vm::selectGroup,
                    modifier = Modifier.weight(1f),
                )
                DropdownField(
                    label = "With",
                    selected = state.friends.firstOrNull { it.id == state.selectedFriendId }?.name ?: "Anyone",
                    options = listOf(null to "Anyone") + state.friends.map { it.id to it.name },
                    onSelect = vm::selectFriend,
                    modifier = Modifier.weight(1f),
                )
            }
            ChipRow {
                ChoiceChip("Any category", state.selectedCategory == null, onClick = { vm.selectCategory(null) })
                ExpenseCategory.entries.forEach { category ->
                    ChoiceChip(
                        label = categoryLabel(category),
                        icon = categoryIcon(category),
                        selected = state.selectedCategory == category,
                        onClick = { vm.selectCategory(category) },
                    )
                }
            }
            ChipRow {
                ChoiceChip("Any currency", state.selectedCurrency == null, onClick = { vm.selectCurrency(null) })
                currencyCodes(state.currencies, state.defaultCurrency).forEach { code ->
                    ChoiceChip(
                        label = currencyLabel(code),
                        selected = state.selectedCurrency.equals(code, ignoreCase = true),
                        onClick = { vm.selectCurrency(code) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DatePickerField(state.startDate.orEmpty(), vm::updateStartDate, Modifier.weight(1f), "From")
                DatePickerField(state.endDate.orEmpty(), vm::updateEndDate, Modifier.weight(1f), "To")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = state.minAmountInput,
                    onValueChange = vm::updateMinAmount,
                    label = "At least ($currency)",
                    keyboardOptions = decimal,
                    modifier = Modifier.weight(1f),
                )
                AppTextField(
                    value = state.maxAmountInput,
                    onValueChange = vm::updateMaxAmount,
                    label = "At most ($currency)",
                    keyboardOptions = decimal,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Switch) { vm.toggleIncludeDeleted(!state.includeDeleted) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Include deleted", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = state.includeDeleted, onCheckedChange = vm::toggleIncludeDeleted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Clear", onClick = vm::clearFilters, modifier = Modifier.weight(1f))
                PrimaryButton("Show results", onClick = vm::executeSearch, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DropdownField(
    label: String,
    selected: String,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        AppTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = label,
            trailingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            Modifier
                .matchParentSize()
                .clickable(onClickLabel = "Choose $label", role = Role.DropdownList) { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onSelect(id)
                        open = false
                    },
                )
            }
        }
    }
}
