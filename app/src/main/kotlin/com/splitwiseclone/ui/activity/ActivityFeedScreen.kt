package com.splitwiseclone.ui.activity

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ActivityItem
import com.splitwiseclone.bridge.ActivityType
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.theme.SplitwiseTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityFeedScreen(
    container: AppContainer,
    onOpenExpense: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenSearch: () -> Unit,
    refreshVersion: Int = 0,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val viewModel: ActivityViewModel = viewModel(
        factory = ActivityViewModel.factory(container.engine),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.loadInitial()
    }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) {
            viewModel.refresh()
        }
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearInfo()
    }

    LaunchedEffect(state.dataChangedSignal) {
        if (state.dataChangedSignal > 0) {
            viewModel.consumeDataChanged()
            onDataChanged()
        }
    }

    val groupedItems = remember(state.items) {
        state.items.groupBy { item -> activityDateHeader(item.timestamp) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Activity") },
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Open global search",
                        )
                    }
                    IconButton(onClick = viewModel::refresh) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh activity feed",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::updateQuery,
                placeholder = { Text("Search activity, bills, or notes…") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateQuery("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear search query",
                            )
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            // Filter chips row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ActivityCategoryFilter.entries) { category ->
                    FilterChip(
                        selected = state.selectedCategory == category,
                        onClick = { viewModel.selectCategory(category) },
                        label = { Text(category.label) },
                    )
                }

                item(key = "group_filter") {
                    DropdownFilterChip(
                        label = state.groupName(state.selectedGroupId) ?: "Group",
                        active = state.selectedGroupId != null,
                        options = state.groups.map { it.group.id to it.group.name },
                        allOptionLabel = "All groups",
                        onSelect = viewModel::selectGroupFilter,
                    )
                }

                item(key = "friend_filter") {
                    DropdownFilterChip(
                        label = state.friends.firstOrNull { it.id == state.selectedFriendId }?.name ?: "Friend",
                        active = state.selectedFriendId != null,
                        options = state.friends.map { it.id to it.name },
                        allOptionLabel = "All friends",
                        onSelect = viewModel::selectFriendFilter,
                    )
                }

                if (state.hasActiveFilters) {
                    item(key = "clear_filters") {
                        AssistChip(
                            onClick = viewModel::clearFilters,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FilterListOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("Reset") },
                        )
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                ErrorBanner(
                    message = state.errorMessage.orEmpty(),
                    onRetry = viewModel::refresh,
                    onDismiss = viewModel::clearError,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    state.isLoading && state.items.isEmpty() -> {
                        LoadingOverlay(message = "Loading activity…", overlay = false)
                    }
                    state.items.isEmpty() -> {
                        EmptyStateView(
                            icon = Icons.Default.History,
                            title = if (state.hasActiveFilters) {
                                "No matching activity"
                            } else {
                                "No activity yet"
                            },
                            subtitle = if (state.hasActiveFilters) {
                                "Try clearing your search or filter chips."
                            } else {
                                "Expenses, payments, comments, and group changes appear here."
                            },
                            actionLabel = if (state.hasActiveFilters) "Clear filters" else null,
                            onAction = if (state.hasActiveFilters) viewModel::clearFilters else null,
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            groupedItems.forEach { (dateLabel, itemsForDate) ->
                                item(key = "header_$dateLabel") {
                                    SectionHeader(title = dateLabel)
                                }
                                items(
                                    items = itemsForDate,
                                    key = { it.id },
                                ) { item ->
                                    val canRestore = item.activityType == ActivityType.EXPENSE_DELETED &&
                                        item.expenseId != null &&
                                        item.expenseId in state.restorableExpenseIds
                                    ActivityRowCard(
                                        item = item,
                                        groupName = state.groupName(item.groupId),
                                        canRestore = canRestore,
                                        isRestoring = state.isRestoringId == item.expenseId,
                                        onClick = {
                                            when {
                                                item.expenseId != null -> onOpenExpense(item.expenseId)
                                                item.groupId != null -> onOpenGroup(item.groupId)
                                            }
                                        },
                                        onGroupClick = item.groupId?.let { gid -> { onOpenGroup(gid) } },
                                        onRestoreClick = if (canRestore && item.expenseId != null) {
                                            { viewModel.restoreExpense(item.expenseId) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }
                }

                if (state.isLoading && state.items.isNotEmpty()) {
                    LoadingOverlay(message = "Updating…")
                }
            }
        }
    }
}

@Composable
private fun ActivityRowCard(
    item: ActivityItem,
    groupName: String?,
    canRestore: Boolean,
    isRestoring: Boolean,
    onClick: () -> Unit,
    onGroupClick: (() -> Unit)?,
    onRestoreClick: (() -> Unit)?,
) {
    val extended = SplitwiseTheme.colors
    val (icon, tint) = activityVisual(item.activityType, extended.owedColor, extended.oweColor, extended.brandTeal)
    val isClickable = item.expenseId != null || item.groupId != null
    val timeText = remember(item.timestamp) { formatTimestampTime(item.timestamp) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isClickable) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics {
                contentDescription = item.summary
            },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.summary,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!groupName.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = if (onGroupClick != null) {
                                    Modifier.clickable(onClick = onGroupClick)
                                } else {
                                    Modifier
                                },
                            ) {
                                Text(
                                    text = groupName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    val impact = item.userNetImpactMinor
                    val currency = item.currency
                    if (impact != null && !currency.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val impactColor = when {
                            impact > 0L -> extended.owedColor
                            impact < 0L -> extended.oweColor
                            else -> extended.settledColor
                        }
                        val formatted = MoneyFormatter.format(impact, currency, showPlusSign = true)
                        val label = when {
                            impact > 0L -> "Net impact: you get back $formatted"
                            impact < 0L -> "Net impact: $formatted"
                            else -> "Net impact: settled ($formatted)"
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = impactColor,
                        )
                    }
                }
            }

            if (canRestore && onRestoreClick != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onRestoreClick,
                        enabled = !isRestoring,
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestoreFromTrash,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isRestoring) "Restoring…" else "Undo / Restore")
                    }
                }
            }
        }
    }
}

@Composable
private fun DropdownFilterChip(
    label: String,
    active: Boolean,
    options: List<Pair<String, String>>,
    allOptionLabel: String,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        FilterChip(
            selected = active,
            onClick = { expanded = true },
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(allOptionLabel) },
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

private fun activityVisual(
    type: ActivityType,
    owedColor: Color,
    oweColor: Color,
    tealColor: Color,
): Pair<ImageVector, Color> = when (type) {
    ActivityType.EXPENSE_ADDED -> Icons.Default.ReceiptLong to owedColor
    ActivityType.EXPENSE_UPDATED -> Icons.Default.Edit to tealColor
    ActivityType.EXPENSE_DELETED -> Icons.Default.DeleteOutline to oweColor
    ActivityType.EXPENSE_RESTORED -> Icons.Default.RestoreFromTrash to owedColor
    ActivityType.SETTLEMENT_ADDED,
    ActivityType.SETTLEMENT_UPDATED -> Icons.Default.Payments to owedColor
    ActivityType.SETTLEMENT_DELETED -> Icons.Default.DeleteOutline to oweColor
    ActivityType.COMMENT_ADDED,
    ActivityType.COMMENT_DELETED -> Icons.Default.ChatBubbleOutline to tealColor
    ActivityType.GROUP_CREATED,
    ActivityType.GROUP_UPDATED,
    ActivityType.GROUP_ARCHIVED,
    ActivityType.MEMBER_ADDED,
    ActivityType.MEMBER_REMOVED -> Icons.Default.Group to tealColor
    ActivityType.GROUP_DELETED -> Icons.Default.DeleteOutline to oweColor
    ActivityType.FRIEND_ADDED,
    ActivityType.FRIEND_UPDATED -> Icons.Default.PersonAdd to owedColor
    ActivityType.FRIEND_REMOVED -> Icons.Default.DeleteOutline to oweColor
    ActivityType.RECURRING_CREATED,
    ActivityType.RECURRING_UPDATED,
    ActivityType.RECURRING_GENERATED -> Icons.Default.Autorenew to owedColor
    ActivityType.RECURRING_DELETED -> Icons.Default.DeleteOutline to oweColor
    ActivityType.DATA_IMPORTED -> Icons.Default.CloudDownload to tealColor
}

private fun activityDateHeader(isoTimestamp: String): String {
    val date = runCatching {
        Instant.parse(isoTimestamp).atZone(ZoneId.systemDefault()).toLocalDate()
    }.getOrElse {
        return isoTimestamp.take(10).ifBlank { "Recent" }
    }
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }
}

private fun formatTimestampTime(isoTimestamp: String): String =
    runCatching {
        Instant.parse(isoTimestamp)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("h:mm a"))
    }.getOrElse { isoTimestamp }
