package com.splitwiseclone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.RowBalance
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.SplitBar
import com.splitwiseclone.ui.components.SplitPart
import com.splitwiseclone.ui.components.currencyNote
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.components.monthTitle
import com.splitwiseclone.ui.expenses.ExpenseRow
import com.splitwiseclone.ui.plan.BudgetRow
import com.splitwiseclone.ui.plan.RecurringRow
import com.splitwiseclone.ui.theme.BrandCoral
import com.splitwiseclone.ui.theme.BrandEmerald
import com.splitwiseclone.ui.theme.BrandMint

private const val BALANCES_SHOWN = 4
private const val BILLS_SHOWN = 3

@Composable
fun HomeScreen(
    container: AppContainer,
    refreshVersion: Int,
    onQuickAdd: (String) -> Unit,
    onOpenFriend: (String) -> Unit,
    onOpenFriends: () -> Unit,
    onOpenGroups: () -> Unit,
    onJoinGroup: () -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenActivity: () -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenSearch: () -> Unit,
    onDataChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: HomeViewModel = viewModel(
        factory = remember(container.engine) { HomeViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh()
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            AppTopBar(title = "Home") {
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Default.Search, contentDescription = "Search expenses")
                }
                IconButton(onClick = onOpenInsights) {
                    Icon(Icons.Default.Insights, contentDescription = "Spending insights")
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
            ) {
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(
                            message = message,
                            onRetry = vm::refresh,
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }

                if (state.isBrandNew) {
                    item(key = "welcome") {
                        GettingStarted(
                            onAddFriend = onOpenFriends,
                            onCreateGroup = onOpenGroups,
                            onJoinGroup = onJoinGroup.takeIf { container.sync.available },
                            onLoadSample = { vm.loadSampleData(onDataChanged) },
                        )
                    }
                    return@LazyColumn
                }

                state.balances?.let { balances ->
                    item(key = "balance") { BalancePanel(balances) }
                }

                item(key = "quick_add") {
                    QuickAddField(
                        text = state.quickText,
                        exampleFriend = state.friends.firstOrNull()?.user?.name?.substringBefore(' '),
                        onTextChange = vm::updateQuickText,
                        onSubmit = {
                            val text = state.quickText.trim()
                            if (text.isNotEmpty()) {
                                vm.updateQuickText("")
                                onQuickAdd(text)
                            }
                        },
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }

                if (state.openBalances.isNotEmpty()) {
                    item(key = "people_header") {
                        SectionHeader(
                            title = "To settle",
                            actionLabel = if (state.openBalances.size > BALANCES_SHOWN) "See all" else null,
                            onActionClick = onOpenFriends,
                        )
                    }
                    item(key = "people") {
                        ListCard {
                            state.openBalances.take(BALANCES_SHOWN).forEachIndexed { index, friend ->
                                if (index > 0) RowDivider()
                                OpenBalanceRow(friend) { onOpenFriend(friend.user.id) }
                            }
                        }
                    }
                }

                if (state.upcoming.isNotEmpty()) {
                    item(key = "bills_header") {
                        SectionHeader("Upcoming bills", actionLabel = "Manage", onActionClick = onOpenRecurring)
                    }
                    item(key = "bills") {
                        ListCard {
                            state.upcoming.take(BILLS_SHOWN).forEachIndexed { index, rule ->
                                if (index > 0) RowDivider()
                                RecurringRow(
                                    rule = rule,
                                    context = rule.groupId?.let(state.groupNames::get),
                                    showFrequency = false,
                                    onClick = onOpenRecurring,
                                )
                            }
                        }
                    }
                }

                item(key = "budget_header") {
                    SectionHeader(
                        title = "Budget",
                        actionLabel = if (state.budget != null) "Manage" else null,
                        onActionClick = onOpenBudgets,
                    )
                }
                item(key = "budget") {
                    ListCard {
                        val budget = state.budget
                        if (budget != null) {
                            BudgetRow(status = budget, onClick = onOpenBudgets, subtitle = monthTitle(budget.month))
                        } else {
                            ListRow(
                                title = "Set a monthly budget",
                                subtitle = "Track your own share of what you spend",
                                onClick = onOpenBudgets,
                                trailing = { RowChevron() },
                            )
                        }
                    }
                }

                if (state.recent.isNotEmpty()) {
                    item(key = "recent_header") {
                        SectionHeader("Recent expenses", actionLabel = "Activity", onActionClick = onOpenActivity)
                    }
                    item(key = "recent") {
                        ListCard {
                            state.recent.forEachIndexed { index, expense ->
                                if (index > 0) RowDivider()
                                ExpenseRow(
                                    expense = expense,
                                    currentUserId = state.currentUser?.id,
                                    usersById = state.usersById,
                                    context = listOfNotNull(
                                        friendlyDate(expense.date),
                                        expense.groupId?.let(state.groupNames::get),
                                    ).joinToString(" · "),
                                    onClick = { onOpenExpense(expense.id) },
                                )
                            }
                        }
                    }
                }
            }
            if (state.isLoading) BusyIndicator()
        }
    }
}

/** Where you stand overall. The bar is what you are owed against what you owe. */
@Composable
private fun BalancePanel(balances: BalancesSummary) {
    val net = balances.netConvertedMinor
    val currency = balances.displayCurrency
    val owed = MoneyFormatter.format(balances.totalYouAreOwedMinor, currency)
    val owe = MoneyFormatter.format(balances.totalYouOweMinor, currency)
    val open = balances.totalYouAreOwedMinor > 0L || balances.totalYouOweMinor > 0L

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = BrandEmerald,
        contentColor = Color.White,
    ) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 22.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    text = when {
                        net > 0L -> "Overall, you are owed"
                        net < 0L -> "Overall, you owe"
                        open -> "Overall, you break even"
                        else -> "You are all settled up"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.82f),
                )
                Text(
                    text = MoneyFormatter.format(net, currency, absolute = true),
                    style = MaterialTheme.typography.displayMedium,
                    maxLines = 1,
                )
            }
            if (open) {
                Spacer(Modifier.height(18.dp))
                SplitBar(
                    parts = listOf(
                        SplitPart("owed", balances.totalYouAreOwedMinor, BrandMint),
                        SplitPart("owe", balances.totalYouOweMinor, BrandCoral),
                    ),
                    description = "Owed to you $owed, you owe $owe",
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    PanelFigure("Owed to you", owed, BrandMint)
                    PanelFigure("You owe", owe, BrandCoral, Alignment.End)
                }
            }
            if (balances.byCurrency.size > 1) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "${balances.byCurrency.size} currencies, converted to $currency at your saved rates",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
private fun PanelFigure(
    label: String,
    amount: String,
    dot: Color,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(horizontalAlignment = alignment) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.82f))
        }
        Text(amount, style = MaterialTheme.typography.titleLarge)
    }
}

/** One line in plain words; the engine turns it into a filled-in expense to check and save. */
@Composable
private fun QuickAddField(
    text: String,
    exampleFriend: String?,
    onTextChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppTextField(
        value = text,
        onValueChange = onTextChange,
        placeholder = "Dinner 40 with ${exampleFriend ?: "a friend"} yesterday",
        onCanvas = true,
        trailingIcon = {
            FilledIconButton(onClick = onSubmit, enabled = text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Add this expense")
            }
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { onSubmit() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun OpenBalanceRow(friend: FriendSummary, onClick: () -> Unit) {
    ListRow(
        title = friend.user.name,
        subtitle = currencyNote(friend.balancesByCurrency),
        onClick = onClick,
        leading = { AvatarCircle(friend.user.name, friend.user.avatarColor) },
        trailing = {
            RowBalance(friend.balancesByCurrency, friend.convertedNetMinor, friend.displayCurrency)
        },
    )
}

@Composable
private fun GettingStarted(
    onAddFriend: () -> Unit,
    onCreateGroup: () -> Unit,
    onJoinGroup: (() -> Unit)?,
    onLoadSample: () -> Unit,
) {
    Column {
        Text(
            text = "Split your first bill",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )
        Text(
            text = "Add the people you share costs with, and Splitwiser keeps track of who owes whom. " +
                "Everything stays on this phone unless you share a group.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 20.dp),
        )
        ListCard {
            ListRow(
                title = "Add a friend",
                subtitle = "For one-off costs between two people",
                onClick = onAddFriend,
                leading = { IconTile(Icons.Default.PersonAdd) },
                trailing = { RowChevron() },
            )
            RowDivider()
            ListRow(
                title = "Create a group",
                subtitle = "For a trip, a flat or a regular dinner",
                onClick = onCreateGroup,
                leading = { IconTile(Icons.Default.Groups) },
                trailing = { RowChevron() },
            )
            if (onJoinGroup != null) {
                RowDivider()
                ListRow(
                    title = "Join with a code",
                    subtitle = "For a group someone shared with you",
                    onClick = onJoinGroup,
                    leading = { IconTile(Icons.Default.GroupAdd) },
                    trailing = { RowChevron() },
                )
            }
            RowDivider()
            ListRow(
                title = "Look around with sample data",
                subtitle = "You can erase it later from Account",
                onClick = onLoadSample,
                leading = { IconTile(Icons.Default.Science) },
                trailing = { RowChevron() },
            )
        }
    }
}
