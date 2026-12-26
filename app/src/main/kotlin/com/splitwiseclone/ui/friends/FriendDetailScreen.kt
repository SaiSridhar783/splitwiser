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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.groups.GroupSummaryCard
import com.splitwiseclone.ui.theme.SplitwiseTheme
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendDetailScreen(
    container: AppContainer,
    friendId: String,
    refreshVersion: Int = 0,
    onNavigateBack: () -> Unit,
    onAddExpense: (String) -> Unit,
    onOpenExpense: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onSettleUp: (
        friendId: String,
        fromUserId: String?,
        toUserId: String?,
        amountMinor: Long?,
        currency: String?,
    ) -> Unit,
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
    val friend = detail?.user
    val currentUserId = state.currentUser?.id

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        text = friend?.name ?: "Friend",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = { onOpenSearch(friendId) }) {
                        Icon(Icons.Default.Search, contentDescription = "Search expenses with friend")
                    }
                    IconButton(
                        enabled = friend != null,
                        onClick = { showEditDialog = true },
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit friend")
                    }
                    IconButton(
                        enabled = friend != null,
                        onClick = { showDeleteConfirm = true },
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Remove friend",
                            tint = MaterialTheme.colorScheme.error,
                        )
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
            when {
                state.isLoading -> LoadingOverlay(overlay = false, message = "Loading friend ledger...")
                detail == null -> {
                    Column(modifier = Modifier.padding(16.dp)) {
                        state.errorMessage?.let { msg ->
                            ErrorBanner(
                                message = msg,
                                onRetry = { vm.refresh(showLoading = true) },
                            )
                        }
                    }
                }
                else -> {
                    val extended = SplitwiseTheme.colors
                    val primaryBalance = detail.balancesByCurrency.firstOrNull { it.amountMinor != 0L }
                    val settleAction = {
                        if (primaryBalance != null && currentUserId != null) {
                            val fromId = if (primaryBalance.amountMinor < 0L) currentUserId else friendId
                            val toId = if (primaryBalance.amountMinor < 0L) friendId else currentUserId
                            onSettleUp(
                                friendId,
                                fromId,
                                toId,
                                abs(primaryBalance.amountMinor),
                                primaryBalance.currency,
                            )
                        } else {
                            onSettleUp(friendId, currentUserId, friendId, null, detail.displayCurrency)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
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

                        // Hero header card
                        item(key = "header") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AvatarCircle(
                                            name = detail.user.name,
                                            colorHex = detail.user.avatarColor,
                                            size = 60.dp,
                                        )
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = detail.user.name,
                                                style = MaterialTheme.typography.headlineSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            if (detail.balancesByCurrency.isEmpty()) {
                                                BalanceText(
                                                    amountMinor = 0L,
                                                    currency = detail.displayCurrency,
                                                    labelZero = "all settled up",
                                                    horizontalAlignment = Alignment.Start,
                                                )
                                            } else {
                                                detail.balancesByCurrency.forEach { bal ->
                                                    BalanceText(
                                                        amountMinor = bal.amountMinor,
                                                        currency = bal.currency,
                                                        labelPositive = "owes you",
                                                        labelNegative = "you owe",
                                                        labelZero = "settled up",
                                                        amountStyle = MaterialTheme.typography.titleMedium,
                                                        horizontalAlignment = Alignment.Start,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Contact chips
                                    val hasContact = !detail.user.email.isNullOrBlank() ||
                                        !detail.user.phone.isNullOrBlank() ||
                                        !detail.user.upiId.isNullOrBlank()
                                    if (hasContact) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            detail.user.email?.takeIf { it.isNotBlank() }?.let { email ->
                                                ContactInfoChip(Icons.Default.Email, email)
                                            }
                                            detail.user.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                                                ContactInfoChip(Icons.Default.Phone, phone)
                                            }
                                            detail.user.upiId?.takeIf { it.isNotBlank() }?.let { upi ->
                                                ContactInfoChip(Icons.Default.AccountBalanceWallet, upi)
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = settleAction,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                Icons.Default.Payments,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Settle up")
                                        }
                                        FilledTonalButton(
                                            onClick = { onAddExpense(friendId) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                Icons.Default.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Add expense")
                                        }
                                    }
                                }
                            }
                        }

                        // Shared groups
                        if (detail.sharedGroups.isNotEmpty()) {
                            item(key = "shared_groups_header") {
                                SectionHeader(title = "Shared groups (${detail.sharedGroups.size})")
                            }
                            items(detail.sharedGroups, key = { "sg_${it.group.id}" }) { groupSummary ->
                                GroupSummaryCard(
                                    summary = groupSummary,
                                    onClick = { onOpenGroup(groupSummary.group.id) },
                                )
                            }
                        }

                        // Direct (non-group) expenses
                        item(key = "direct_header") {
                            SectionHeader(
                                title = "Direct expenses (${detail.directExpenses.size})",
                                actionLabel = "Add",
                                onActionClick = { onAddExpense(friendId) },
                            )
                        }
                        if (detail.directExpenses.isEmpty()) {
                            item(key = "direct_empty") {
                                EmptyStateView(
                                    icon = Icons.Default.ReceiptLong,
                                    title = "No direct expenses",
                                    subtitle = "Expenses split directly with ${detail.user.name} outside a group appear here.",
                                )
                            }
                        } else {
                            items(detail.directExpenses, key = { "de_${it.id}" }) { expense ->
                                FriendExpenseRow(
                                    expense = expense,
                                    currentUserId = currentUserId,
                                    usersById = state.allUsersById,
                                    onClick = { onOpenExpense(expense.id) },
                                    onRestore = { vm.restoreExpense(expense.id, onDataChanged) },
                                )
                            }
                        }

                        // Shared group expenses
                        if (detail.sharedExpenses.isNotEmpty()) {
                            item(key = "shared_exp_header") {
                                SectionHeader(title = "Shared group expenses (${detail.sharedExpenses.size})")
                            }
                            items(detail.sharedExpenses, key = { "se_${it.id}" }) { expense ->
                                FriendExpenseRow(
                                    expense = expense,
                                    currentUserId = currentUserId,
                                    usersById = state.allUsersById,
                                    onClick = { onOpenExpense(expense.id) },
                                    onRestore = { vm.restoreExpense(expense.id, onDataChanged) },
                                )
                            }
                        }

                        // Settlements
                        if (detail.settlements.isNotEmpty()) {
                            item(key = "settlements_header") {
                                SectionHeader(title = "Settlements (${detail.settlements.size})")
                            }
                            items(detail.settlements, key = { "stl_${it.id}" }) { settlement ->
                                FriendSettlementRow(
                                    settlement = settlement,
                                    usersById = state.allUsersById,
                                )
                            }
                        }
                    }
                }
            }

            if (state.isBusy) {
                LoadingOverlay(overlay = true)
            }
        }
    }

    if (showEditDialog && friend != null) {
        AddEditFriendDialog(
            existingFriend = friend,
            isBusy = state.isBusy,
            onDismiss = { showEditDialog = false },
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

    if (showDeleteConfirm && friend != null) {
        ConfirmDeleteDialog(
            title = "Remove ${friend.name}?",
            message = "You can remove a friend only when all balances are settled and they have no blocking references.",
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
private fun ContactInfoChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FriendExpenseRow(
    expense: Expense,
    currentUserId: String?,
    usersById: Map<String, User>,
    onClick: () -> Unit,
    onRestore: () -> Unit,
) {
    val userPaid = expense.payers.filter { it.userId == currentUserId }.sumOf { it.paidMinor }
    val userOwed = expense.shares.filter { it.userId == currentUserId }.sumOf { it.owedMinor }
    val userNet = userPaid - userOwed
    val payerLine = when (expense.payers.size) {
        0 -> expense.date
        1 -> {
            val payer = expense.payers.first()
            val payerName = if (payer.userId == currentUserId) "You" else usersById[payer.userId]?.name ?: payer.userId
            "${expense.date} · $payerName paid ${MoneyFormatter.format(payer.paidMinor, expense.currency)}"
        }
        else -> "${expense.date} · ${expense.payers.size} payers · ${
            MoneyFormatter.format(expense.totalMinor, expense.currency)
        }"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (expense.isDeleted) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            },
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryBadge(category = expense.category, size = 40.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = expense.description,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (expense.isDeleted) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (expense.isDeleted) "Deleted · ${expense.date}" else payerLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (expense.isDeleted) {
                IconButton(onClick = onRestore) {
                    Icon(
                        imageVector = Icons.Default.RestoreFromTrash,
                        contentDescription = "Restore expense",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                BalanceText(
                    amountMinor = userNet,
                    currency = expense.currency,
                    labelPositive = "you lent",
                    labelNegative = "you borrowed",
                    labelZero = "not involved",
                    amountStyle = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun FriendSettlementRow(
    settlement: Settlement,
    usersById: Map<String, User>,
) {
    val fromName = usersById[settlement.fromUserId]?.name ?: settlement.fromUserId
    val toName = usersById[settlement.toUserId]?.name ?: settlement.toUserId
    val methodText = when (settlement.paymentMethod) {
        PaymentMethod.CASH -> "Cash"
        PaymentMethod.UPI -> "UPI"
        PaymentMethod.VENMO -> "Venmo"
        PaymentMethod.PAYPAL -> "PayPal"
        PaymentMethod.BANK_TRANSFER -> "Bank transfer"
        PaymentMethod.CARD -> "Card"
        PaymentMethod.OTHER -> "Payment"
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Payments,
                contentDescription = "Settlement",
                tint = SplitwiseTheme.colors.owedColor,
                modifier = Modifier.size(26.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName paid $toName",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "${settlement.date} · $methodText" +
                        if (settlement.note.isNotBlank()) " · ${settlement.note}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = MoneyFormatter.format(settlement.amountMinor, settlement.currency),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = SplitwiseTheme.colors.owedColor,
            )
        }
    }
}
