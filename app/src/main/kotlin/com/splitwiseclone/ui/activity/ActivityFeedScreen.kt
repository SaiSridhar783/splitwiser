package com.splitwiseclone.ui.activity

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ActivityItem
import com.splitwiseclone.bridge.ActivityType
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.SearchField
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.balanceColor
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ActivityFeedScreen(
    container: AppContainer,
    onOpenExpense: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    refreshVersion: Int = 0,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: ActivityViewModel = viewModel(factory = ActivityViewModel.factory(container.engine))
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.loadInitial() }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh()
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        vm.clearInfo()
    }

    LaunchedEffect(state.dataChangedSignal) {
        if (state.dataChangedSignal > 0) {
            vm.consumeDataChanged()
            onDataChanged()
        }
    }

    val days = remember(state.items) { state.items.groupBy { activityDay(it.timestamp) } }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = { AppTopBar(title = "Activity") },
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                        placeholder = "Search activity",
                    )
                }
                item(key = "filters") {
                    ChipRow(Modifier.padding(top = 12.dp)) {
                        ActivityCategoryFilter.entries.forEach { category ->
                            ChoiceChip(
                                label = category.label,
                                selected = state.selectedCategory == category,
                                onClick = { vm.selectCategory(category) },
                            )
                        }
                        DropdownChip(
                            label = state.groupName(state.selectedGroupId) ?: "Group",
                            active = state.selectedGroupId != null,
                            options = state.groups.map { it.group.id to it.group.name },
                            allLabel = "All groups",
                            onSelect = vm::selectGroupFilter,
                        )
                        DropdownChip(
                            label = state.friends.firstOrNull { it.id == state.selectedFriendId }?.name ?: "Friend",
                            active = state.selectedFriendId != null,
                            options = state.friends.map { it.id to it.name },
                            allLabel = "All friends",
                            onSelect = vm::selectFriendFilter,
                        )
                    }
                }
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(
                            message = message,
                            onRetry = vm::refresh,
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
                if (state.items.isEmpty() && !state.isLoading) {
                    item(key = "empty") {
                        val filtered = state.hasActiveFilters
                        EmptyStateView(
                            icon = Icons.Default.History,
                            title = if (filtered) "Nothing matches" else "No activity yet",
                            subtitle = if (filtered) {
                                "Try a different search or filter."
                            } else {
                                "Every expense, payment and change is listed here as it happens."
                            },
                            actionLabel = if (filtered) "Clear filters" else null,
                            onAction = if (filtered) vm::clearFilters else null,
                        )
                    }
                }
                days.forEach { (day, items) ->
                    item(key = "day_$day") { SectionHeader(friendlyDate(day)) }
                    cardItems(items, key = { it.id }) { item ->
                        val expenseId = item.expenseId
                        val restorable = item.activityType == ActivityType.EXPENSE_DELETED &&
                            expenseId != null && expenseId in state.restorableExpenseIds
                        ActivityRow(
                            item = item,
                            groupName = state.groupName(item.groupId),
                            onClick = when {
                                expenseId != null -> ({ onOpenExpense(expenseId) })
                                item.groupId != null -> ({ onOpenGroup(item.groupId) })
                                else -> null
                            },
                            onRestore = if (restorable) {
                                { vm.restoreExpense(expenseId) }
                            } else {
                                null
                            },
                            isRestoring = state.isRestoringId == expenseId,
                        )
                    }
                }
            }
            if (state.isLoading) BusyIndicator()
        }
    }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    groupName: String?,
    onClick: (() -> Unit)?,
    onRestore: (() -> Unit)?,
    isRestoring: Boolean,
) {
    // A payment only moves an existing balance, so it gets no plus or minus of its own.
    val impact = item.userNetImpactMinor.takeUnless { item.settlementId != null }
    val currency = item.currency
    ListRow(
        title = item.summary,
        titleMaxLines = 3,
        subtitle = listOfNotNull(formatTimestampTime(item.timestamp), groupName).joinToString(" · "),
        onClick = onClick,
        leading = { IconTile(activityIcon(item.activityType)) },
        trailing = if (onRestore != null) {
            {
                TextButton(onClick = onRestore, enabled = !isRestoring) { Text("Restore") }
            }
        } else if (impact != null && impact != 0L && !currency.isNullOrBlank()) {
            {
                Text(
                    text = MoneyFormatter.format(impact, currency, showPlusSign = true),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold).tabular,
                    color = balanceColor(impact),
                )
            }
        } else {
            null
        },
    )
}

@Composable
private fun DropdownChip(
    label: String,
    active: Boolean,
    options: List<Pair<String, String>>,
    allLabel: String,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ChoiceChip(
            label = label,
            selected = active,
            onClick = { open = true },
            trailing = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null to allLabel) + options).forEach { (id, name) ->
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

private fun activityIcon(type: ActivityType): ImageVector = when (type) {
    ActivityType.EXPENSE_ADDED -> Icons.AutoMirrored.Filled.ReceiptLong
    ActivityType.EXPENSE_UPDATED, ActivityType.GROUP_UPDATED, ActivityType.FRIEND_UPDATED -> Icons.Default.Edit
    ActivityType.EXPENSE_RESTORED -> Icons.Default.RestoreFromTrash
    ActivityType.SETTLEMENT_ADDED, ActivityType.SETTLEMENT_UPDATED -> Icons.Default.Payments
    ActivityType.COMMENT_ADDED, ActivityType.COMMENT_DELETED -> Icons.Default.ChatBubbleOutline
    ActivityType.GROUP_CREATED, ActivityType.MEMBER_ADDED, ActivityType.MEMBER_REMOVED -> Icons.Default.Group
    ActivityType.GROUP_ARCHIVED -> Icons.Default.Archive
    ActivityType.FRIEND_ADDED -> Icons.Default.PersonAdd
    ActivityType.RECURRING_CREATED,
    ActivityType.RECURRING_UPDATED,
    ActivityType.RECURRING_GENERATED,
    -> Icons.Default.Repeat
    ActivityType.DATA_IMPORTED -> Icons.Default.Download
    ActivityType.EXPENSE_DELETED,
    ActivityType.SETTLEMENT_DELETED,
    ActivityType.GROUP_DELETED,
    ActivityType.FRIEND_REMOVED,
    ActivityType.RECURRING_DELETED,
    -> Icons.Default.DeleteOutline
}

/** The local calendar day of an activity, as an ISO date. */
private fun activityDay(isoTimestamp: String): String =
    runCatching {
        Instant.parse(isoTimestamp).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrDefault(isoTimestamp.take(10))

private fun formatTimestampTime(isoTimestamp: String): String =
    runCatching {
        Instant.parse(isoTimestamp)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("h:mm a"))
    }.getOrElse { isoTimestamp }
