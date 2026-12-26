package com.splitwiseclone.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.GroupDetail
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AddPersonField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalancesColumn
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.LegendItem
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.SplitBar
import com.splitwiseclone.ui.components.SplitPart
import com.splitwiseclone.ui.components.SwitchRow
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.monthTitle
import com.splitwiseclone.ui.components.personColor
import com.splitwiseclone.ui.expenses.ExpenseRow
import com.splitwiseclone.ui.expenses.SettlementRow
import com.splitwiseclone.ui.expenses.nameOf
import com.splitwiseclone.ui.share.SharingCard
import com.splitwiseclone.ui.theme.SplitwiseTheme

/** Expenses and payments in one list, newest first. */
private sealed interface Entry {
    val id: String
    val date: String
    val createdAt: String

    data class Spent(val expense: Expense) : Entry {
        override val id get() = expense.id
        override val date get() = expense.date
        override val createdAt get() = expense.createdAt
    }

    data class Paid(val settlement: Settlement) : Entry {
        override val id get() = settlement.id
        override val date get() = settlement.date
        override val createdAt get() = settlement.createdAt
    }
}

private enum class GroupTab(val label: String) { EXPENSES("Expenses"), BALANCES("Balances") }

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

    var tab by rememberSaveable { mutableStateOf(GroupTab.EXPENSES) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showMembersDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var openSettlement by remember { mutableStateOf<Settlement?>(null) }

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
    val currentUserId = state.currentUser?.id
    val usersById = remember(detail?.members, state.currentUser, state.allFriends) {
        (state.allFriends.map { it.user } + listOfNotNull(state.currentUser) + detail?.members.orEmpty())
            .associateBy { it.id }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(title = group?.name ?: "Group", onBack = onNavigateBack) {
                IconButton(onClick = { onOpenSearch(groupId) }) {
                    Icon(Icons.Default.Search, contentDescription = "Search this group")
                }
                IconButton(onClick = { onOpenInsights(groupId) }) {
                    Icon(Icons.Default.Insights, contentDescription = "Insights for this group")
                }
                if (group != null) {
                    GroupMenu(
                        isArchived = group.isArchived,
                        onEdit = { showEditDialog = true },
                        onMembers = { showMembersDialog = true },
                        onToggleArchive = { vm.archiveGroup(!group.isArchived, onDataChanged) },
                        onDelete = { showDeleteConfirm = true },
                    )
                }
            }
        },
        floatingActionButton = {
            if (group != null && !group.isArchived) {
                ExtendedFloatingActionButton(
                    onClick = { onAddExpense(groupId) },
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
                state.errorMessage?.let { msg ->
                    item(key = "error") {
                        ErrorBanner(
                            message = msg,
                            onRetry = { vm.refresh() },
                            onDismiss = vm::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
                if (detail == null) return@LazyColumn

                item(key = "summary") {
                    GroupSummaryCard(
                        detail = detail,
                        currentUserId = currentUserId,
                        onAddPeople = { showMembersDialog = true },
                        onSettleUp = { onSettleUp(groupId, null, null, null, detail.group.defaultCurrency) },
                        onShare = {
                            container.exportShareHelper.shareText(
                                balancesMessage(detail, currentUserId, usersById),
                                title = "Share balances",
                            )
                        },
                    )
                }
                item(key = "sharing") {
                    Box(Modifier.padding(top = 12.dp)) {
                        SharingCard(container, detail.group, state.currentUser, onDataChanged)
                    }
                }
                item(key = "tabs") {
                    Row(
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GroupTab.entries.forEach { entry ->
                            ChoiceChip(label = entry.label, selected = tab == entry, onClick = { tab = entry })
                        }
                    }
                }
                when (tab) {
                    GroupTab.EXPENSES -> timeline(
                        detail = detail,
                        currentUserId = currentUserId,
                        usersById = usersById,
                        onOpenExpense = onOpenExpense,
                        onRestoreExpense = { vm.restoreExpense(it, onDataChanged) },
                        onOpenSettlement = { openSettlement = it },
                    )
                    GroupTab.BALANCES -> balances(
                        detail = detail,
                        currentUserId = currentUserId,
                        usersById = usersById,
                        onSettle = { edge ->
                            onSettleUp(groupId, edge.fromUserId, edge.toUserId, edge.amountMinor, edge.currency)
                        },
                        onToggleSimplify = { vm.toggleSimplifyDebts(it, onDataChanged) },
                        onManageMembers = { showMembersDialog = true },
                    )
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showEditDialog && group != null) {
        CreateEditGroupDialog(
            existingGroup = group,
            currencies = state.currencies,
            defaultCurrency = group.defaultCurrency,
            isBusy = state.isBusy,
            onDismiss = { showEditDialog = false },
            onSave = { name, type, _, _, simplify, splitMode, currency ->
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
            currentUserId = currentUserId,
            members = detail.members,
            allFriends = state.allFriends,
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            onAddMember = { userId -> vm.addMember(userId, onDataChanged) },
            onAddPerson = { name -> vm.addPerson(name, onDataChanged) },
            onRemoveMember = { userId -> vm.removeMember(userId, onDataChanged) },
            onDismiss = { showMembersDialog = false },
        )
    }

    if (showDeleteConfirm && group != null) {
        ConfirmDeleteDialog(
            title = "Delete ${group.name}?",
            message = "This removes the group for good. If people still owe each other, archive it instead.",
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteGroup {
                    container.sync.onGroupDeleted(groupId)
                    onDataChanged()
                    onNavigateBack()
                }
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    openSettlement?.let { settlement ->
        ConfirmDeleteDialog(
            title = "Remove this payment?",
            message = "The ${MoneyFormatter.format(settlement.amountMinor, settlement.currency)} payment will no " +
                "longer count, and the group's balances will go back to what they were.",
            confirmLabel = "Remove payment",
            dismissLabel = "Keep it",
            onConfirm = {
                openSettlement = null
                vm.deleteSettlement(settlement.id, onDataChanged)
            },
            onDismiss = { openSettlement = null },
        )
    }
}

@Composable
private fun GroupMenu(
    isArchived: Boolean,
    onEdit: () -> Unit,
    onMembers: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val choose = { action: () -> Unit ->
        open = false
        action()
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More group options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Edit group") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { choose(onEdit) },
            )
            DropdownMenuItem(
                text = { Text("Add or remove people") },
                leadingIcon = { Icon(Icons.Default.PersonAdd, contentDescription = null) },
                onClick = { choose(onMembers) },
            )
            DropdownMenuItem(
                text = { Text(if (isArchived) "Unarchive group" else "Archive group") },
                leadingIcon = {
                    Icon(if (isArchived) Icons.Default.Unarchive else Icons.Default.Archive, contentDescription = null)
                },
                onClick = { choose(onToggleArchive) },
            )
            DropdownMenuItem(
                text = { Text("Delete group", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = { choose(onDelete) },
            )
        }
    }
}

/** Your position, then the group's total divided by who paid for it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupSummaryCard(
    detail: GroupDetail,
    currentUserId: String?,
    onSettleUp: () -> Unit,
    onShare: () -> Unit,
    onAddPeople: () -> Unit,
) {
    val yours = detail.memberBalances
        .filter { it.userId == currentUserId }
        .map { CurrencyAmount(it.currency, it.netMinor) }
    // Amounts in different currencies cannot share one bar, so it shows the biggest one.
    val mainTotal = detail.totalSpentByCurrency.maxByOrNull { total ->
        detail.expenses.count { !it.isDeleted && it.currency == total.currency }
    }

    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            BalancesColumn(
                balances = yours,
                fallbackCurrency = detail.displayCurrency,
                labelPositive = "you get back",
                labelNegative = "you owe",
                labelZero = "You are settled up here",
                amountStyle = MaterialTheme.typography.displaySmall,
                horizontalAlignment = Alignment.Start,
            )
            if (mainTotal != null) {
                val payers = detail.members.mapNotNull { member ->
                    val paid = detail.memberBalances
                        .filter { it.userId == member.id && it.currency == mainTotal.currency }
                        .sumOf { it.paidMinor }
                    if (paid > 0L) member to paid else null
                }.sortedByDescending { it.second }

                Spacer(Modifier.height(18.dp))
                Text(
                    text = detail.totalSpentByCurrency.joinToString(" + ") {
                        MoneyFormatter.format(it.amountMinor, it.currency)
                    } + " spent by " + peopleCount(detail.members.size).lowercase(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                SplitBar(
                    parts = payers.map { (member, paid) ->
                        SplitPart(member.id, paid, personColor(member.avatarColor))
                    },
                    description = "Who paid: " + payers.joinToString { (member, paid) ->
                        "${member.name} ${MoneyFormatter.format(paid, mainTotal.currency)}"
                    },
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    payers.forEach { (member, paid) ->
                        val name = if (member.id == currentUserId) "You" else member.name.substringBefore(' ')
                        LegendItem(
                            label = "$name paid ${MoneyFormatter.format(paid, mainTotal.currency)}",
                            color = personColor(member.avatarColor),
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            if (detail.members.size < 2) {
                Text(
                    text = "It is only you in here so far.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = "Add people",
                    icon = Icons.Default.PersonAdd,
                    onClick = onAddPeople,
                    modifier = Modifier.fillMaxWidth(),
                )
                return@Column
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(
                    text = "Settle up",
                    icon = Icons.Default.Payments,
                    onClick = onSettleUp,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    text = "Share",
                    icon = Icons.Default.Share,
                    onClick = onShare,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun LazyListScope.timeline(
    detail: GroupDetail,
    currentUserId: String?,
    usersById: Map<String, User>,
    onOpenExpense: (String) -> Unit,
    onRestoreExpense: (String) -> Unit,
    onOpenSettlement: (Settlement) -> Unit,
) {
    val entries = (detail.expenses.map(Entry::Spent) + detail.settlements.map(Entry::Paid))
        .sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.createdAt })
    if (entries.isEmpty()) {
        item(key = "no_expenses") {
            EmptyStateView(
                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                title = "Nothing here yet",
                subtitle = "Add the first shared cost and everyone's balance appears here.",
            )
        }
    }
    entries.groupBy { it.date.take(7) }.forEach { (month, inMonth) ->
        item(key = "month_$month") { SectionHeader(monthTitle(month)) }
        cardItems(inMonth, key = { it.id }) { entry ->
            when (entry) {
                is Entry.Spent -> ExpenseRow(
                    expense = entry.expense,
                    currentUserId = currentUserId,
                    usersById = usersById,
                    onClick = { onOpenExpense(entry.id) },
                    onRestore = { onRestoreExpense(entry.id) },
                )
                is Entry.Paid -> SettlementRow(
                    settlement = entry.settlement,
                    currentUserId = currentUserId,
                    usersById = usersById,
                    onClick = { onOpenSettlement(entry.settlement) },
                )
            }
        }
    }
}

private fun LazyListScope.balances(
    detail: GroupDetail,
    currentUserId: String?,
    usersById: Map<String, User>,
    onSettle: (DebtEdge) -> Unit,
    onToggleSimplify: (Boolean) -> Unit,
    onManageMembers: () -> Unit,
) {
    item(key = "payments_header") { SectionHeader("Payments to make") }
    if (detail.activeDebts.isEmpty()) {
        item(key = "all_settled") {
            ListCard {
                ListRow(
                    title = "Everyone is settled up",
                    leading = {
                        IconTile(
                            icon = Icons.Default.Check,
                            tint = SplitwiseTheme.colors.owedColor,
                            background = SplitwiseTheme.colors.owedContainer,
                        )
                    },
                )
            }
        }
    } else {
        cardItems(
            detail.activeDebts,
            key = { "debt_${it.fromUserId}_${it.toUserId}_${it.currency}" },
        ) { edge ->
            val from = usersById[edge.fromUserId]
            val to = nameOf(edge.toUserId, currentUserId, usersById).let { if (it == "You") "you" else it }
            val verb = if (edge.fromUserId == currentUserId) "pay" else "pays"
            ListRow(
                title = "${nameOf(edge.fromUserId, currentUserId, usersById)} $verb $to",
                subtitle = MoneyFormatter.format(edge.amountMinor, edge.currency),
                leading = { AvatarCircle(from?.name.orEmpty(), from?.avatarColor) },
                trailing = { TextButton(onClick = { onSettle(edge) }) { Text("Settle") } },
            )
        }
    }
    item(key = "simplify") {
        ListCard(Modifier.padding(top = 12.dp)) {
            val saved = detail.rawDebts.size - detail.simplifiedDebts.size
            SwitchRow(
                title = "Simplify debts",
                subtitle = if (saved > 0) {
                    "${detail.simplifiedDebts.size} payments instead of ${detail.rawDebts.size}, same totals"
                } else {
                    "Combines payments when that means fewer of them"
                },
                checked = detail.group.simplifyDebts,
                onCheckedChange = onToggleSimplify,
            )
        }
    }
    item(key = "people_header") {
        SectionHeader("People", actionLabel = "Add or remove", onActionClick = onManageMembers)
    }
    cardItems(detail.members, key = { "member_${it.id}" }) { member ->
        val theirs = detail.memberBalances.filter { it.userId == member.id }
        ListRow(
            title = if (member.id == currentUserId) "You" else member.name,
            subtitle = theirs.joinToString(" + ") { MoneyFormatter.format(it.owedMinor, it.currency) }
                .let { if (it.isEmpty()) null else "Share of costs $it" },
            leading = { AvatarCircle(member.name, member.avatarColor) },
            trailing = {
                BalancesColumn(
                    balances = theirs.map { CurrencyAmount(it.currency, it.netMinor) },
                    fallbackCurrency = detail.displayCurrency,
                    labelPositive = if (member.id == currentUserId) "get back" else "gets back",
                    labelNegative = if (member.id == currentUserId) "owe" else "owes",
                    amountStyle = MaterialTheme.typography.titleSmall,
                )
            },
        )
    }
}

/** Plain text for a group chat: works for people who do not have the app. */
internal fun balancesMessage(
    detail: GroupDetail,
    currentUserId: String?,
    usersById: Map<String, User>,
): String = buildString {
    // In a shared message "You" would be ambiguous, so everyone goes by name.
    val name = { id: String -> usersById[id]?.name ?: "Someone" }
    appendLine(detail.group.name)
    if (detail.totalSpentByCurrency.isNotEmpty()) {
        val total = detail.totalSpentByCurrency.joinToString(" + ") {
            MoneyFormatter.format(it.amountMinor, it.currency)
        }
        appendLine("Spent so far: $total")
    }
    appendLine()
    if (detail.activeDebts.isEmpty()) {
        append("Everyone is settled up.")
    } else {
        appendLine("To settle up:")
        append(
            detail.activeDebts.joinToString("\n") {
                "${name(it.fromUserId)} pays ${name(it.toUserId)} ${MoneyFormatter.format(it.amountMinor, it.currency)}"
            },
        )
    }
}

@Composable
private fun ManageMembersDialog(
    currentUserId: String?,
    members: List<User>,
    allFriends: List<FriendSummary>,
    isBusy: Boolean,
    errorMessage: String?,
    onAddMember: (String) -> Unit,
    onAddPerson: (String) -> Unit,
    onRemoveMember: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val addable = remember(allFriends, members) {
        allFriends.map { it.user }.filter { friend -> members.none { it.id == friend.id } }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("People in this group") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                errorMessage?.let { ErrorBanner(it, Modifier.padding(bottom = 8.dp)) }
                AddPersonField(onAdd = onAddPerson, enabled = !isBusy, modifier = Modifier.padding(bottom = 8.dp))
                members.forEach { member ->
                    val isYou = member.id == currentUserId
                    PersonActionRow(
                        user = member,
                        name = if (isYou) "You" else member.name,
                        action = if (isYou) null else "Remove",
                        enabled = !isBusy,
                        onAction = { onRemoveMember(member.id) },
                    )
                }
                if (addable.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = SplitwiseTheme.colors.hairline,
                    )
                    addable.forEach { friend ->
                        PersonActionRow(
                            user = friend,
                            name = friend.name,
                            action = "Add",
                            enabled = !isBusy,
                            onAction = { onAddMember(friend.id) },
                        )
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun PersonActionRow(
    user: User,
    name: String,
    action: String?,
    enabled: Boolean,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarCircle(user.name, user.avatarColor, size = 34.dp)
        Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (action != null) {
            TextButton(onClick = onAction, enabled = enabled) { Text(action) }
        }
    }
}
