package com.splitwiseclone.ui.expenses

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExpenseComment
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalanceText
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.groups.splitModeLabel
import com.splitwiseclone.ui.theme.SplitwiseTheme
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseDetailScreen(
    container: AppContainer,
    expenseId: String,
    refreshVersion: Int = 0,
    onNavigateBack: () -> Unit,
    onEditExpense: (String) -> Unit,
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
    val currentUserId = state.currentUser?.id

    Scaffold(
        modifier = modifier.imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Expense details", fontWeight = FontWeight.Bold) },
                actions = {
                    if (expense != null) {
                        IconButton(
                            onClick = {
                                val summary = buildString {
                                    append("${expense.description} — ")
                                    append(MoneyFormatter.format(expense.totalMinor, expense.currency))
                                    append(" (${expense.date})\n")
                                    append("Paid by: ")
                                    append(
                                        expense.payers.joinToString(", ") {
                                            val name = state.usersById[it.userId]?.name ?: it.userId
                                            "$name (${MoneyFormatter.format(it.paidMinor, expense.currency)})"
                                        },
                                    )
                                    append("\nSplit (${splitModeLabel(expense.splitMode)}): ")
                                    append(
                                        expense.shares.joinToString(", ") {
                                            val name = state.usersById[it.userId]?.name ?: it.userId
                                            "$name (${MoneyFormatter.format(it.owedMinor, expense.currency)})"
                                        },
                                    )
                                }
                                container.exportShareHelper.shareText(summary, "Share expense summary")
                            },
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share expense summary")
                        }
                        if (expense.isDeleted) {
                            IconButton(onClick = { vm.restoreExpense(onDataChanged) }) {
                                Icon(
                                    Icons.Default.RestoreFromTrash,
                                    contentDescription = "Restore expense",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            IconButton(onClick = { onEditExpense(expense.id) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit expense")
                            }
                            IconButton(onClick = { showDeleteConfirm = true }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete expense",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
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
                state.isLoading -> LoadingOverlay(overlay = false, message = "Loading expense...")
                expense == null -> {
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
                    val yourPaid = expense.payers.filter { it.userId == currentUserId }.sumOf { it.paidMinor }
                    val yourOwed = expense.shares.filter { it.userId == currentUserId }.sumOf { it.owedMinor }
                    val yourNet = yourPaid - yourOwed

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

                        if (expense.isDeleted) {
                            item(key = "deleted_banner") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "This expense is deleted.",
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                        Button(onClick = { vm.restoreExpense(onDataChanged) }) {
                                            Text("Restore")
                                        }
                                    }
                                }
                            }
                        }

                        // Hero summary card
                        item(key = "hero") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CategoryBadge(category = expense.category, size = 56.dp)
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = expense.description,
                                                style = MaterialTheme.typography.headlineSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    textDecoration = if (expense.isDeleted) {
                                                        TextDecoration.LineThrough
                                                    } else TextDecoration.None,
                                                ),
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = MoneyFormatter.format(expense.totalMinor, expense.currency),
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = "${expense.date} · ${splitModeLabel(expense.splitMode)} split",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CategoryBadge(category = expense.category, showLabel = true)
                                        state.group?.let { grp ->
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                modifier = Modifier.clickable { onOpenGroup(grp.id) },
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        Icons.Default.Groups,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp),
                                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    )
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        text = grp.name,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                        if (expense.recurringRuleId != null) {
                                            val freqLabel = state.recurringRule?.frequency?.let { f ->
                                                when (f) {
                                                    RecurrenceFrequency.DAILY -> "Daily"
                                                    RecurrenceFrequency.WEEKLY -> "Weekly"
                                                    RecurrenceFrequency.BIWEEKLY -> "Biweekly"
                                                    RecurrenceFrequency.MONTHLY -> "Monthly"
                                                    RecurrenceFrequency.YEARLY -> "Yearly"
                                                }
                                            } ?: "Recurring"
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        Icons.Default.Repeat,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = freqLabel,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))
                                    HorizontalDivider()
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Your net impact",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        BalanceText(
                                            amountMinor = yourNet,
                                            currency = expense.currency,
                                            labelPositive = "you lent",
                                            labelNegative = "you borrowed",
                                            labelZero = "even / not involved",
                                            amountStyle = MaterialTheme.typography.titleMedium,
                                        )
                                    }

                                    if (expense.notes.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = MaterialTheme.shapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                text = expense.notes,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.padding(10.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Payers breakdown
                        item(key = "payers") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Paid by",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    expense.payers.forEach { payer ->
                                        val user = state.usersById[payer.userId]
                                        val name = if (payer.userId == currentUserId) {
                                            "${user?.name ?: "You"} (You)"
                                        } else {
                                            user?.name ?: payer.userId
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            AvatarCircle(name = user?.name ?: name, colorHex = user?.avatarColor, size = 34.dp)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = MoneyFormatter.format(payer.paidMinor, expense.currency),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = extended.owedColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Shares breakdown
                        item(key = "shares") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                ),
                                border = BorderStroke(1.dp, extended.cardBorder),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Split breakdown (${splitModeLabel(expense.splitMode)})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    expense.shares.forEach { share ->
                                        val user = state.usersById[share.userId]
                                        val name = if (share.userId == currentUserId) {
                                            "${user?.name ?: "You"} (You)"
                                        } else {
                                            user?.name ?: share.userId
                                        }
                                        val meta = buildString {
                                            share.percentBp?.let { bp ->
                                                append(
                                                    BigDecimal.valueOf(bp)
                                                        .movePointLeft(2)
                                                        .stripTrailingZeros()
                                                        .toPlainString() + "%",
                                                )
                                            }
                                            share.weight?.let { w ->
                                                if (isNotEmpty()) append(" · ")
                                                append("$w shares")
                                            }
                                            share.adjustmentMinor?.let { adj ->
                                                if (adj != 0L) {
                                                    if (isNotEmpty()) append(" · ")
                                                    append(
                                                        "adj ${
                                                            MoneyFormatter.format(adj, expense.currency, showPlusSign = true)
                                                        }",
                                                    )
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            AvatarCircle(name = user?.name ?: name, colorHex = user?.avatarColor, size = 34.dp)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                if (meta.isNotEmpty()) {
                                                    Text(
                                                        text = meta,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = MoneyFormatter.format(share.owedMinor, expense.currency),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = extended.oweColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Itemized breakdown card
                        expense.itemized?.let { receipt ->
                            item(key = "itemized") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    ),
                                    border = BorderStroke(1.dp, extended.cardBorder),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Itemized receipt",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                        receipt.items.forEach { line ->
                                            val assignees = line.assignedUserIds.joinToString(", ") { uid ->
                                                if (uid == currentUserId) "You"
                                                else state.usersById[uid]?.name ?: uid
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = if (line.quantity > 1) "${line.quantity}× ${line.name}" else line.name,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                    )
                                                    Text(
                                                        text = assignees,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Text(
                                                    text = MoneyFormatter.format(line.amountMinor, expense.currency),
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        fontWeight = FontWeight.Medium,
                                                    ),
                                                )
                                            }
                                        }
                                        HorizontalDivider()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text("Tax", style = MaterialTheme.typography.bodySmall)
                                            Text(
                                                MoneyFormatter.format(receipt.taxMinor, expense.currency),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text("Tip", style = MaterialTheme.typography.bodySmall)
                                            Text(
                                                MoneyFormatter.format(receipt.tipMinor, expense.currency),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        if (receipt.discountMinor != 0L) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text("Discount", style = MaterialTheme.typography.bodySmall)
                                                Text(
                                                    "-${MoneyFormatter.format(receipt.discountMinor, expense.currency)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                        state.itemizedBreakdown?.perUser?.let { perUser ->
                                            if (perUser.isNotEmpty()) {
                                                HorizontalDivider()
                                                Text(
                                                    text = "Prorated per person",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                perUser.forEach { u ->
                                                    val label = if (u.userId == currentUserId) "You"
                                                    else state.usersById[u.userId]?.name ?: u.userId
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Text(
                                                            text = buildString {
                                                                append("$label (items ${MoneyFormatter.format(u.itemsMinor, expense.currency)}")
                                                                append(", tax ${MoneyFormatter.format(u.taxMinor, expense.currency)}")
                                                                append(", tip ${MoneyFormatter.format(u.tipMinor, expense.currency)}")
                                                                if (u.discountMinor != 0L) {
                                                                    append(", disc -${MoneyFormatter.format(u.discountMinor, expense.currency)}")
                                                                }
                                                                append(")")
                                                            },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                        )
                                                        Text(
                                                            text = MoneyFormatter.format(u.totalMinor, expense.currency),
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontWeight = FontWeight.Bold,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Receipt preview
                        expense.receiptUri?.takeIf { it.isNotBlank() }?.let { uri ->
                            item(key = "receipt") {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    ),
                                    border = BorderStroke(1.dp, extended.cardBorder),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Receipt",
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    val shareUri = container.receiptStorage.getShareableUri(uri)
                                                    if (shareUri != null) {
                                                        container.exportShareHelper.shareUri(
                                                            uri = shareUri,
                                                            mimeType = "image/*",
                                                            title = "Share receipt",
                                                        )
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    Icons.Default.Share,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Share")
                                            }
                                        }
                                        AsyncImage(
                                            model = container.receiptStorage.resolveLocalFile(uri) ?: uri,
                                            contentDescription = "Receipt image — tap to zoom",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(200.dp)
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable { showFullReceipt = true },
                                        )
                                    }
                                }
                            }
                        }

                        // Comments header & list
                        item(key = "comments_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Icon(
                                    Icons.Default.ChatBubbleOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Comments (${expense.comments.size})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (expense.comments.isEmpty()) {
                            item(key = "comments_empty") {
                                Text(
                                    text = "No comments yet. Start a note thread below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            items(expense.comments, key = { "cmt_${it.id}" }) { comment ->
                                CommentRow(
                                    comment = comment,
                                    author = state.usersById[comment.authorId],
                                    isCurrentUser = comment.authorId == currentUserId,
                                    onDelete = { commentToDelete = comment },
                                )
                            }
                        }

                        // Comment composer
                        item(key = "comment_composer") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = state.commentDraft,
                                    onValueChange = vm::updateCommentDraft,
                                    placeholder = { Text("Add a comment...") },
                                    singleLine = false,
                                    maxLines = 3,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    enabled = state.commentDraft.trim().isNotEmpty() && !state.isBusy,
                                    onClick = { vm.addComment(onDataChanged) },
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Post comment",
                                        tint = if (state.commentDraft.trim().isNotEmpty()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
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

    if (showDeleteConfirm && expense != null) {
        ConfirmDeleteDialog(
            title = "Delete \"${expense.description}\"?",
            message = "This moves the expense to deleted history. You can restore it later from here or the Activity feed.",
            onConfirm = {
                showDeleteConfirm = false
                vm.deleteExpense(onDataChanged)
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    commentToDelete?.let { cmt ->
        ConfirmDeleteDialog(
            title = "Delete comment?",
            message = "This permanently removes the comment.",
            onConfirm = {
                commentToDelete = null
                vm.deleteComment(cmt.id, onDataChanged)
            },
            onDismiss = { commentToDelete = null },
        )
    }

    if (showFullReceipt && expense?.receiptUri != null) {
        Dialog(onDismissRequest = { showFullReceipt = false }) {
            Surface(shape = MaterialTheme.shapes.medium) {
                AsyncImage(
                    model = container.receiptStorage.resolveLocalFile(expense.receiptUri) ?: expense.receiptUri,
                    contentDescription = "Full receipt preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showFullReceipt = false },
                )
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: ExpenseComment,
    author: User?,
    isCurrentUser: Boolean,
    onDelete: () -> Unit,
) {
    val name = if (isCurrentUser) "${author?.name ?: "You"} (You)" else author?.name ?: comment.authorId
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AvatarCircle(name = author?.name ?: name, colorHex = author?.avatarColor, size = 32.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = comment.createdAt.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = comment.body,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (isCurrentUser) {
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Delete comment",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
