package com.splitwiseclone.ui.friends

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.RowBalance
import com.splitwiseclone.ui.components.SearchField
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.currencyNote

/** Below this many friends, scanning the list is quicker than typing. */
private const val SEARCH_FROM = 8

@Composable
fun FriendsListScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenFriend: (String) -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: FriendsListViewModel = viewModel(
        factory = remember(container.engine) { FriendsListViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddDialog by remember { mutableStateOf(false) }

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
            AppTopBar(title = "Friends") {
                IconButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Default.PersonAdd, contentDescription = "Add a friend")
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
            ) {
                if (state.errorMessage != null && !showAddDialog) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = { vm.refresh(showLoading = false) },
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }

                if (state.friends.isEmpty()) {
                    if (!state.isLoading) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.People,
                                title = "No friends yet",
                                subtitle = "Add someone you share costs with. They do not need the app.",
                                actionLabel = "Add a friend",
                                onAction = { showAddDialog = true },
                            )
                        }
                    }
                    return@LazyColumn
                }

                if (state.friends.size >= SEARCH_FROM) {
                    item(key = "search") {
                        SearchField(
                            value = state.searchQuery,
                            onValueChange = vm::updateSearchQuery,
                            placeholder = "Name, email, phone or UPI ID",
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
                item(key = "filters") {
                    ChipRow(Modifier.padding(bottom = 12.dp)) {
                        FriendBalanceFilter.entries.forEach { filter ->
                            ChoiceChip(
                                label = filter.label,
                                selected = state.balanceFilter == filter,
                                onClick = { vm.updateBalanceFilter(filter) },
                            )
                        }
                    }
                }

                if (state.filteredFriends.isEmpty()) {
                    item(key = "no_match") {
                        EmptyStateView(
                            icon = Icons.Default.People,
                            title = "No one here",
                            subtitle = "Nobody matches this filter right now.",
                            actionLabel = "Show everyone",
                            onAction = {
                                vm.updateSearchQuery("")
                                vm.updateBalanceFilter(FriendBalanceFilter.ALL)
                            },
                        )
                    }
                } else {
                    cardItems(state.filteredFriends, key = { it.user.id }) { summary ->
                        FriendRow(summary = summary, onClick = { onOpenFriend(summary.user.id) })
                    }
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showAddDialog) {
        AddEditFriendDialog(
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            onDismiss = {
                showAddDialog = false
                vm.clearError()
            },
            onSave = { name, email, phone, upiId, color ->
                vm.addFriend(
                    name = name,
                    email = email,
                    phone = phone,
                    upiId = upiId,
                    avatarColor = color,
                    onAdded = {
                        showAddDialog = false
                        onDataChanged()
                    },
                )
            },
        )
    }
}

@Composable
private fun FriendRow(summary: FriendSummary, onClick: () -> Unit) {
    val groups = summary.sharedGroupCount
    ListRow(
        title = summary.user.name,
        subtitle = listOfNotNull(
            when (groups) {
                0 -> null
                1 -> "1 group together"
                else -> "$groups groups together"
            },
            currencyNote(summary.balancesByCurrency),
        ).joinToString(" · "),
        onClick = onClick,
        leading = { AvatarCircle(summary.user.name, summary.user.avatarColor, size = 44.dp) },
        trailing = {
            RowBalance(summary.balancesByCurrency, summary.convertedNetMinor, summary.displayCurrency)
        },
    )
}
