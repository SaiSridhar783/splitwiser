package com.splitwiseclone.ui.friends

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.FriendDetail
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalancesColumn
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.OneCurrencyButton
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.expenses.ExpenseRow
import com.splitwiseclone.ui.expenses.SettlementRow
import com.splitwiseclone.ui.groups.GroupRow

@Composable
fun FriendDetailScreen(
    container: AppContainer,
    friendId: String,
    refreshVersion: Int = 0,
    onNavigateBack: () -> Unit,
    onAddExpense: (String) -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onSettleUp: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: FriendDetailViewModel = viewModel(
        key = "friend_detail_$friendId",
        factory = remember(container.engine, friendId) {
            FriendDetailViewModel.factory(container.engine, friendId)
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh(showLoading = false)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearStatus()
        }
    }

    val detail = state.detail
    val currentUserId = state.currentUser?.id

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(title = detail?.user?.name ?: "Friend", onBack = onNavigateBack) {
                IconButton(onClick = { onOpenSearch(friendId) }) {
                    Icon(Icons.Default.Search, contentDescription = "Search expenses with this friend")
                }
                if (detail != null) {
                    FriendMenu(onEdit = { showEditDialog = true }, onRemove = { showDeleteConfirm = true })
                }
            }
        },
        floatingActionButton = {
            if (detail != null) {
                ExtendedFloatingActionButton(
                    onClick = { onAddExpense(friendId) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Default.Add, contentDescription = "Add expense") },
                    text = { Text("Add expense") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
            ) {
                if (state.errorMessage != null && !showEditDialog) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = { vm.refresh() },
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
                if (detail == null) return@LazyColumn

                item(key = "summary") {
                    FriendSummaryCard(
                        detail = detail,
                        onOneCurrency = { vm.showInOneCurrency(it, onDataChanged) },
                        onSettleUp = { onSettleUp(friendId) },
                        onRemind = {
                            container.exportShareHelper.shareText(
                                reminderMessage(detail, state.currentUser),
                                title = "Send a reminder",
                            )
                        },
                    )
                }

                if (detail.sharedGroups.isNotEmpty()) {
                    item(key = "groups_header") { SectionHeader("Groups together") }
                    cardItems(detail.sharedGroups, key = { "group_${it.group.id}" }) { group ->
                        GroupRow(summary = group, onClick = { onOpenGroup(group.group.id) })
                    }
                }

                // Direct expenses are a subset of shared ones, so list each expense once.
                val expenses = (detail.sharedExpenses + detail.directExpenses)
                    .distinctBy { it.id }
                    .sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.createdAt })
                val groupNames = detail.sharedGroups.associate { it.group.id to it.group.name }
                item(key = "expenses_header") { SectionHeader("Expenses together") }
                if (expenses.isEmpty()) {
                    item(key = "expenses_empty") {
                        EmptyStateView(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "Nothing shared yet",
                            subtitle = "Costs you split with ${detail.user.name} appear here.",
                        )
                    }
                } else {
                    cardItems(expenses, key = { it.id }) { expense ->
                        ExpenseRow(
                            expense = expense,
                            currentUserId = currentUserId,
                            usersById = state.allUsersById,
                            context = listOfNotNull(
                                friendlyDate(expense.date),
                                expense.groupId?.let(groupNames::get),
                            ).joinToString(" · "),
                            onClick = { onOpenExpense(expense.id) },
                        )
                    }
                }

                val payments = detail.settlements.filter {
                    it.fromUserId == currentUserId || it.toUserId == currentUserId
                }
                if (payments.isNotEmpty()) {
                    item(key = "payments_header") { SectionHeader("Payments") }
                    cardItems(payments, key = { it.id }) { settlement ->
                        SettlementRow(
                            settlement = settlement,
                            currentUserId = currentUserId,
                            usersById = state.allUsersById,
                        )
                    }
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showEditDialog && detail != null) {
        AddEditFriendDialog(
            existingFriend = detail.user,
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            onDismiss = {
                showEditDialog = false
                vm.clearError()
            },
            onSave = { name, email, phone, upiId, color ->
                vm.updateFriend(
                    name = name,
                    email = email,
                    phone = phone,
                    upiId = upiId,
                    avatarColor = color,
                    onUpdated = {
                        showEditDialog = false
                        onDataChanged()
                    },
                )
            },
        )
    }

    if (showDeleteConfirm && detail != null) {
        ConfirmDeleteDialog(
            title = "Remove ${detail.user.name}?",
            message = "You can only remove someone once you are settled up and share no groups or expenses.",
            confirmLabel = "Remove",
            onConfirm = {
                showDeleteConfirm = false
                vm.removeFriend {
                    onDataChanged()
                    onNavigateBack()
                }
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

@Composable
private fun FriendMenu(onEdit: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More friend options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Edit details") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    open = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("Remove friend", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = {
                    open = false
                    onRemove()
                },
            )
        }
    }
}

@Composable
private fun FriendSummaryCard(
    detail: FriendDetail,
    onOneCurrency: (Boolean) -> Unit,
    onSettleUp: () -> Unit,
    onRemind: () -> Unit,
) {
    val user = detail.user
    val owesYou = detail.balancesByCurrency.any { it.amountMinor > 0L }
    val hasBalance = detail.balancesByCurrency.any { it.amountMinor != 0L }
    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BalancesColumn(
                        balances = detail.shownBalances,
                        fallbackCurrency = detail.displayCurrency,
                        labelZero = "You are settled up",
                        amountStyle = MaterialTheme.typography.displaySmall,
                        horizontalAlignment = Alignment.Start,
                    )
                }
                Spacer(Modifier.width(12.dp))
                AvatarCircle(user.name, user.avatarColor, size = 60.dp)
            }
            val contact = listOfNotNull(user.email, user.phone, user.upiId).filter { it.isNotBlank() }
            if (contact.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                contact.forEach {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OneCurrencyButton(detail.shownBalances, detail.displayCurrency, onOneCurrency)
            if (hasBalance) {
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = "Settle up",
                        icon = Icons.Default.Payments,
                        onClick = onSettleUp,
                        modifier = Modifier.weight(1f),
                    )
                    if (owesYou) {
                        SecondaryButton(
                            text = "Remind",
                            icon = Icons.Default.NotificationsActive,
                            onClick = onRemind,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** A friendly nudge you send yourself, through whichever app you pick. */
internal fun reminderMessage(detail: FriendDetail, me: User?): String {
    val amounts = { list: List<CurrencyAmount> ->
        list.joinToString(" and ") { MoneyFormatter.format(it.amountMinor, it.currency, absolute = true) }
    }
    val theyOwe = detail.balancesByCurrency.filter { it.amountMinor > 0L }
    val youOwe = detail.balancesByCurrency.filter { it.amountMinor < 0L }
    return buildString {
        append("Hi ${detail.user.name.substringBefore(' ')}, a quick reminder that you owe me ${amounts(theyOwe)}")
        if (youOwe.isNotEmpty()) append(" (and I owe you ${amounts(youOwe)})")
        append(".")
        val upiId = me?.upiId
        if (!upiId.isNullOrBlank() && theyOwe.any { it.currency == "INR" }) {
            append(" My UPI ID is $upiId.")
        }
        append(" Thanks!")
    }
}
