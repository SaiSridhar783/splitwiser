package com.splitwiseclone.ui.settle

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AmountField
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BalancesColumn
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipFlow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.QrCodeView
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.expenses.SettlementRow
import kotlinx.coroutines.launch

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
    onDataChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: SettleUpViewModel = viewModel(factory = SettleUpViewModel.factory(container.engine))
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var settlementToDelete by remember { mutableStateOf<Settlement?>(null) }
    val usersById = remember(state.allUsers) { state.allUsers.associateBy { it.id } }

    LaunchedEffect(Unit) {
        vm.initialize(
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
        vm.clearInfo()
    }

    LaunchedEffect(state.pendingUpiUri) {
        val uri = state.pendingUpiUri ?: return@LaunchedEffect
        vm.consumePendingUpiUri()
        container.paymentIntentHelper.openPaymentUri(uri).onFailure {
            scope.launch { snackbarHostState.showSnackbar("No UPI app found on this phone. Share the link instead.") }
        }
    }

    LaunchedEffect(state.pendingShareText) {
        val text = state.pendingShareText ?: return@LaunchedEffect
        vm.consumePendingShareText()
        container.exportShareHelper.shareText(text = text, title = "Share UPI payment link")
    }

    LaunchedEffect(state.settledSuccess) {
        if (state.settledSuccess) {
            vm.consumeSettledSuccess()
            onDataChanged()
            onNavigateBack()
        }
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = { AppTopBar(title = "Settle up", onBack = onNavigateBack) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            ) {
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(message, Modifier.padding(bottom = 12.dp), onDismiss = vm::clearError)
                    }
                }
                if (state.currentUser == null) return@LazyColumn

                val friend = state.friend
                if (friend != null && friend.balancesByCurrency.any { it.amountMinor != 0L }) {
                    item(key = "all_at_once") {
                        SettleEverythingCard(
                            friend = friend,
                            places = state.suggestedDebts.size,
                            method = state.paymentMethod,
                            onMethodChange = vm::selectPaymentMethod,
                            onSettle = vm::settleFriendInFull,
                            enabled = !state.isSubmitting,
                        )
                    }
                }

                if (state.suggestedDebts.isNotEmpty()) {
                    item(key = "suggested_header") {
                        SectionHeader(if (friend != null) "Or one at a time" else "Payments to make")
                    }
                    cardItems(
                        items = state.suggestedDebts,
                        key = { "${it.groupId}_${it.fromUserId}_${it.toUserId}_${it.currency}" },
                    ) { edge ->
                        val from = state.displayName(edge.fromUserId)
                        val to = state.displayName(edge.toUserId).let { if (it == "You") "you" else it }
                        val chosen = state.fromUserId == edge.fromUserId && state.toUserId == edge.toUserId &&
                            state.currency.equals(edge.currency, ignoreCase = true) &&
                            state.selectedGroupId == edge.groupId
                        ListRow(
                            title = "$from ${if (from == "You") "pay" else "pays"} $to",
                            subtitle = listOfNotNull(
                                MoneyFormatter.format(edge.amountMinor, edge.currency),
                                if (friend != null) state.groupName(edge.groupId) else null,
                            ).joinToString(" · "),
                            onClick = { vm.selectSuggestion(edge) },
                            leading = {
                                val payer = state.userById(edge.fromUserId)
                                AvatarCircle(payer?.name.orEmpty(), payer?.avatarColor)
                            },
                            trailing = {
                                if (chosen) Icon(Icons.Default.Check, contentDescription = "Filled in below")
                            },
                        )
                    }
                }

                item(key = "form_header") { SectionHeader("Record a payment") }
                item(key = "form") {
                    PaymentForm(
                        state = state,
                        vm = vm,
                        onOpenVenmo = { amountMinor ->
                            container.paymentIntentHelper.launchVenmoPayment(
                                amountMinor = amountMinor,
                                currency = state.currency,
                                note = state.note.trim().ifBlank { "Splitwiser settlement" },
                            ).onFailure {
                                scope.launch { snackbarHostState.showSnackbar("Venmo is not installed on this phone.") }
                            }
                        },
                    )
                }

                val recent = state.recentSettlements.take(10)
                if (recent.isNotEmpty()) {
                    item(key = "recent_header") { SectionHeader("Recent payments") }
                    cardItems(recent, key = { it.id }) { settlement ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                SettlementRow(settlement, state.currentUser?.id, usersById)
                            }
                            IconButton(onClick = { settlementToDelete = settlement }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove this payment")
                            }
                        }
                    }
                }
            }
            if (state.isLoading || state.isSubmitting) BusyIndicator(blocking = state.isSubmitting)
        }
    }

    state.qrCode?.let { code ->
        val payee = state.userById(state.toUserId)?.name.orEmpty()
        val amount = MoneyFormatter.parseToMinorUnits(state.amountInput, state.currency)
            ?.let { MoneyFormatter.format(it, state.currency) }.orEmpty()
        AlertDialog(
            onDismissRequest = vm::closeQr,
            title = { Text("Scan to pay $amount") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    QrCodeView(
                        code = code,
                        description = "UPI payment code for $amount to $payee",
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Works with any UPI app. Pays $payee at ${state.upiIdOverride.trim()}. " +
                            "Come back and record the payment once it goes through.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            },
            confirmButton = { TextButton(onClick = vm::closeQr) { Text("Done") } },
        )
    }

    settlementToDelete?.let { target ->
        ConfirmDeleteDialog(
            title = "Remove this payment?",
            message = "The ${MoneyFormatter.format(target.amountMinor, target.currency)} payment will no longer " +
                "count, and balances will go back to what they were.",
            confirmLabel = "Remove payment",
            dismissLabel = "Keep it",
            onConfirm = {
                vm.deleteSettlement(target.id, onDataChanged)
                settlementToDelete = null
            },
            onDismiss = { settlementToDelete = null },
        )
    }
}

/** The usual case: you are square with this person now, whatever groups it came from. */
@Composable
private fun SettleEverythingCard(
    friend: FriendSummary,
    places: Int,
    method: PaymentMethod,
    onMethodChange: (PaymentMethod) -> Unit,
    onSettle: () -> Unit,
    enabled: Boolean,
) {
    val firstName = friend.user.name.substringBefore(' ')
    ListCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BalancesColumn(
                    balances = friend.balancesByCurrency,
                    fallbackCurrency = friend.displayCurrency,
                    labelPositive = "$firstName owes you",
                    labelNegative = "you owe $firstName",
                    amountStyle = MaterialTheme.typography.headlineLarge,
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier.weight(1f),
                )
                AvatarCircle(friend.user.name, friend.user.avatarColor, size = 52.dp)
            }
            Spacer(Modifier.height(16.dp))
            MethodChips(method, onMethodChange)
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                text = "Settle everything",
                icon = Icons.Default.Check,
                onClick = onSettle,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
            if (places > 1) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Records $places payments, one for each group and currency, so every balance clears.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PaymentForm(
    state: SettleUpUiState,
    vm: SettleUpViewModel,
    onOpenVenmo: (Long) -> Unit,
) {
    ListCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonPicker("From", state.fromUserId, state, vm::selectFromUser, Modifier.weight(1f))
                IconButton(onClick = vm::swapPayers) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Swap who paid and who received")
                }
                PersonPicker("To", state.toUserId, state, vm::selectToUser, Modifier.weight(1f))
            }

            AmountField(
                amount = state.amountInput,
                onAmountChange = vm::updateAmount,
                currency = state.currency,
                onCurrencyChange = vm::selectCurrency,
                currencies = state.currencies,
            )
            val full = state.matchingSuggestion()
            val typed = MoneyFormatter.parseToMinorUnits(state.amountInput, state.currency)
            if (full != null && typed != full.amountMinor) {
                TextButton(
                    onClick = vm::fillFullSuggestedAmount,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) { Text("Use the full ${MoneyFormatter.format(full.amountMinor, full.currency)}") }
            }

            MethodChips(state.paymentMethod, vm::selectPaymentMethod)

            // UPI only moves rupees.
            if (state.paymentMethod == PaymentMethod.UPI && state.currency == "INR") {
                UpiTools(state, vm)
            } else if (state.paymentMethod == PaymentMethod.VENMO && typed != null && typed > 0L) {
                SecondaryButton(
                    text = "Open Venmo",
                    icon = Icons.Default.PhoneAndroid,
                    onClick = { onOpenVenmo(typed) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            GroupPicker(state, vm::selectGroup)
            DatePickerField(
                dateIso = state.date,
                onDateSelected = vm::updateDate,
                label = "Date",
                modifier = Modifier.fillMaxWidth(),
            )
            AppTextField(
                value = state.note,
                onValueChange = vm::updateNote,
                label = "Note (optional)",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            PrimaryButton(
                text = "Record payment",
                onClick = vm::submitSettlement,
                enabled = !state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun UpiTools(state: SettleUpUiState, vm: SettleUpViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppTextField(
            value = state.upiIdOverride,
            onValueChange = vm::updateUpiId,
            label = "Pay to UPI ID",
            placeholder = "name@bank",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // You can only pay from this phone when you are the one paying.
            if (state.fromUserId == state.currentUser?.id) {
                SecondaryButton(
                    text = "Pay",
                    icon = Icons.Default.PhoneAndroid,
                    onClick = { vm.buildUpiLink(shareAfter = false) },
                    enabled = !state.isBuildingUpi,
                    modifier = Modifier.weight(1f),
                )
            }
            SecondaryButton(
                text = "QR code",
                icon = Icons.Default.QrCode2,
                onClick = vm::showUpiQr,
                enabled = !state.isBuildingUpi,
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Link",
                icon = Icons.Default.Share,
                onClick = { vm.buildUpiLink(shareAfter = true) },
                enabled = !state.isBuildingUpi,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MethodChips(selected: PaymentMethod, onSelect: (PaymentMethod) -> Unit) {
    ChipFlow {
        PaymentMethod.entries.forEach { method ->
            ChoiceChip(
                label = paymentMethodLabel(method),
                icon = paymentMethodIcon(method),
                selected = selected == method,
                onClick = { onSelect(method) },
            )
        }
    }
}

@Composable
private fun PersonPicker(
    label: String,
    selectedId: String,
    state: SettleUpUiState,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val user: User? = state.userById(selectedId)
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            AvatarCircle(user?.name ?: "?", user?.avatarColor, size = 48.dp)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (user == null) "Choose" else state.displayName(selectedId).substringBefore(' '),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.allUsers.forEach { person ->
                DropdownMenuItem(
                    text = { Text(state.displayName(person.id)) },
                    leadingIcon = { AvatarCircle(person.name, person.avatarColor, size = 28.dp) },
                    onClick = {
                        onSelect(person.id)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupPicker(state: SettleUpUiState, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppTextField(
            value = state.groupName(state.selectedGroupId),
            onValueChange = {},
            readOnly = true,
            label = "Counts towards",
            trailingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClickLabel = "Choose which group this counts towards", role = Role.DropdownList) {
                    open = true
                },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf(null) + state.groups.map { it.group.id }).forEach { id ->
                DropdownMenuItem(
                    text = { Text(state.groupName(id)) },
                    onClick = {
                        onSelect(id)
                        open = false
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

private fun paymentMethodIcon(method: PaymentMethod): ImageVector = when (method) {
    PaymentMethod.CASH -> Icons.Default.Payments
    PaymentMethod.UPI -> Icons.Default.QrCode2
    PaymentMethod.VENMO -> Icons.Default.PhoneAndroid
    PaymentMethod.PAYPAL -> Icons.Default.AccountBalanceWallet
    PaymentMethod.BANK_TRANSFER -> Icons.Default.AccountBalance
    PaymentMethod.CARD -> Icons.Default.CreditCard
    PaymentMethod.OTHER -> Icons.Default.MoreHoriz
}
