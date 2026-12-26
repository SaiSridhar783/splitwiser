package com.splitwiseclone.ui.groups

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.theme.SplitwiseTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsListScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenGroup: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenInsights: () -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: GroupsListViewModel = viewModel(
        factory = remember(container.engine) { GroupsListViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }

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
            TopAppBar(
                title = {
                    Text(
                        text = "Groups",
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Default.Search, contentDescription = "Search expenses")
                    }
                    IconButton(onClick = onOpenInsights) {
                        Icon(Icons.Default.Insights, contentDescription = "Spending insights")
                    }
                    IconButton(onClick = { showJoinDialog = true }) {
                        Icon(Icons.Default.GroupAdd, contentDescription = "Join group by invite code")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.isLoading) {
                LoadingOverlay(overlay = false, message = "Loading groups...")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    state.errorMessage?.let { msg ->
                        item(key = "error") {
                            ErrorBanner(
                                message = msg,
                                onRetry = { vm.refresh(showLoading = false) },
                                onDismiss = vm::clearError,
                            )
                        }
                    }

                    state.balances?.let { balances ->
                        item(key = "summary") {
                            OverallBalanceCard(balances = balances)
                        }
                    }

                    item(key = "controls") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = state.includeArchived,
                                onClick = vm::toggleIncludeArchived,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Archive,
                                        contentDescription = "Toggle archived groups",
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text("Show archived") },
                            )
                            FilledTonalButton(
                                onClick = { showCreateDialog = true },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "New group",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New group")
                            }
                        }
                    }

                    if (state.groups.isEmpty()) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.Groups,
                                title = "No groups yet",
                                subtitle = "Create a group for a trip, apartment, or household to start splitting expenses effortlessly.",
                                actionLabel = "Create a group",
                                onAction = { showCreateDialog = true },
                            )
                        }
                    } else {
                        items(state.groups, key = { it.group.id }) { summary ->
                            GroupSummaryCard(
                                summary = summary,
                                onClick = { onOpenGroup(summary.group.id) },
                            )
                        }
                    }
                }
            }

            if (state.isBusy) {
                LoadingOverlay(overlay = true)
            }
        }
    }

    if (showCreateDialog) {
        CreateEditGroupDialog(
            availableFriends = state.friends,
            currencies = state.currencies,
            defaultCurrency = state.defaultCurrency,
            isBusy = state.isBusy,
            onDismiss = { showCreateDialog = false },
            onSave = { name, type, memberIds, simplify, splitMode, currency ->
                vm.createGroup(
                    name = name,
                    groupType = type,
                    memberIds = memberIds,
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

    if (showJoinDialog) {
        JoinByInviteDialog(
            isBusy = state.isBusy,
            onDismiss = { showJoinDialog = false },
            onJoin = { code ->
                vm.joinGroupByInvite(code) { id ->
                    showJoinDialog = false
                    onDataChanged()
                    onOpenGroup(id)
                }
            },
        )
    }
}

@Composable
internal fun OverallBalanceCard(
    balances: BalancesSummary,
    modifier: Modifier = Modifier,
) {
    val extended = SplitwiseTheme.colors
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, extended.cardBorder),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Overall balance",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            BalanceText(
                amountMinor = balances.netConvertedMinor,
                currency = balances.displayCurrency,
                labelPositive = "overall, you are owed",
                labelNegative = "overall, you owe",
                labelZero = "all settled up",
                amountStyle = MaterialTheme.typography.headlineMedium,
                labelStyle = MaterialTheme.typography.bodySmall,
                horizontalAlignment = Alignment.Start,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.small,
                    color = extended.owedContainer,
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "You are owed",
                            style = MaterialTheme.typography.labelSmall,
                            color = extended.owedColor,
                        )
                        Text(
                            text = MoneyFormatter.format(balances.totalYouAreOwedMinor, balances.displayCurrency),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = extended.owedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.small,
                    color = extended.oweContainer,
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "You owe",
                            style = MaterialTheme.typography.labelSmall,
                            color = extended.oweColor,
                        )
                        Text(
                            text = MoneyFormatter.format(balances.totalYouOweMinor, balances.displayCurrency),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = extended.oweColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (balances.byCurrency.size > 1) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    balances.byCurrency.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = MoneyFormatter.format(
                                    entry.amountMinor,
                                    entry.currency,
                                    showPlusSign = true,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    entry.amountMinor > 0L -> extended.owedColor
                                    entry.amountMinor < 0L -> extended.oweColor
                                    else -> extended.settledColor
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupSummaryCard(
    summary: GroupSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = SplitwiseTheme.colors
    val group = summary.group
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, extended.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = groupTypeIcon(group.groupType),
                    contentDescription = groupTypeLabel(group.groupType),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (group.isArchived) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "Archived",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${groupTypeLabel(group.groupType)} · ${summary.memberCount} members · ${summary.expenseCount} expenses",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary.totalSpentByCurrency.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Total: " + summary.totalSpentByCurrency.joinToString(" · ") {
                            MoneyFormatter.format(it.amountMinor, it.currency)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (summary.yourBalancesByCurrency.size > 1) {
                    summary.yourBalancesByCurrency.take(3).forEach { bal ->
                        BalanceText(
                            amountMinor = bal.amountMinor,
                            currency = bal.currency,
                            labelPositive = "you get",
                            labelNegative = "you owe",
                            showLabel = false,
                            amountStyle = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    val single = summary.yourBalancesByCurrency.firstOrNull()
                    BalanceText(
                        amountMinor = single?.amountMinor ?: summary.yourConvertedNetMinor,
                        currency = single?.currency ?: summary.displayCurrency,
                        labelPositive = "you get back",
                        labelNegative = "you owe",
                        labelZero = "settled",
                        amountStyle = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun JoinByInviteDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onJoin: (String) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join group by invite code") },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = {
                    code = it.uppercase()
                    error = null
                },
                label = { Text("Invite code") },
                placeholder = { Text("e.g., AB12CD34") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { msg -> { Text(msg) } },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = {
                    if (code.trim().isEmpty()) {
                        error = "Enter an invite code"
                    } else {
                        onJoin(code.trim())
                    }
                },
            ) {
                Text("Join")
            }
        },
        dismissButton = {
            TextButton(enabled = !isBusy, onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
