package com.splitwiseclone.ui.groups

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.MemberBalance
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
import com.splitwiseclone.ui.theme.SplitwiseTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupDetailScreen(
    container: AppContainer,
    groupId: String,
    refreshVersion: Int = 0,
    onNavigateBack: () -> Unit,
    onAddExpense: (String) -> Unit,
    onOpenExpense: (String) -> Unit,
    onSettleUp: (
        groupId: String,
        fromUserId: String?,
        toUserId: String?,
        amountMinor: Long?,
        currency: String?,
    ) -> Unit,
    onOpenInsights: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: GroupDetailViewModel = viewModel(
        key = "group_detail_$groupId",
        factory = remember(container.engine, groupId) {
            GroupDetailViewModel.factory(container.engine, groupId)
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = LocalClipboardManager.current

    var showMenu by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showMembersDialog by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var settlementToDelete by remember { mutableStateOf<Settlement?>(null) }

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
    val group = detail?.group
    val usersById = remember(detail?.members, state.currentUser, state.allFriends) {
        buildMap {
            state.currentUser?.let { put(it.id, it) }
            state.allFriends.forEach { put(it.user.id, it.user) }
            detail?.members?.forEach { put(it.id, it) }
        }
    }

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
                    Column {
                        Text(
                            text = group?.name ?: "Group",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold,
                        )
                        group?.let {
                            Text(
                                text = buildString {
                                    append(groupTypeLabel(it.groupType))
                                    append(" · ${detail.members.size} members")
                                    if (it.isArchived) append(" · Archived")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { onOpenSearch(groupId) }) {
                        Icon(Icons.Default.Search, contentDescription = "Search group expenses")
                    }
                    IconButton(onClick = { onOpenInsights(groupId) }) {
                        Icon(Icons.Default.Insights, contentDescription = "Group insights")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More group actions")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Edit group") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showEditDialog = true
                                },
                                enabled = group != null,
                            )
                            DropdownMenuItem(
                                text = { Text("Manage members") },
                                leadingIcon = { Icon(Icons.Default.PersonAdd, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showMembersDialog = true
                                },
                                enabled = group != null,
                            )
                            DropdownMenuItem(
                                text = { Text("Invite & share code") },
                                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    showInviteDialog = true
                                },
                                enabled = group != null,
                            )
                            DropdownMenuItem(
                                text = { Text(if (group?.isArchived == true) "Unarchive group" else "Archive group") },
                                leadingIcon = {
                                    Icon(
                                        if (group?.isArchived == true) Icons.Default.Unarchive else Icons.Default.Archive,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    group?.let { vm.archiveGroup(!it.isArchived, onDataChanged) }
                                },
                                enabled = group != null,
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Delete group",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showDeleteConfirm = true
                                },
                                enabled = group != null,
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (group != null && !group.isArchived) {
                FloatingActionButton(
                    onClick = { onAddExpense(groupId) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add expense to group")
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.isLoading -> LoadingOverlay(overlay = false, message = "Loading group...")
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
                    val currentUserId = state.currentUser?.id
                    val yourBalances = remember(detail.memberBalances, currentUserId) {
                        detail.memberBalances.filter { it.userId == currentUserId }
                    }
                    val extended = SplitwiseTheme.colors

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

                        // Totals & your balances card
                        item(key = "totals") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Group total spent",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = MoneyFormatter.format(
                                                    detail.convertedTotalMinor,
                                                    detail.displayCurrency,
                                                ),
                                                style = MaterialTheme.typography.headlineSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "Your balance",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (yourBalances.isEmpty()) {
                                                BalanceText(
                                                    amountMinor = 0L,
                                                    currency = detail.displayCurrency,
                                                    labelZero = "settled up",
                                                )
                                            } else {
                                                yourBalances.forEach { bal ->
                                                    BalanceText(
                                                        amountMinor = bal.netMinor,
                                                        currency = bal.currency,
                                                        labelPositive = "you get back",
                                                        labelNegative = "you owe",
                                                        labelZero = "settled",
                                                        amountStyle = MaterialTheme.typography.titleMedium,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (detail.totalSpentByCurrency.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            detail.totalSpentByCurrency.forEach { ca ->
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ) {
                                                    Text(
                                                        text = MoneyFormatter.format(ca.amountMinor, ca.currency),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(14.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = { onSettleUp(groupId, null, null, null, detail.group.defaultCurrency) },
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
                                            onClick = { showInviteDialog = true },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                Icons.Default.Share,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Invite")
                                        }
                                    }
                                }
                            }
                        }

                        // Simplify debts & suggested balances card
                        item(key = "simplify_debts") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SwapHoriz,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "Simplify debts",
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                )
                                                Text(
                                                    text = if (detail.group.simplifyDebts) {
                                                        "${detail.simplifiedDebts.size} simplified (vs ${detail.rawDebts.size} raw)"
                                                    } else {
                                                        "Showing ${detail.rawDebts.size} raw debt edges"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = detail.group.simplifyDebts,
                                            onCheckedChange = { checked ->
                                                vm.toggleSimplifyDebts(checked, onDataChanged)
                                            },
                                        )
                                    }

                                    if (detail.activeDebts.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        HorizontalDivider()
                                        Spacer(modifier = Modifier.height(8.dp))
                                        detail.activeDebts.forEach { edge ->
                                            DebtEdgeRow(
                                                edge = edge,
                                                usersById = usersById,
                                                onSettleClick = {
                                                    onSettleUp(
                                                        groupId,
                                                        edge.fromUserId,
                                                        edge.toUserId,
                                                        edge.amountMinor,
                                                        edge.currency,
                                                    )
                                                },
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Everyone in this group is settled up!",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extended.owedColor,
                                        )
                                    }
                                }
                            }
                        }

                        // Members strip
                        item(key = "members_header") {
                            SectionHeader(
                                title = "Members (${detail.members.size})",
                                actionLabel = "Manage",
                                onActionClick = { showMembersDialog = true },
                            )
                        }
                        item(key = "members_strip") {
                            val balancesByUser = remember(detail.memberBalances) {
                                detail.memberBalances.groupBy { it.userId }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                detail.members.forEach { member ->
                                    MemberBalanceChipCard(
                                        member = member,
                                        balances = balancesByUser[member.id].orEmpty(),
                                        fallbackCurrency = detail.displayCurrency,
                                        isCurrentUser = member.id == currentUserId,
                                    )
                                }
                            }
                        }

                        // Expenses list
                        item(key = "expenses_header") {
                            SectionHeader(
                                title = "Expenses (${detail.expenses.size})",
                                actionLabel = if (!detail.group.isArchived) "Add" else null,
                                onActionClick = if (!detail.group.isArchived) {
                                    { onAddExpense(groupId) }
                                } else null,
                            )
                        }

                        if (detail.expenses.isEmpty()) {
                            item(key = "expenses_empty") {
                                EmptyStateView(
                                    icon = Icons.Default.ReceiptLong,
                                    title = "No expenses in this group",
                                    subtitle = "Tap + to add your first shared expense.",
                                )
                            }
                        } else {
                            items(detail.expenses, key = { "exp_${it.id}" }) { expense ->
                                GroupExpenseRow(
                                    expense = expense,
                                    currentUserId = currentUserId,
                                    usersById = usersById,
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
                                GroupSettlementRow(
                                    settlement = settlement,
                                    usersById = usersById,
                                    onDelete = { settlementToDelete = settlement },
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

    if (showEditDialog && group != null) {
        CreateEditGroupDialog(
            existingGroup = group,
            currencies = state.currencies,
            defaultCurrency = group.defaultCurrency,
            isBusy = state.isBusy,
            onDismiss = { showEditDialog = false },
            onSave = { name, type, _, simplify, splitMode, currency ->
                vm.updateGroup(
                    name = name,
                    groupType = type,
                    simplifyDebts = simplify,
                    defaultSplitMode = splitMode,
                    defaultCurrency = currency,
                    onUpdated = {
                        showEditDialog = false
                        onDataChanged()
                    },
                )
            },
        )
    }

    if (showMembersDialog && detail != null) {
        ManageMembersDialog(
            currentUserId = state.currentUser?.id,
            members = detail.members,
            allFriends = state.allFriends,
            isBusy = state.isBusy,
            onAddMember = { userId -> vm.addMember(userId, onDataChanged) },
            onRemoveMember = { userId -> vm.removeMember(userId, onDataChanged) },
            onDismiss = { showMembersDialog = false },
        )
    }

    if (showInviteDialog && group != null) {
        InviteShareDialog(
            group = group,
            isBusy = state.isBusy,
            onCopyCode = {
                clipboardManager.setText(AnnotatedString(group.inviteCode))
            },
            onShare = {
                val shareMessage = "Join my group \"${group.name}\" on Splitwiser!\n" +
                    "Invite code: ${group.inviteCode}\n${group.inviteLink}"
                container.exportShareHelper.shareText(shareMessage)
            },
            onRegenerate = { vm.regenerateInviteCode(onDataChanged) },
            onDismiss = { showInviteDialog = false },
        )
    }

    if (showDeleteConfirm && group != null) {
        ConfirmDeleteDialog(
            title = "Delete \"${group.name}\"?",
            message = "This permanently removes the group. If unsettled balances exist, consider archiving it instead.",
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteGroup {
                    onDataChanged()
                    onNavigateBack()
                }
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    settlementToDelete?.let { stl ->
        ConfirmDeleteDialog(
            title = "Delete settlement?",
            message = "Balances in this group will be recalculated without this payment of ${
                MoneyFormatter.format(stl.amountMinor, stl.currency)
            }.",
            onConfirm = {
                settlementToDelete = null
                vm.deleteSettlement(stl.id, onDataChanged)
            },
            onDismiss = { settlementToDelete = null },
        )
    }
}

@Composable
private fun DebtEdgeRow(
    edge: DebtEdge,
    usersById: Map<String, User>,
    onSettleClick: () -> Unit,
) {
    val fromName = usersById[edge.fromUserId]?.name ?: edge.fromUserId
    val toName = usersById[edge.toUserId]?.name ?: edge.toUserId
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarCircle(
            name = fromName,
            colorHex = usersById[edge.fromUserId]?.avatarColor,
            size = 32.dp,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "$fromName pays $toName",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = MoneyFormatter.format(edge.amountMinor, edge.currency),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = SplitwiseTheme.colors.oweColor,
            )
        }
        OutlinedButton(
            onClick = onSettleClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text("Settle")
        }
    }
}

@Composable
private fun MemberBalanceChipCard(
    member: User,
    balances: List<MemberBalance>,
    fallbackCurrency: String,
    isCurrentUser: Boolean,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .width(132.dp)
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AvatarCircle(
                name = member.name,
                colorHex = member.avatarColor,
                size = 38.dp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isCurrentUser) "${member.name} (You)" else member.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (balances.isEmpty()) {
                BalanceText(
                    amountMinor = 0L,
                    currency = fallbackCurrency,
                    labelZero = "settled",
                    horizontalAlignment = Alignment.CenterHorizontally,
                )
            } else {
                balances.take(2).forEach { b ->
                    BalanceText(
                        amountMinor = b.netMinor,
                        currency = b.currency,
                        labelPositive = "gets back",
                        labelNegative = "owes",
                        labelZero = "settled",
                        amountStyle = MaterialTheme.typography.labelMedium,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupExpenseRow(
    expense: Expense,
    currentUserId: String?,
    usersById: Map<String, User>,
    onClick: () -> Unit,
    onRestore: () -> Unit,
) {
    val extended = SplitwiseTheme.colors
    val userPaid = expense.payers.filter { it.userId == currentUserId }.sumOf { it.paidMinor }
    val userOwed = expense.shares.filter { it.userId == currentUserId }.sumOf { it.owedMinor }
    val userNet = userPaid - userOwed
    val payerSummary = when (expense.payers.size) {
        0 -> ""
        1 -> {
            val payer = expense.payers.first()
            val name = if (payer.userId == currentUserId) "You" else usersById[payer.userId]?.name ?: payer.userId
            "$name paid ${MoneyFormatter.format(payer.paidMinor, expense.currency)}"
        }
        else -> "${expense.payers.size} people paid ${MoneyFormatter.format(expense.totalMinor, expense.currency)}"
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
        border = BorderStroke(1.dp, extended.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryBadge(category = expense.category, size = 42.dp)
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
                    text = if (expense.isDeleted) "Deleted · ${expense.date}" else "${expense.date} · $payerSummary",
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

private fun paymentMethodLabel(method: PaymentMethod): String = when (method) {
    PaymentMethod.CASH -> "Cash"
    PaymentMethod.UPI -> "UPI"
    PaymentMethod.VENMO -> "Venmo"
    PaymentMethod.PAYPAL -> "PayPal"
    PaymentMethod.BANK_TRANSFER -> "Bank"
    PaymentMethod.CARD -> "Card"
    PaymentMethod.OTHER -> "Payment"
}

@Composable
private fun GroupSettlementRow(
    settlement: Settlement,
    usersById: Map<String, User>,
    onDelete: () -> Unit,
) {
    val fromName = usersById[settlement.fromUserId]?.name ?: settlement.fromUserId
    val toName = usersById[settlement.toUserId]?.name ?: settlement.toUserId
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
                modifier = Modifier.size(28.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName paid $toName",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "${settlement.date} · ${paymentMethodLabel(settlement.paymentMethod)}" +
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
            if (!settlement.isDeleted) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete settlement",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManageMembersDialog(
    currentUserId: String?,
    members: List<User>,
    allFriends: List<FriendSummary>,
    isBusy: Boolean,
    onAddMember: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val memberIds = remember(members) { members.map { it.id }.toSet() }
    val addableFriends = remember(allFriends, memberIds) {
        allFriends.filter { it.user.id !in memberIds }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage members") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Current members",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                members.forEach { member ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AvatarCircle(name = member.name, colorHex = member.avatarColor, size = 34.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (member.id == currentUserId) "${member.name} (You)" else member.name,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (member.id != currentUserId && !member.isCurrentUser) {
                            IconButton(
                                enabled = !isBusy,
                                onClick = { onRemoveMember(member.id) },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PersonRemove,
                                    contentDescription = "Remove ${member.name}",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Add friends",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (addableFriends.isEmpty()) {
                    Text(
                        text = "All your friends are already in this group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    addableFriends.forEach { summary ->
                        val friend = summary.user
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarCircle(name = friend.name, colorHex = friend.avatarColor, size = 34.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = friend.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = !isBusy,
                                onClick = { onAddMember(friend.id) },
                            ) {
                                Text("Add")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Done")
            }
        },
    )
}

@Composable
private fun InviteShareDialog(
    group: Group,
    isBusy: Boolean,
    onCopyCode: () -> Unit,
    onShare: () -> Unit,
    onRegenerate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite to ${group.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Share this invite code or deep link so friends can join:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.inviteCode,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = group.inviteLink,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = onCopyCode) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy invite code")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onRegenerate,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New code")
                    }
                    Button(
                        onClick = onShare,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
