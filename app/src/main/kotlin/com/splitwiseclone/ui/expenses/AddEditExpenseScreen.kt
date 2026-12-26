package com.splitwiseclone.ui.expenses

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ItemizedBreakdown
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.SplitPreviewResponse
import com.splitwiseclone.bridge.User
import com.splitwiseclone.platform.ReceiptStorage
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.CurrencyChip
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.categoryIcon
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.categoryTint
import com.splitwiseclone.ui.groups.splitModeLabel
import com.splitwiseclone.ui.theme.SplitwiseTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditExpenseScreen(
    container: AppContainer,
    expenseId: String? = null,
    initialGroupId: String? = null,
    initialFriendId: String? = null,
    onNavigateBack: () -> Unit,
    onSaved: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: AddEditExpenseViewModel = viewModel(
        key = "add_edit_expense_${expenseId}_${initialGroupId}_$initialFriendId",
        factory = remember(container.engine, container.receiptStorage, expenseId, initialGroupId, initialFriendId) {
            AddEditExpenseViewModel.factory(
                engine = container.engine,
                receiptStorage = container.receiptStorage,
                expenseId = expenseId,
                initialGroupId = initialGroupId,
                initialFriendId = initialFriendId,
            )
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    var pendingCameraTarget by remember { mutableStateOf<ReceiptStorage.CameraCaptureTarget?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) vm.attachGalleryReceipt(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        pendingCameraTarget?.let { target ->
            vm.attachCameraReceipt(target, success)
            pendingCameraTarget = null
        }
    }

    val usersById = remember(state.participants, state.allFriends, state.currentUser) {
        buildMap {
            state.currentUser?.let { put(it.id, it) }
            state.allFriends.forEach { put(it.id, it) }
            state.participants.forEach { put(it.id, it) }
        }
    }

    val currencyCodes = remember(state.currencies, state.currency) {
        val base = if (state.currencies.isNotEmpty()) {
            state.currencies.map { it.code }
        } else {
            MoneyFormatter.commonCurrencies
        }
        (listOf(state.currency) + base).distinct().take(12)
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        text = if (state.isEditing) "Edit expense" else "Add expense",
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    TextButton(
                        enabled = !state.isLoading && !state.isSaving,
                        onClick = { vm.save(onSaved) },
                    ) {
                        Text(
                            text = "Save",
                            fontWeight = FontWeight.Bold,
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
            if (state.isLoading) {
                LoadingOverlay(overlay = false, message = "Loading expense form...")
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    state.errorMessage?.let { msg ->
                        ErrorBanner(
                            message = msg,
                            onDismiss = vm::clearError,
                        )
                    }

                    // ── Scope (Group or Non-group) ─────────────────────────
                    SectionCard(title = "Group or friends") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = state.selectedGroupId == null,
                                onClick = { vm.selectGroup(null) },
                                label = { Text("Non-group", maxLines = 1) },
                            )
                            state.groups.filter { !it.group.isArchived }.forEach { gs ->
                                FilterChip(
                                    selected = state.selectedGroupId == gs.group.id,
                                    onClick = { vm.selectGroup(gs.group.id) },
                                    label = { Text(gs.group.name, maxLines = 1) },
                                )
                            }
                        }

                        if (state.selectedGroupId == null && state.allFriends.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Include friends",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.allFriends.forEach { friend ->
                                    val included = state.participants.any { it.id == friend.id }
                                    FilterChip(
                                        selected = included,
                                        onClick = { vm.toggleNonGroupFriend(friend) },
                                        leadingIcon = if (included) {
                                            {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        } else null,
                                        label = { Text(friend.name, maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }

                    // ── Basics: Description, Amount, Currency ─────────────
                    SectionCard(title = "Details") {
                        OutlinedTextField(
                            value = state.description,
                            onValueChange = vm::updateDescription,
                            label = { Text("Description") },
                            placeholder = { Text("e.g., Dinner at Marina, Uber ride") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        if (state.splitMode != SplitMode.ITEMIZED) {
                            OutlinedTextField(
                                value = state.amountText,
                                onValueChange = vm::updateAmountText,
                                label = { Text("Total amount (${state.currency})") },
                                prefix = {
                                    Text(MoneyFormatter.currencySymbol(state.currency))
                                },
                                placeholder = { Text("0.00") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Calculated receipt total",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = state.itemizedPreview?.let {
                                            MoneyFormatter.format(it.totalMinor, state.currency)
                                        } ?: "—",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Currency",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            currencyCodes.forEach { code ->
                                CurrencyChip(
                                    currencyCode = code,
                                    selected = state.currency.equals(code, ignoreCase = true),
                                    onClick = { vm.updateCurrency(code) },
                                )
                            }
                        }
                    }

                    // ── Category Grid (all 18 categories) ─────────────────
                    SectionCard(title = "Category") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ExpenseCategory.entries.forEach { category ->
                                val selected = state.category == category
                                val tint = categoryTint(category)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) tint.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = if (selected) BorderStroke(1.5.dp, tint) else BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
                                    modifier = Modifier.clickable { vm.updateCategory(category) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = categoryIcon(category),
                                            contentDescription = categoryLabel(category),
                                            tint = tint,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = categoryLabel(category),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            ),
                                            color = if (selected) tint else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ── Date & Notes ──────────────────────────────────────
                    SectionCard(title = "Date & notes") {
                        DatePickerField(
                            dateIso = state.date,
                            onDateSelected = vm::updateDate,
                            label = if (state.isRecurring) "Start date" else "Expense date",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = state.notes,
                            onValueChange = vm::updateNotes,
                            label = { Text("Notes (optional)") },
                            placeholder = { Text("Add a memo, reservation details, etc.") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // ── Paid by (Single or Multiple payers) ───────────────
                    SectionCard(title = "Paid by") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Multiple payers",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = state.isMultiPayer,
                                onCheckedChange = vm::toggleMultiPayer,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        if (!state.isMultiPayer) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                state.participants.forEach { user ->
                                    val label = if (user.id == state.currentUser?.id) "You" else user.name
                                    FilterChip(
                                        selected = state.singlePayerId == user.id,
                                        onClick = { vm.selectSinglePayer(user.id) },
                                        label = { Text(label, maxLines = 1) },
                                    )
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.participants.forEach { user ->
                                    val label = if (user.id == state.currentUser?.id) "${user.name} (You)" else user.name
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AvatarCircle(name = user.name, colorHex = user.avatarColor, size = 34.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OutlinedTextField(
                                            value = state.payerAmountTexts[user.id].orEmpty(),
                                            onValueChange = { vm.updatePayerAmount(user.id, it) },
                                            placeholder = { Text("0.00") },
                                            prefix = { Text(MoneyFormatter.currencySymbol(state.currency)) },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(140.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ── Split Method & Editor ─────────────────────────────
                    SectionCard(title = "Split method") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SplitMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.splitMode == mode,
                                    onClick = { vm.selectSplitMode(mode) },
                                    label = { Text(splitModeLabel(mode), maxLines = 1) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))

                        when (state.splitMode) {
                            SplitMode.EQUAL -> EqualSplitEditor(
                                participants = state.participants,
                                currentUserId = state.currentUser?.id,
                                selectedIds = state.equalParticipantIds,
                                onToggle = vm::toggleEqualParticipant,
                            )
                            SplitMode.EXACT -> AmountPerParticipantEditor(
                                participants = state.participants,
                                currentUserId = state.currentUser?.id,
                                values = state.exactAmountTexts,
                                currency = state.currency,
                                hint = "Enter exact amounts summing to the total.",
                                allowSigned = false,
                                onChange = vm::updateExactAmount,
                            )
                            SplitMode.PERCENT -> PercentSplitEditor(
                                participants = state.participants,
                                currentUserId = state.currentUser?.id,
                                values = state.percentTexts,
                                onChange = vm::updatePercentText,
                            )
                            SplitMode.SHARES -> SharesSplitEditor(
                                participants = state.participants,
                                currentUserId = state.currentUser?.id,
                                values = state.shareWeightTexts,
                                onChange = vm::updateShareWeight,
                                onStep = vm::stepShareWeight,
                            )
                            SplitMode.ADJUSTMENT -> AmountPerParticipantEditor(
                                participants = state.participants,
                                currentUserId = state.currentUser?.id,
                                values = state.adjustmentTexts,
                                currency = state.currency,
                                hint = "Signed adjustments (+ or -) added on top of an equal base split.",
                                allowSigned = true,
                                onChange = vm::updateAdjustmentText,
                            )
                            SplitMode.ITEMIZED -> ItemizedReceiptEditor(
                                state = state,
                                onAddLine = vm::addItemizedLine,
                                onRemoveLine = vm::removeItemizedLine,
                                onLineName = vm::updateItemizedLineName,
                                onLineQty = vm::updateItemizedLineQuantity,
                                onLineAmount = vm::updateItemizedLineAmount,
                                onToggleParticipant = vm::toggleItemizedLineParticipant,
                                onAssignAll = vm::assignAllToItemizedLine,
                                onTaxChange = vm::updateItemizedTax,
                                onTipChange = vm::updateItemizedTip,
                                onDiscountChange = vm::updateItemizedDiscount,
                            )
                        }
                    }

                    // ── Live Engine Preview ───────────────────────────────
                    SplitPreviewCard(
                        currency = state.currency,
                        isLoading = state.isPreviewLoading,
                        splitPreview = state.splitPreview,
                        itemizedPreview = state.itemizedPreview,
                        previewError = state.previewError,
                        usersById = usersById,
                        currentUserId = state.currentUser?.id,
                    )

                    // ── Receipt Image Attachment ──────────────────────────
                    SectionCard(title = "Receipt photo") {
                        val receiptUri = state.receiptUri
                        if (receiptUri != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .border(1.dp, SplitwiseTheme.colors.cardBorder, MaterialTheme.shapes.small),
                            ) {
                                AsyncImage(
                                    model = container.receiptStorage.resolveLocalFile(receiptUri) ?: receiptUri,
                                    contentDescription = "Attached receipt preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                IconButton(
                                    onClick = vm::removeReceipt,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .background(
                                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                            RoundedCornerShape(50),
                                        ),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove receipt",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val target = container.receiptStorage.createCameraCaptureTarget()
                                        pendingCameraTarget = target
                                        cameraLauncher.launch(target.contentUri)
                                    }.onFailure { err ->
                                        pendingCameraTarget = null
                                        vm.showError(err.message ?: "No camera app available on this device.")
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Camera")
                            }
                            OutlinedButton(
                                onClick = {
                                    galleryLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Gallery")
                            }
                        }
                    }

                    // ── Recurring Schedule (Create Mode) ──────────────────
                    if (!state.isEditing) {
                        SectionCard(title = "Recurring schedule") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Repeat,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Repeat this expense",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                Switch(
                                    checked = state.isRecurring,
                                    onCheckedChange = vm::toggleRecurring,
                                )
                            }

                            if (state.isRecurring) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RecurrenceFrequency.entries.forEach { freq ->
                                        FilterChip(
                                            selected = state.recurrenceFrequency == freq,
                                            onClick = { vm.updateRecurrenceFrequency(freq) },
                                            label = { Text(frequencyLabel(freq), maxLines = 1) },
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Set end date",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Switch(
                                        checked = state.hasEndDate,
                                        onCheckedChange = vm::toggleHasEndDate,
                                    )
                                }
                                if (state.hasEndDate) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    DatePickerField(
                                        dateIso = state.recurrenceEndDate,
                                        onDateSelected = vm::updateRecurrenceEndDate,
                                        label = "End date",
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (state.receiptUri != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Note: receipts are not stored on recurring templates.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SplitwiseTheme.colors.warningColor,
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { vm.save(onSaved) },
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(
                            text = when {
                                state.isEditing -> "Save changes"
                                state.isRecurring -> "Save recurring rule"
                                else -> "Save expense"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            if (state.isSaving) {
                LoadingOverlay(overlay = true, message = "Saving...")
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun EqualSplitEditor(
    participants: List<User>,
    currentUserId: String?,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Select everyone splitting this equally (exact remainder handled by engine).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        participants.forEach { user ->
            val checked = user.id in selectedIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(user.id) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = { onToggle(user.id) })
                AvatarCircle(name = user.name, colorHex = user.avatarColor, size = 32.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (user.id == currentUserId) "${user.name} (You)" else user.name,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun AmountPerParticipantEditor(
    participants: List<User>,
    currentUserId: String?,
    values: Map<String, String>,
    currency: String,
    hint: String,
    allowSigned: Boolean = false,
    onChange: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        participants.forEach { user ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AvatarCircle(name = user.name, colorHex = user.avatarColor, size = 32.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (user.id == currentUserId) "${user.name} (You)" else user.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = values[user.id].orEmpty(),
                    onValueChange = { onChange(user.id, it) },
                    placeholder = { Text("0.00") },
                    prefix = { Text(MoneyFormatter.currencySymbol(currency)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (allowSigned) KeyboardType.Text else KeyboardType.Decimal,
                    ),
                    modifier = Modifier.width(140.dp),
                )
            }
        }
    }
}

@Composable
private fun PercentSplitEditor(
    participants: List<User>,
    currentUserId: String?,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Enter percentages totaling exactly 100.00%.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        participants.forEach { user ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AvatarCircle(name = user.name, colorHex = user.avatarColor, size = 32.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (user.id == currentUserId) "${user.name} (You)" else user.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = values[user.id].orEmpty(),
                    onValueChange = { onChange(user.id, it) },
                    placeholder = { Text("0") },
                    suffix = { Text("%") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(120.dp),
                )
            }
        }
    }
}

@Composable
private fun SharesSplitEditor(
    participants: List<User>,
    currentUserId: String?,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    onStep: (String, Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Assign proportional share weights (e.g., 2 shares vs 1 share).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        participants.forEach { user ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AvatarCircle(name = user.name, colorHex = user.avatarColor, size = 32.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (user.id == currentUserId) "${user.name} (You)" else user.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onStep(user.id, -1L) }) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease shares for ${user.name}")
                }
                OutlinedTextField(
                    value = values[user.id].orEmpty(),
                    onValueChange = { onChange(user.id, it) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(68.dp),
                )
                IconButton(onClick = { onStep(user.id, 1L) }) {
                    Icon(Icons.Default.Add, contentDescription = "Increase shares for ${user.name}")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemizedReceiptEditor(
    state: AddEditExpenseUiState,
    onAddLine: () -> Unit,
    onRemoveLine: (String) -> Unit,
    onLineName: (String, String) -> Unit,
    onLineQty: (String, String) -> Unit,
    onLineAmount: (String, String) -> Unit,
    onToggleParticipant: (String, String) -> Unit,
    onAssignAll: (String) -> Unit,
    onTaxChange: (String) -> Unit,
    onTipChange: (String) -> Unit,
    onDiscountChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Add receipt line items, assign who shared each item, and let the engine prorate tax, tip, and discount to the exact penny.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        state.itemizedLines.forEachIndexed { idx, line ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Item ${idx + 1}",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onAssignAll(line.localId) }) {
                            Text("All")
                        }
                        if (state.itemizedLines.size > 1) {
                            IconButton(onClick = { onRemoveLine(line.localId) }) {
                                Icon(
                                    Icons.Default.DeleteOutline,
                                    contentDescription = "Remove item ${idx + 1}",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = line.name,
                        onValueChange = { onLineName(line.localId, it) },
                        label = { Text("Item name") },
                        placeholder = { Text("e.g., Wood-fired pizza") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = line.quantityText,
                            onValueChange = { onLineQty(line.localId, it) },
                            label = { Text("Qty") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(84.dp),
                        )
                        OutlinedTextField(
                            value = line.amountText,
                            onValueChange = { onLineAmount(line.localId, it) },
                            label = { Text("Line total (${state.currency})") },
                            prefix = { Text(MoneyFormatter.currencySymbol(state.currency)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        state.participants.forEach { user ->
                            val assigned = user.id in line.assignedUserIds
                            val label = if (user.id == state.currentUser?.id) "You" else user.name
                            FilterChip(
                                selected = assigned,
                                onClick = { onToggleParticipant(line.localId, user.id) },
                                label = { Text(label, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onAddLine,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add line item")
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.itemizedTaxText,
                onValueChange = onTaxChange,
                label = { Text("Tax") },
                placeholder = { Text("0.00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.itemizedTipText,
                onValueChange = onTipChange,
                label = { Text("Tip") },
                placeholder = { Text("0.00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.itemizedDiscountText,
                onValueChange = onDiscountChange,
                label = { Text("Discount") },
                placeholder = { Text("0.00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SplitPreviewCard(
    currency: String,
    isLoading: Boolean,
    splitPreview: SplitPreviewResponse?,
    itemizedPreview: ItemizedBreakdown?,
    previewError: String?,
    usersById: Map<String, User>,
    currentUserId: String?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, SplitwiseTheme.colors.cardBorder),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Live split preview",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }

            when {
                !previewError.isNullOrBlank() -> {
                    Text(
                        text = previewError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                splitPreview == null && itemizedPreview == null -> {
                    Text(
                        text = "Enter an amount and split details to preview exact shares.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    itemizedPreview?.let { bd ->
                        Text(
                            text = "Subtotal ${MoneyFormatter.format(bd.subtotalMinor, currency)} · " +
                                "Tax ${MoneyFormatter.format(bd.taxMinor, currency)} · " +
                                "Tip ${MoneyFormatter.format(bd.tipMinor, currency)} · " +
                                "Discount -${MoneyFormatter.format(bd.discountMinor, currency)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    splitPreview?.shares?.forEach { share ->
                        val name = if (share.userId == currentUserId) {
                            "You"
                        } else {
                            usersById[share.userId]?.name ?: share.userId
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = MoneyFormatter.format(share.owedMinor, currency),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun frequencyLabel(freq: RecurrenceFrequency): String = when (freq) {
    RecurrenceFrequency.DAILY -> "Daily"
    RecurrenceFrequency.WEEKLY -> "Weekly"
    RecurrenceFrequency.BIWEEKLY -> "Biweekly"
    RecurrenceFrequency.MONTHLY -> "Monthly"
    RecurrenceFrequency.YEARLY -> "Yearly"
}
