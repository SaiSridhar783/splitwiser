package com.splitwiseclone.ui.settle

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.CurrencyChip
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.theme.SplitwiseTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettleUpScreen(
    container: AppContainer,
    groupId: String? = null,
    friendId: String? = null,
    initialFromUserId: String? = null,
    initialToUserId: String? = null,
    initialAmountMinor: Long? = null,
    initialCurrency: String? = null,
    onNavigateBack: () -> Unit,
    onSettled: () -> Unit = onNavigateBack,
    modifier: Modifier = Modifier,
) {
    val viewModel: SettleUpViewModel = viewModel(
        factory = SettleUpViewModel.factory(container.engine),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var settlementToDelete by remember { mutableStateOf<Settlement?>(null) }

    LaunchedEffect(groupId, friendId, initialFromUserId, initialToUserId, initialAmountMinor, initialCurrency) {
        viewModel.initialize(
            groupId = groupId,
            friendId = friendId,
            initialFromUserId = initialFromUserId,
            initialToUserId = initialToUserId,
            initialAmountMinor = initialAmountMinor,
            initialCurrency = initialCurrency,
        )
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearInfo()
    }

    LaunchedEffect(state.pendingUpiUri) {
        val uri = state.pendingUpiUri ?: return@LaunchedEffect
        viewModel.consumePendingUpiUri()
        container.paymentIntentHelper.openPaymentUri(uri).onFailure { err ->
            scope.launch {
                snackbarHostState.showSnackbar(
                    err.message ?: "No UPI app found. Try Share UPI link instead.",
                )
            }
        }
    }

    LaunchedEffect(state.pendingShareText) {
        val text = state.pendingShareText ?: return@LaunchedEffect
        viewModel.consumePendingShareText()
        container.exportShareHelper.shareText(
            text = text,
            title = "Share UPI payment link",
        ).onFailure { err ->
            scope.launch {
                snackbarHostState.showSnackbar(err.message ?: "Unable to open share sheet.")
            }
        }
    }

    LaunchedEffect(state.settledSuccess) {
        if (state.settledSuccess) {
            viewModel.consumeSettledSuccess()
            onSettled()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Settle up") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Navigate back",
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = viewModel::refresh,
                            onDismiss = viewModel::clearError,
                        )
                    }
                }

                // ── Suggested Simplified Debts ───────────────────────────────
                item(key = "suggested_header") {
                    SectionHeader(title = "Suggested payments (simplified)")
                }

                if (state.suggestedDebts.isEmpty() && !state.isLoading) {
                    item(key = "suggested_empty") {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = SplitwiseTheme.colors.owedContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "All settled",
                                    tint = SplitwiseTheme.colors.owedColor,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "No pending simplified debts for this scope. You can still record a custom payment below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = state.suggestedDebts,
                        key = { "${it.groupId}_${it.fromUserId}_${it.toUserId}_${it.currency}" },
                    ) { edge ->
                        SuggestedDebtCard(
                            edge = edge,
                            fromUser = state.userById(edge.fromUserId),
                            toUser = state.userById(edge.toUserId),
                            fromName = state.displayName(edge.fromUserId),
                            toName = state.displayName(edge.toUserId),
                            groupLabel = if (edge.groupId != null) state.groupName(edge.groupId) else null,
                            selected = state.fromUserId == edge.fromUserId &&
                                state.toUserId == edge.toUserId &&
                                state.currency.equals(edge.currency, ignoreCase = true),
                            onClick = { viewModel.selectSuggestion(edge) },
                        )
                    }
                }

                // ── Manual Payment Form ──────────────────────────────────────
                item(key = "form_header") {
                    SectionHeader(title = "Record a payment")
                }

                item(key = "form") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            GroupDropdown(
                                selectedGroupId = state.selectedGroupId,
                                groups = state.groups.map { it.group.id to it.group.name },
                                onSelect = viewModel::selectGroup,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    UserDropdown(
                                        label = "Who paid",
                                        selectedUserId = state.fromUserId,
                                        users = state.allUsers,
                                        currentUserId = state.currentUser?.id,
                                        onSelect = viewModel::selectFromUser,
                                    )
                                    UserDropdown(
                                        label = "Paid to",
                                        selectedUserId = state.toUserId,
                                        users = state.allUsers,
                                        currentUserId = state.currentUser?.id,
                                        onSelect = viewModel::selectToUser,
                                    )
                                }
                                IconButton(
                                    onClick = viewModel::swapPayers,
                                    modifier = Modifier.semantics {
                                        contentDescription = "Swap payer and payee"
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SwapVert,
                                        contentDescription = "Swap payer and payee",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            val matchingEdge = state.matchingSuggestion()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = state.amountInput,
                                    onValueChange = viewModel::updateAmount,
                                    label = { Text("Amount (partial or full)") },
                                    prefix = {
                                        Text(MoneyFormatter.currencySymbol(state.currency))
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                if (matchingEdge != null) {
                                    AssistChip(
                                        onClick = viewModel::fillFullSuggestedAmount,
                                        label = {
                                            Text(
                                                "Full ${
                                                    MoneyFormatter.format(
                                                        matchingEdge.amountMinor,
                                                        matchingEdge.currency,
                                                    )
                                                }",
                                            )
                                        },
                                    )
                                }
                            }

                            val currencyCodes = remember(state.currencies) {
                                if (state.currencies.isNotEmpty()) {
                                    state.currencies.map { it.code }
                                } else {
                                    MoneyFormatter.commonCurrencies
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(currencyCodes, key = { it }) { code ->
                                    CurrencyChip(
                                        currencyCode = code,
                                        selected = state.currency.equals(code, ignoreCase = true),
                                        onClick = { viewModel.selectCurrency(code) },
                                    )
                                }
                            }

                            Text(
                                text = "Payment method",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                PaymentMethod.entries.forEach { method ->
                                    FilterChip(
                                        selected = state.paymentMethod == method,
                                        onClick = { viewModel.selectPaymentMethod(method) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = paymentMethodIcon(method),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                        label = { Text(paymentMethodLabel(method)) },
                                    )
                                }
                            }

                            if (state.paymentMethod == PaymentMethod.UPI ||
                                !state.userById(state.toUserId)?.upiId.isNullOrBlank()
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = "UPI Instant Pay",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        OutlinedTextField(
                                            value = state.upiIdOverride,
                                            onValueChange = viewModel::updateUpiId,
                                            label = { Text("Payee UPI ID") },
                                            placeholder = { Text("example@upi") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Button(
                                                onClick = { viewModel.buildUpiLink(shareAfter = false) },
                                                enabled = !state.isBuildingUpi,
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.QrCode2,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Pay via UPI")
                                            }
                                            OutlinedButton(
                                                onClick = { viewModel.buildUpiLink(shareAfter = true) },
                                                enabled = !state.isBuildingUpi,
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Share,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Share link")
                                            }
                                        }
                                        if (!state.upiUriPreview.isNullOrBlank()) {
                                            Text(
                                                text = state.upiUriPreview.orEmpty(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            } else if (state.paymentMethod == PaymentMethod.VENMO) {
                                OutlinedButton(
                                    onClick = {
                                        val amountMinor = MoneyFormatter.parseToMinorUnits(
                                            state.amountInput,
                                            state.currency,
                                        )
                                        if (amountMinor == null || amountMinor <= 0L) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Enter a valid positive amount first.")
                                            }
                                        } else {
                                            container.paymentIntentHelper.launchVenmoPayment(
                                                amountMinor = amountMinor,
                                                currency = state.currency,
                                                note = state.note.trim().ifBlank { "Splitwiser settlement" },
                                            ).onFailure { err ->
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        err.message ?: "Venmo is not installed.",
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PhoneAndroid,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Open Venmo")
                                }
                            }

                            DatePickerField(
                                dateIso = state.date,
                                onDateSelected = viewModel::updateDate,
                                label = "Payment date",
                            )

                            OutlinedTextField(
                                value = state.note,
                                onValueChange = viewModel::updateNote,
                                label = { Text("Note (optional)") },
                                placeholder = { Text("Reference ID or memo") },
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 2,
                            )

                            Button(
                                onClick = viewModel::submitSettlement,
                                enabled = !state.isSubmitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                            ) {
                                Text("Record settlement")
                            }
                        }
                    }
                }

                // ── Recent Settlements ───────────────────────────────────────
                item(key = "recent_header") {
                    SectionHeader(title = "Recent settlements")
                }

                if (state.recentSettlements.isEmpty() && !state.isLoading) {
                    item(key = "recent_empty") {
                        EmptyStateView(
                            icon = Icons.Default.Payments,
                            title = "No settlements recorded yet",
                            subtitle = "Payments you record appear here for easy tracking.",
                        )
                    }
                } else {
                    items(
                        items = state.recentSettlements.take(15),
                        key = { it.id },
                    ) { settlement ->
                        RecentSettlementCard(
                            settlement = settlement,
                            fromName = state.displayName(settlement.fromUserId),
                            toName = state.displayName(settlement.toUserId),
                            groupLabel = if (settlement.groupId != null) state.groupName(settlement.groupId) else "Non-group",
                            onDeleteClick = { settlementToDelete = settlement },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }

            if (state.isLoading || state.isSubmitting) {
                LoadingOverlay(
                    message = if (state.isSubmitting) "Saving settlement…" else "Loading balances…",
                )
            }
        }
    }

    settlementToDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Delete settlement?",
            message = "Remove the ${MoneyFormatter.format(target.amountMinor, target.currency)} payment from ${
                state.displayName(target.fromUserId)
            } to ${state.displayName(target.toUserId)}? Balances will recalculate.",
            onConfirm = {
                viewModel.deleteSettlement(target.id)
                settlementToDelete = null
            },
            onDismiss = { settlementToDelete = null },
        )
    }
}

@Composable
private fun SuggestedDebtCard(
    edge: DebtEdge,
    fromUser: User?,
    toUser: User?,
    fromName: String,
    toName: String,
    groupLabel: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val formatted = MoneyFormatter.format(edge.amountMinor, edge.currency)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "$fromName owes $toName $formatted. Tap to fill settlement."
            },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(name = fromUser?.name ?: fromName, colorHex = fromUser?.avatarColor, size = 36.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(6.dp))
            AvatarCircle(name = toUser?.name ?: toName, colorHex = toUser?.avatarColor, size = 36.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName → $toName",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = groupLabel ?: "Tap to prefill",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = formatted,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = SplitwiseTheme.colors.brandCoral,
            )
        }
    }
}

@Composable
private fun RecentSettlementCard(
    settlement: Settlement,
    fromName: String,
    toName: String,
    groupLabel: String,
    onDeleteClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = paymentMethodIcon(settlement.paymentMethod),
                contentDescription = paymentMethodLabel(settlement.paymentMethod),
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
                    text = "${settlement.date} · ${paymentMethodLabel(settlement.paymentMethod)} · $groupLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (settlement.note.isNotBlank()) {
                    Text(
                        text = settlement.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = MoneyFormatter.format(settlement.amountMinor, settlement.currency),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = SplitwiseTheme.colors.owedColor,
            )
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete settlement",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupDropdown(
    selectedGroupId: String?,
    groups: List<Pair<String, String>>,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = groups.firstOrNull { it.first == selectedGroupId }?.second ?: "Non-group (Personal)"

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text("Group") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("Non-group (Personal)") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            groups.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UserDropdown(
    label: String,
    selectedUserId: String,
    users: List<User>,
    currentUserId: String?,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedUser = users.firstOrNull { it.id == selectedUserId }
    val selectedLabel = when {
        selectedUser == null -> "Select person"
        selectedUser.isCurrentUser || selectedUser.id == currentUserId -> "${selectedUser.name} (You)"
        else -> selectedUser.name
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            users.forEach { user ->
                val text = if (user.isCurrentUser || user.id == currentUserId) {
                    "${user.name} (You)"
                } else {
                    user.name
                }
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(user.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

internal fun paymentMethodLabel(method: PaymentMethod): String = when (method) {
    PaymentMethod.CASH -> "Cash"
    PaymentMethod.UPI -> "UPI"
    PaymentMethod.VENMO -> "Venmo"
    PaymentMethod.PAYPAL -> "PayPal"
    PaymentMethod.BANK_TRANSFER -> "Bank transfer"
    PaymentMethod.CARD -> "Card"
    PaymentMethod.OTHER -> "Other"
}

internal fun paymentMethodIcon(method: PaymentMethod): ImageVector = when (method) {
    PaymentMethod.CASH -> Icons.Default.Payments
    PaymentMethod.UPI -> Icons.Default.QrCode2
    PaymentMethod.VENMO -> Icons.Default.PhoneAndroid
    PaymentMethod.PAYPAL -> Icons.Default.AccountBalanceWallet
    PaymentMethod.BANK_TRANSFER -> Icons.Default.AccountBalance
    PaymentMethod.CARD -> Icons.Default.CreditCard
    PaymentMethod.OTHER -> Icons.Default.Payments
}
