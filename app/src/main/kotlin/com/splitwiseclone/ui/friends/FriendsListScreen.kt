package com.splitwiseclone.ui.friends

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.groups.OverallBalanceCard
import com.splitwiseclone.ui.theme.SplitwiseTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsListScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenFriend: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenInsights: () -> Unit,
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
            TopAppBar(
                title = {
                    Text(text = "Friends", fontWeight = FontWeight.Bold)
                },
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Default.Search, contentDescription = "Search expenses")
                    }
                    IconButton(onClick = onOpenInsights) {
                        Icon(Icons.Default.Insights, contentDescription = "Spending insights")
                    }
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Add friend")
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
                LoadingOverlay(overlay = false, message = "Loading friends...")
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

                    item(key = "search_and_filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = vm::updateSearchQuery,
                                placeholder = { Text("Search friends by name, email, phone, or UPI") },
                                leadingIcon = {
                                    Icon(Icons.Default.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { vm.updateSearchQuery("") }) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FriendBalanceFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = state.balanceFilter == filter,
                                        onClick = { vm.updateBalanceFilter(filter) },
                                        label = { Text(filter.label, maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }

                    if (state.filteredFriends.isEmpty()) {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Default.People,
                                title = if (state.friends.isEmpty()) {
                                    "No friends added yet"
                                } else {
                                    "No matching friends"
                                },
                                subtitle = if (state.friends.isEmpty()) {
                                    "Add a friend to track shared expenses and settle up quickly."
                                } else {
                                    "Try clearing your search or balance filter."
                                },
                                actionLabel = if (state.friends.isEmpty()) "Add a friend" else null,
                                onAction = if (state.friends.isEmpty()) {
                                    { showAddDialog = true }
                                } else null,
                            )
                        }
                    } else {
                        items(state.filteredFriends, key = { it.user.id }) { summary ->
                            FriendRowCard(
                                summary = summary,
                                onClick = { onOpenFriend(summary.user.id) },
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

    if (showAddDialog) {
        AddEditFriendDialog(
            isBusy = state.isBusy,
            onDismiss = { showAddDialog = false },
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
private fun FriendRowCard(
    summary: FriendSummary,
    onClick: () -> Unit,
) {
    val friend = summary.user
    val subtitle = buildString {
        when {
            !friend.email.isNullOrBlank() -> append(friend.email)
            !friend.phone.isNullOrBlank() -> append(friend.phone)
            !friend.upiId.isNullOrBlank() -> append("UPI: ${friend.upiId}")
        }
        if (summary.sharedGroupCount > 0) {
            if (isNotEmpty()) append(" · ")
            val plural = if (summary.sharedGroupCount == 1) "group" else "groups"
            append("${summary.sharedGroupCount} shared $plural")
        }
        if (isEmpty()) append("Tap to view ledger")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(
                name = friend.name,
                colorHex = friend.avatarColor,
                size = 44.dp,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = friend.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                if (summary.balancesByCurrency.size > 1) {
                    summary.balancesByCurrency.take(3).forEach { bal ->
                        BalanceText(
                            amountMinor = bal.amountMinor,
                            currency = bal.currency,
                            showLabel = false,
                            amountStyle = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    val single = summary.balancesByCurrency.firstOrNull()
                    BalanceText(
                        amountMinor = single?.amountMinor ?: summary.convertedNetMinor,
                        currency = single?.currency ?: summary.displayCurrency,
                        labelPositive = "owes you",
                        labelNegative = "you owe",
                        labelZero = "settled up",
                        amountStyle = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}
