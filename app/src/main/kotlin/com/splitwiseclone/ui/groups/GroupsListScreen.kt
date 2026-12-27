package com.splitwiseclone.ui.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.RowBalance
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.balanceColor
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.shownAmount
import com.splitwiseclone.ui.expenses.nameOf
import com.splitwiseclone.ui.plan.RecurringRow
import com.splitwiseclone.ui.share.rememberSignIn
import com.splitwiseclone.ui.share.signedInMessage
import com.splitwiseclone.ui.theme.tabular

private const val BILLS_SHOWN = 3
private const val DEBTS_SHOWN = 2

/** The first screen: where you stand, then every group with who owes whom. */
@Composable
fun GroupsListScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenGroup: (String) -> Unit,
    onJoinGroup: () -> Unit,
    onQuickAdd: (String) -> Unit,
    onOpenFriends: () -> Unit,
    onOpenRecurring: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenSearch: () -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: GroupsListViewModel = viewModel(
        factory = remember(container.engine) { GroupsListViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }
    val user by container.sync.user.collectAsStateWithLifecycle()
    val isArriving by container.sync.arriving.collectAsStateWithLifecycle()
    val signIn = rememberSignIn(container.sync) { groups, error ->
        if (groups != null) onDataChanged()
        (error ?: groups?.let(::signedInMessage))?.let(vm::showStatus)
    }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh(showLoading = false)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearStatus()
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.statusBars,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(title = "Groups") {
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Default.Search, contentDescription = "Search expenses")
                }
                IconButton(onClick = onOpenInsights) {
                    Icon(Icons.Default.Insights, contentDescription = "Spending insights")
                }
                IconButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.GroupAdd, contentDescription = "Create a group")
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
            ) {
                state.errorMessage?.let { msg ->
                    item(key = "error") {
                        ErrorBanner(
                            message = msg,
                            onRetry = { vm.refresh(showLoading = false) },
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }

                if (state.isLoading) return@LazyColumn
                if (state.isBrandNew && isArriving) {
                    item(key = "arriving") {
                        Text(
                            text = "Getting your groups",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                        )
                    }
                    return@LazyColumn
                }
                if (state.isBrandNew) {
                    item(key = "welcome") {
                        GettingStarted(
                            onSignIn = signIn.takeIf { container.sync.available && user == null },
                            isSignedIn = user != null,
                            onAddFriend = onOpenFriends,
                            onCreateGroup = { showCreateDialog = true },
                            onJoinGroup = onJoinGroup.takeIf { container.sync.available },
                            onLoadSample = { vm.loadSampleData(onDataChanged) },
                        )
                    }
                    return@LazyColumn
                }

                state.balances?.let { item(key = "balance") { BalancePanel(it) } }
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
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }

                val shown = state.shownGroups
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        EmptyStateView(
                            icon = Icons.Default.Groups,
                            title = "No groups yet",
                            subtitle = "Make one for a trip, a flat, or anything you regularly split.",
                        )
                    }
                }
                val names = state.friends.associate { it.user.id to it.user }
                cardItems(shown, key = { it.group.id }) { summary ->
                    BigGroupRow(summary, state.currentUser?.id, names) { onOpenGroup(summary.group.id) }
                }
                item(key = "more") {
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton("New group", { showCreateDialog = true }, Modifier.weight(1f), Icons.Default.GroupAdd)
                        if (container.sync.available) {
                            SecondaryButton("Join with a code", onJoinGroup, Modifier.weight(1f))
                        }
                    }
                }
                if (state.groups.any { it.group.isArchived }) {
                    item(key = "archived") {
                        TextButton(
                            onClick = vm::toggleShowArchived,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        ) {
                            Text(if (state.showArchived) "Hide archived groups" else "Show archived groups")
                        }
                    }
                }

                if (state.upcoming.isNotEmpty()) {
                    item(key = "bills_header") {
                        SectionHeader("Upcoming bills", actionLabel = "Manage", onActionClick = onOpenRecurring)
                    }
                    cardItems(state.upcoming.take(BILLS_SHOWN), key = { it.id }) { rule ->
                        RecurringRow(
                            rule = rule,
                            context = state.groups.firstOrNull { it.group.id == rule.groupId }?.group?.name,
                            showFrequency = false,
                            onClick = onOpenRecurring,
                        )
                    }
                }
            }
            if (state.isLoading || state.isBusy || isArriving) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showCreateDialog) {
        CreateEditGroupDialog(
            availableFriends = state.friends,
            currencies = state.currencies,
            defaultCurrency = state.defaultCurrency,
            isBusy = state.isBusy,
            onDismiss = { showCreateDialog = false },
            onSave = { name, type, memberIds, newPeople, simplify, splitMode, currency ->
                vm.createGroup(
                    name = name,
                    groupType = type,
                    memberIds = memberIds,
                    newPeople = newPeople,
                    simplifyDebts = simplify,
                    defaultSplitMode = splitMode,
                    defaultCurrency = currency,
                    onCreated = { id ->
                        showCreateDialog = false
                        onDataChanged()
                        onOpenGroup(id)
                    },
                )
            },
        )
    }
}

fun peopleCount(count: Int): String = if (count == 1) "Just you" else "$count people"

/** Comes from the id, so a shared group has the same colour for everyone in it, here and on the website. */
private val GroupColors =
    listOf(0xFF0E8F73, 0xFFE0562A, 0xFF4F5BD5, 0xFFB83B7E, 0xFF2479C7, 0xFFB7791F).map { Color(it) }

@Composable
fun GroupBadge(group: Group, size: Dp) {
    IconTile(
        icon = groupTypeIcon(group.groupType),
        size = size,
        tint = Color.White,
        background = GroupColors[group.id.sumOf { it.code } % GroupColors.size],
    )
}

@Composable
private fun BigGroupRow(
    summary: GroupSummary,
    currentUserId: String?,
    usersById: Map<String, User>,
    onClick: () -> Unit,
) {
    val balances = summary.yourBalancesByCurrency
    val yours = balances.singleOrNull() ?: CurrencyAmount(summary.displayCurrency, summary.yourConvertedNetMinor, approximate = true)
    val net = yours.amountMinor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GroupBadge(summary.group, size = 64.dp)
        Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
            Text(
                text = summary.group.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    balances.isEmpty() -> if (summary.expenseCount == 0) "No expenses yet" else "Settled up"
                    net == 0L -> "About even"
                    else -> (if (net < 0L) "You owe " else "You are owed ") + shownAmount(net, yours.currency, yours.approximate)
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).tabular,
                color = if (balances.isEmpty() || net == 0L) MaterialTheme.colorScheme.onSurfaceVariant else balanceColor(net),
            )
            summary.yourDebts.take(DEBTS_SHOWN).forEach { DebtLine(it, currentUserId, usersById) }
            val more = summary.yourDebts.size - DEBTS_SHOWN
            if (more > 0) Aside("and $more more")
            if (summary.group.isArchived) Aside("Archived")
        }
    }
}

@Composable
private fun Aside(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** "Alex owes you ₹500.00", from your side of it. */
@Composable
internal fun DebtLine(debt: DebtEdge, currentUserId: String?, usersById: Map<String, User>) {
    val isOwed = debt.toUserId == currentUserId
    val other = nameOf(if (isOwed) debt.fromUserId else debt.toUserId, currentUserId, usersById).substringBefore(' ')
    val color = balanceColor(if (isOwed) 1L else -1L)
    Text(
        text = buildAnnotatedString {
            append(if (isOwed) "$other owes you " else "You owe $other ")
            withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) {
                append(shownAmount(debt.amountMinor, debt.currency, debt.approximate))
            }
        },
        style = MaterialTheme.typography.bodyMedium.tabular,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun GroupRow(
    summary: GroupSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spent = summary.totalSpentByCurrency
        .joinToString(" + ") { shownAmount(it.amountMinor, it.currency, it.approximate) }
    ListRow(
        title = summary.group.name,
        subtitle = listOfNotNull(
            "Archived".takeIf { summary.group.isArchived },
            peopleCount(summary.memberCount),
            "$spent spent".takeIf { spent.isNotEmpty() },
        ).joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
        leading = { GroupBadge(summary.group, size = 44.dp) },
        trailing = {
            RowBalance(
                balances = summary.yourBalancesByCurrency,
                convertedMinor = summary.yourConvertedNetMinor,
                displayCurrency = summary.displayCurrency,
                labelPositive = "you get back",
            )
        },
    )
}
