package com.splitwiseclone.ui.expenses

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.ExpenseComment
import com.splitwiseclone.bridge.ExpenseShare
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.SplitBar
import com.splitwiseclone.ui.components.SplitPart
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.components.personColor
import com.splitwiseclone.ui.groups.splitModeLabel
import com.splitwiseclone.ui.plan.frequencyLabel
import com.splitwiseclone.ui.theme.tabular
import java.math.BigDecimal

@Composable
fun ExpenseDetailScreen(
    container: AppContainer,
    expenseId: String,
    refreshVersion: Int = 0,
    onNavigateBack: () -> Unit,
    onEditExpense: (String) -> Unit,
    onDuplicateExpense: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val vm: ExpenseDetailViewModel = viewModel(
        key = "expense_detail_$expenseId",
        factory = remember(container.engine, expenseId) {
            ExpenseDetailViewModel.factory(container.engine, expenseId)
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var commentToDelete by remember { mutableStateOf<ExpenseComment?>(null) }
    var showFullReceipt by remember { mutableStateOf(false) }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh(showLoading = false)
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearStatus()
        }
    }

    val expense = state.expense
    val receipt = expense?.receiptUri?.let { container.receiptStorage.resolveLocalFile(it) ?: it }

    Scaffold(
        modifier = modifier.imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AppTopBar(title = "Expense", onBack = onNavigateBack) {
                if (expense != null && !expense.isDeleted) {
                    IconButton(onClick = { onEditExpense(expense.id) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit expense")
                    }
                    ExpenseMenu(
                        onDuplicate = { onDuplicateExpense(expense.id) },
                        onShare = {
                            container.exportShareHelper.shareText(expenseMessage(expense, state), "Share expense")
                        },
                        onDelete = { showDeleteConfirm = true },
                    )
                }
            }
        },
        bottomBar = {
            if (expense != null && !expense.isDeleted) {
                CommentBar(
                    text = state.commentDraft,
                    onTextChange = vm::updateCommentDraft,
                    onSend = { vm.addComment(onDataChanged) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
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
                if (expense == null) return@LazyColumn

                if (expense.isDeleted) {
                    item(key = "deleted") {
                        ListCard(Modifier.padding(bottom = 12.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text("This expense was deleted", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "It no longer counts towards anyone's balance.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(12.dp))
                                PrimaryButton("Restore it", onClick = { vm.restoreExpense(onDataChanged) })
                            }
                        }
                    }
                }

                item(key = "summary") { SummaryCard(expense, state, onOpenGroup) }
                item(key = "split_header") { SectionHeader(splitTitle(expense)) }
                item(key = "split") { SplitCard(expense, state) }

                expense.itemized?.let { items ->
                    item(key = "items_header") { SectionHeader("Items") }
                    item(key = "items") {
                        ListCard {
                            items.items.forEachIndexed { index, line ->
                                if (index > 0) RowDivider()
                                ListRow(
                                    title = if (line.quantity > 1) "${line.quantity} × ${line.name}" else line.name,
                                    subtitle = line.assignedUserIds.joinToString {
                                        nameOf(it, state.currentUser?.id, state.usersById)
                                    },
                                    trailing = { Money(line.amountMinor, expense.currency) },
                                )
                            }
                            listOf("Tax" to items.taxMinor, "Tip" to items.tipMinor, "Discount" to -items.discountMinor)
                                .filter { it.second != 0L }
                                .forEach { (label, amount) ->
                                    RowDivider()
                                    ListRow(title = label, trailing = { Money(amount, expense.currency) })
                                }
                        }
                    }
                }

                if (receipt != null) {
                    item(key = "receipt_header") { SectionHeader("Receipt") }
                    item(key = "receipt") {
                        AsyncImage(
                            model = receipt,
                            contentDescription = "Receipt photo, tap to enlarge",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(MaterialTheme.shapes.large)
                                .clickable { showFullReceipt = true },
                        )
                    }
                }

                if (expense.comments.isNotEmpty()) {
                    item(key = "comments_header") { SectionHeader("Comments") }
                    item(key = "comments") {
                        ListCard {
                            expense.comments.forEachIndexed { index, comment ->
                                if (index > 0) RowDivider()
                                CommentRow(comment, state, onDelete = { commentToDelete = comment })
                            }
                        }
                    }
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showDeleteConfirm && expense != null) {
        ConfirmDeleteDialog(
            title = "Delete ${expense.description}?",
            message = "Balances will be worked out without it. You can restore it later from Activity.",
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteExpense(onDataChanged)
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    commentToDelete?.let { comment ->
        ConfirmDeleteDialog(
            title = "Delete this comment?",
            message = "\"${comment.body.take(120)}\"",
            onConfirm = {
                commentToDelete = null
                vm.deleteComment(comment.id, onDataChanged)
            },
            onDismiss = { commentToDelete = null },
        )
    }

    if (showFullReceipt && receipt != null) {
        Dialog(
            onDismissRequest = { showFullReceipt = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                Box {
                    AsyncImage(
                        model = receipt,
                        contentDescription = "Receipt photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    FilledTonalIconButton(
                        onClick = { showFullReceipt = false },
                        modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                    ) { Icon(Icons.Default.Close, contentDescription = "Close photo") }
                }
            }
        }
    }
}

@Composable
private fun ExpenseMenu(onDuplicate: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choose = { action: () -> Unit ->
        open = false
        action()
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "More expense options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Add again") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = { choose(onDuplicate) },
            )
            DropdownMenuItem(
                text = { Text("Share") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                onClick = { choose(onShare) },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                },
                onClick = { choose(onDelete) },
            )
        }
    }
}

@Composable
private fun SummaryCard(expense: Expense, state: ExpenseDetailUiState, onOpenGroup: (String) -> Unit) {
    val me = state.currentUser?.id
    val involved = expense.shares.any { it.userId == me } || expense.payers.any { it.userId == me }
    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = expense.description,
                        style = MaterialTheme.typography.titleLarge,
                        textDecoration = if (expense.isDeleted) TextDecoration.LineThrough else null,
                    )
                    Text(
                        text = MoneyFormatter.format(expense.totalMinor, expense.currency),
                        style = MaterialTheme.typography.displaySmall,
                    )
                }
                CategoryBadge(category = expense.category, size = 48.dp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = listOfNotNull(
                    friendlyDate(expense.date),
                    categoryLabel(expense.category),
                    state.recurringRule?.let { "Repeats ${frequencyLabel(it.frequency).lowercase()}" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (involved && !expense.isDeleted) {
                Spacer(Modifier.height(16.dp))
                BalanceText(
                    amountMinor = expense.netFor(me),
                    currency = expense.currency,
                    labelPositive = "you lent",
                    labelNegative = "you owe for this",
                    labelZero = "You paid exactly your share",
                    amountStyle = MaterialTheme.typography.titleLarge,
                    horizontalAlignment = Alignment.Start,
                )
            }
            if (expense.notes.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(expense.notes, style = MaterialTheme.typography.bodyLarge)
            }
        }
        state.group?.let { group ->
            RowDivider()
            ListRow(title = group.name, onClick = { onOpenGroup(group.id) }, trailing = { RowChevron() })
        }
    }
}

private fun splitTitle(expense: Expense): String = when (expense.splitMode) {
    SplitMode.EQUAL -> "Split equally"
    SplitMode.EXACT -> "Split by exact amounts"
    SplitMode.PERCENT -> "Split by percentage"
    SplitMode.SHARES -> "Split by shares"
    SplitMode.ADJUSTMENT -> "Split with adjustments"
    SplitMode.ITEMIZED -> "Split by item"
}

/** Everyone involved: their part of the bill, and what they put in if they paid. */
@Composable
private fun SplitCard(expense: Expense, state: ExpenseDetailUiState) {
    val me = state.currentUser?.id
    val paidBy = expense.payers.associate { it.userId to it.paidMinor }
    val shares = expense.shares.associateBy { it.userId }
    val people = (expense.payers.map { it.userId } + expense.shares.map { it.userId }).distinct()

    ListCard {
        SplitBar(
            parts = people.map { id ->
                SplitPart(id, shares[id]?.owedMinor ?: 0L, personColor(state.usersById[id]?.avatarColor))
            },
            description = "Split: " + people.joinToString { id ->
                "${nameOf(id, me, state.usersById)} " +
                    MoneyFormatter.format(shares[id]?.owedMinor ?: 0L, expense.currency)
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
        )
        people.forEachIndexed { index, id ->
            if (index > 0) RowDivider()
            val user = state.usersById[id]
            ListRow(
                title = nameOf(id, me, state.usersById),
                subtitle = listOfNotNull(
                    paidBy[id]?.let { "Paid ${MoneyFormatter.format(it, expense.currency)}" },
                    shares[id]?.let { shareDetail(it, expense.currency) },
                ).joinToString(" · "),
                leading = { AvatarCircle(user?.name.orEmpty(), user?.avatarColor) },
                trailing = { Money(shares[id]?.owedMinor ?: 0L, expense.currency) },
            )
        }
    }
}

private fun shareDetail(share: ExpenseShare, currency: String): String? {
    share.percentBp?.let {
        return BigDecimal.valueOf(it).movePointLeft(2).stripTrailingZeros().toPlainString() + "%"
    }
    share.weight?.let { return if (it == 1L) "1 share" else "$it shares" }
    return share.adjustmentMinor?.takeIf { it != 0L }
        ?.let { "Adjusted ${MoneyFormatter.format(it, currency, showPlusSign = true)}" }
}

@Composable
private fun Money(amountMinor: Long, currency: String) {
    Text(
        text = MoneyFormatter.format(amountMinor, currency),
        style = MaterialTheme.typography.titleSmall.tabular,
    )
}

@Composable
private fun CommentRow(comment: ExpenseComment, state: ExpenseDetailUiState, onDelete: () -> Unit) {
    val author = state.usersById[comment.authorId]
    Row(
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarCircle(author?.name.orEmpty(), author?.avatarColor, size = 32.dp)
        Column(Modifier.weight(1f)) {
            Text(
                text = "${nameOf(comment.authorId, state.currentUser?.id, state.usersById)} · " +
                    friendlyDate(comment.createdAt.take(10)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(comment.body, style = MaterialTheme.typography.bodyLarge)
        }
        TextButton(onClick = onDelete) { Text("Delete") }
    }
}

@Composable
private fun CommentBar(text: String, onTextChange: (String) -> Unit, onSend: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        AppTextField(
            value = text,
            onValueChange = onTextChange,
            placeholder = "Add a comment",
            onCanvas = true,
            trailingIcon = {
                IconButton(onClick = onSend, enabled = text.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment")
                }
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .heightIn(min = 52.dp),
        )
    }
}

private fun expenseMessage(expense: Expense, state: ExpenseDetailUiState): String {
    val name = { id: String -> state.usersById[id]?.name ?: "Someone" }
    val money = { amount: Long -> MoneyFormatter.format(amount, expense.currency) }
    return buildString {
        appendLine("${expense.description}: ${money(expense.totalMinor)} (${friendlyDate(expense.date)})")
        appendLine("Paid by " + expense.payers.joinToString { "${name(it.userId)} ${money(it.paidMinor)}" })
        append(
            "${splitModeLabel(expense.splitMode)}: " +
                expense.shares.joinToString { "${name(it.userId)} ${money(it.owedMinor)}" },
        )
    }
}
