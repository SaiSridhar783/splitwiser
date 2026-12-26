package com.splitwiseclone.ui.groups

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.RowBalance
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.cardItems

@Composable
fun GroupsListScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenGroup: (String) -> Unit,
    onJoinGroup: () -> Unit,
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
                IconButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Create a group")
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

                if (state.groups.isEmpty()) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.Groups,
                                title = "No groups yet",
                                subtitle = "Make one for a trip, a flat, or anything you regularly split.",
                                actionLabel = "Create a group",
                                onAction = { showCreateDialog = true },
                            )
                        }
                    }
                } else {
                    cardItems(state.groups, key = { it.group.id }) { summary ->
                        GroupRow(summary = summary, onClick = { onOpenGroup(summary.group.id) })
                    }
                }

                if (!state.isLoading && container.sync.available) {
                    item(key = "join") {
                        ListCard(Modifier.padding(top = 12.dp)) {
                            ListRow(
                                title = "Join with a code",
                                subtitle = "For a group someone shared with you",
                                onClick = onJoinGroup,
                                leading = { IconTile(Icons.Default.GroupAdd, size = 44.dp) },
                                trailing = { RowChevron() },
                            )
                        }
                    }
                }
                if (!state.isLoading) {
                    item(key = "archived") {
                        TextButton(
                            onClick = vm::toggleIncludeArchived,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        ) {
                            Text(if (state.includeArchived) "Hide archived groups" else "Show archived groups")
                        }
                    }
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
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

@Composable
fun GroupRow(
    summary: GroupSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spent = summary.totalSpentByCurrency
        .joinToString(" + ") { MoneyFormatter.format(it.amountMinor, it.currency) }
    ListRow(
        title = summary.group.name,
        subtitle = listOfNotNull(
            "Archived".takeIf { summary.group.isArchived },
            peopleCount(summary.memberCount),
            "$spent spent".takeIf { spent.isNotEmpty() },
        ).joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
        leading = { IconTile(groupTypeIcon(summary.group.groupType), size = 44.dp) },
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
