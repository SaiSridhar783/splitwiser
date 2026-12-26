package com.splitwiseclone.ui.insights

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.CurrencyChip
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.theme.SplitwiseTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    initialGroupId: String? = null,
    initialFriendId: String? = null,
    onOpenExpense: (String) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(container.engine),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialGroupId, initialFriendId) {
        viewModel.initialize(initialGroupId, initialFriendId)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Search expenses") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::toggleFiltersExpanded) {
                        if (state.activeFilterCount > 0) {
                            BadgedBox(
                                badge = {
                                    Badge { Text(state.activeFilterCount.toString()) }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FilterList,
                                    contentDescription = "Toggle filters (${state.activeFilterCount} active)",
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = "Toggle filters",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::updateQuery,
                placeholder = { Text("Description, note, category, or friend…") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateQuery("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.executeSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            AnimatedVisibility(visible = state.showFilters) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SimpleEntityDropdown(
                                label = "Group",
                                selectedId = state.selectedGroupId,
                                allLabel = "All groups",
                                options = state.groups.map { it.group.id to it.group.name },
                                onSelect = viewModel::selectGroup,
                                modifier = Modifier.weight(1f),
                            )
                            SimpleEntityDropdown(
                                label = "Friend",
                                selectedId = state.selectedFriendId,
                                allLabel = "Anyone",
                                options = state.friends.map { it.id to it.name },
                                onSelect = viewModel::selectFriend,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Text(
                            text = "Category",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item(key = "cat_all") {
                                FilterChip(
                                    selected = state.selectedCategory == null,
                                    onClick = { viewModel.selectCategory(null) },
                                    label = { Text("All") },
                                )
                            }
                            items(ExpenseCategory.entries) { cat ->
                                FilterChip(
                                    selected = state.selectedCategory == cat,
                                    onClick = {
                                        viewModel.selectCategory(if (state.selectedCategory == cat) null else cat)
                                    },
                                    label = { Text(categoryLabel(cat)) },
                                )
                            }
                        }

                        val currencyCodes = remember(state.currencies) {
                            if (state.currencies.isNotEmpty()) state.currencies.map { it.code }
                            else MoneyFormatter.commonCurrencies
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item(key = "curr_all") {
                                FilterChip(
                                    selected = state.selectedCurrency == null,
                                    onClick = { viewModel.selectCurrency(null) },
                                    label = { Text("Any currency") },
                                )
                            }
                            items(currencyCodes, key = { it }) { code ->
                                CurrencyChip(
                                    currencyCode = code,
                                    selected = state.selectedCurrency.equals(code, ignoreCase = true),
                                    onClick = {
                                        viewModel.selectCurrency(
                                            if (state.selectedCurrency.equals(code, ignoreCase = true)) null else code,
                                        )
                                    },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DatePickerField(
                                dateIso = state.startDate.orEmpty(),
                                onDateSelected = viewModel::updateStartDate,
                                label = "From date",
                                modifier = Modifier.weight(1f),
                            )
                            DatePickerField(
                                dateIso = state.endDate.orEmpty(),
                                onDateSelected = viewModel::updateEndDate,
                                label = "To date",
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val activeCurrency = state.selectedCurrency ?: state.defaultCurrency
                            OutlinedTextField(
                                value = state.minAmountInput,
                                onValueChange = viewModel::updateMinAmount,
                                label = { Text("Min (${activeCurrency})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = state.maxAmountInput,
                                onValueChange = viewModel::updateMaxAmount,
                                label = { Text("Max (${activeCurrency})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Include deleted expenses",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = state.includeDeleted,
                                onCheckedChange = viewModel::toggleIncludeDeleted,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = viewModel::clearFilters,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Clear all")
                            }
                            Button(
                                onClick = viewModel::executeSearch,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Apply filters")
                            }
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                ErrorBanner(
                    message = state.errorMessage.orEmpty(),
                    onRetry = viewModel::executeSearch,
                    onDismiss = viewModel::clearError,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            // Results summary strip
            if (state.results.isNotEmpty()) {
                val totalsText = state.totalsByCurrency()
                    .joinToString(" · ") { (currency, total) ->
                        MoneyFormatter.format(total, currency)
                    }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${state.results.size} result${if (state.results.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (totalsText.isNotBlank()) {
                        Text(
                            text = "Total: $totalsText",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    state.isLoading && state.results.isEmpty() -> {
                        LoadingOverlay(message = "Searching…", overlay = false)
                    }
                    state.results.isEmpty() -> {
                        EmptyStateView(
                            icon = Icons.Default.SearchOff,
                            title = "No expenses found",
                            subtitle = "Adjust your search query or filters to broaden results.",
                            actionLabel = if (state.query.isNotBlank() || state.activeFilterCount > 0) {
                                "Reset search"
                            } else {
                                null
                            },
                            onAction = if (state.query.isNotBlank() || state.activeFilterCount > 0) {
                                viewModel::clearFilters
                            } else {
                                null
                            },
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(state.results, key = { it.id }) { expense ->
                                SearchResultCard(
                                    expense = expense,
                                    groupName = state.groupName(expense.groupId),
                                    yourNetMinor = state.yourNetForExpense(expense),
                                    onClick = { onOpenExpense(expense.id) },
                                )
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }

                if (state.isLoading && state.results.isNotEmpty()) {
                    LoadingOverlay(message = "Filtering…")
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    expense: Expense,
    groupName: String?,
    yourNetMinor: Long,
    onClick: () -> Unit,
) {
    val extended = SplitwiseTheme.colors
    val formattedTotal = MoneyFormatter.format(expense.totalMinor, expense.currency)
    val textDecoration = if (expense.isDeleted) TextDecoration.LineThrough else TextDecoration.None

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "${expense.description}, $formattedTotal on ${expense.date}"
            },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryBadge(category = expense.category, size = 42.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = expense.description,
                        style = MaterialTheme.typography.titleSmall.copy(textDecoration = textDecoration),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (expense.isDeleted) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                text = "Deleted",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = buildString {
                        append(expense.date)
                        if (!groupName.isNullOrBlank()) {
                            append(" · ")
                            append(groupName)
                        }
                        append(" · ")
                        append(categoryLabel(expense.category))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (expense.notes.isNotBlank()) {
                    Text(
                        text = expense.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formattedTotal,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        textDecoration = textDecoration,
                    ),
                )
                if (!expense.isDeleted && yourNetMinor != 0L) {
                    val color = if (yourNetMinor > 0L) extended.owedColor else extended.oweColor
                    val prefix = if (yourNetMinor > 0L) "lent" else "owe"
                    Text(
                        text = "$prefix ${MoneyFormatter.format(yourNetMinor, expense.currency, absolute = true)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleEntityDropdown(
    label: String,
    selectedId: String?,
    allLabel: String,
    options: List<Pair<String, String>>,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedId }?.second ?: allLabel

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(allLabel) },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    },
                )
            }
        }
    }
}
