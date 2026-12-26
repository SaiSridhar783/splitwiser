package com.splitwiseclone.ui.expenses

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExpenseShare
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.User
import com.splitwiseclone.platform.ReceiptStorage
import com.splitwiseclone.ui.components.AddPersonField
import com.splitwiseclone.ui.components.AmountField
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipFlow
import com.splitwiseclone.ui.components.ChipRow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.DateDialog
import com.splitwiseclone.ui.components.DatePickerField
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SplitBar
import com.splitwiseclone.ui.components.SplitPart
import com.splitwiseclone.ui.components.categoryIcon
import com.splitwiseclone.ui.components.categoryLabel
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.components.personColor
import com.splitwiseclone.ui.groups.splitModeLabel
import com.splitwiseclone.ui.plan.frequencyLabel
import com.splitwiseclone.ui.theme.tabular

/** The one part of the form that is open; the rest show their answer on a single line. */
private enum class Section { WITH, PAYER, SPLIT, CATEGORY, REPEAT, NOTES, RECEIPT }

@Composable
fun AddEditExpenseScreen(
    container: AppContainer,
    expenseId: String? = null,
    initialGroupId: String? = null,
    initialFriendId: String? = null,
    duplicateOf: String? = null,
    quickText: String? = null,
    startRecurring: Boolean = false,
    onNavigateBack: () -> Unit,
    onSaved: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: AddEditExpenseViewModel = viewModel(
        factory = remember(container.engine) {
            AddEditExpenseViewModel.factory(
                engine = container.engine,
                receiptStorage = container.receiptStorage,
                expenseId = expenseId,
                initialGroupId = initialGroupId,
                initialFriendId = initialFriendId,
                duplicateOf = duplicateOf,
                quickText = quickText,
                startRecurring = startRecurring,
            )
        },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    // Starting from nothing, the first question is who this is with.
    val startsBlank = listOfNotNull(expenseId, initialGroupId, initialFriendId, duplicateOf, quickText).isEmpty()
    var open by rememberSaveable { mutableStateOf(if (startsBlank) Section.WITH else null) }
    val toggle = { section: Section -> open = if (open == section) null else section }
    var pickingDate by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            AppTopBar(
                title = when {
                    state.isEditing -> "Edit expense"
                    state.isRecurring -> "New recurring bill"
                    else -> "New expense"
                },
                onBack = onNavigateBack,
                backIcon = Icons.Default.Close,
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                PrimaryButton(
                    text = when {
                        state.isEditing -> "Save changes"
                        state.isRecurring -> "Save recurring bill"
                        else -> "Save expense"
                    },
                    onClick = { vm.save(onSaved) },
                    enabled = !state.isLoading && !state.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .height(54.dp),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (!state.isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    state.errorMessage?.let { ErrorBanner(it, onDismiss = vm::clearError) }
                    state.notice?.let { NoticeBanner(it, onDismiss = vm::clearNotice) }

                    val byItem = state.splitMode == SplitMode.ITEMIZED
                    AmountField(
                        amount = if (byItem) {
                            state.itemizedPreview?.let {
                                MoneyFormatter.toPlainDecimal(it.totalMinor, state.currency)
                            }.orEmpty()
                        } else {
                            state.amountText
                        },
                        onAmountChange = vm::updateAmountText,
                        currency = state.currency,
                        onCurrencyChange = vm::updateCurrency,
                        currencies = state.currencies,
                        readOnly = byItem,
                        caption = if (byItem) "Adds up from the items below" else null,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )

                    AppTextField(
                        value = state.description,
                        onValueChange = vm::updateDescription,
                        placeholder = "What was it for?",
                        onCanvas = true,
                        leadingIcon = {
                            Icon(categoryIcon(state.category), contentDescription = categoryLabel(state.category))
                        },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    ListCard {
                        FormRow("With", withSummary(state), open == Section.WITH, { toggle(Section.WITH) }) {
                            WithEditor(
                                state = state,
                                onSelectGroup = vm::selectGroup,
                                onToggleFriend = vm::toggleNonGroupFriend,
                                onAddPerson = vm::addPerson,
                            )
                        }
                        RowDivider()
                        FormRow("Paid by", payerSummary(state), open == Section.PAYER, { toggle(Section.PAYER) }) {
                            PayerEditor(state, vm)
                        }
                        RowDivider()
                        FormRow("Split", splitSummary(state), open == Section.SPLIT, { toggle(Section.SPLIT) }) {
                            SplitEditor(state, vm)
                        }
                        SplitPreview(state)
                    }

                    ListCard {
                        FormRow(
                            label = if (state.isRecurring) "First due" else "Date",
                            value = friendlyDate(state.date),
                            expanded = null,
                            onToggle = { pickingDate = true },
                        )
                        RowDivider()
                        FormRow(
                            label = "Category",
                            value = categoryLabel(state.category),
                            expanded = open == Section.CATEGORY,
                            onToggle = { toggle(Section.CATEGORY) },
                        ) {
                            CategoryEditor(state.category) {
                                vm.updateCategory(it)
                                open = null
                            }
                        }
                        if (!state.isEditing) {
                            RowDivider()
                            FormRow("Repeats", repeatSummary(state), open == Section.REPEAT, { toggle(Section.REPEAT) }) {
                                RepeatEditor(state, vm, container)
                            }
                        }
                        RowDivider()
                        FormRow(
                            label = "Notes",
                            value = state.notes.ifBlank { "None" },
                            expanded = open == Section.NOTES,
                            onToggle = { toggle(Section.NOTES) },
                        ) {
                            AppTextField(
                                value = state.notes,
                                onValueChange = vm::updateNotes,
                                placeholder = "Anything worth remembering",
                                singleLine = false,
                                minLines = 3,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (!state.isRecurring) {
                            RowDivider()
                            FormRow(
                                label = "Receipt",
                                value = if (state.receiptUri != null) "Photo added" else "None",
                                expanded = open == Section.RECEIPT,
                                onToggle = { toggle(Section.RECEIPT) },
                            ) {
                                ReceiptEditor(state.receiptUri, vm, container.receiptStorage)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (state.isLoading || state.isSaving) BusyIndicator(blocking = state.isSaving)
        }
    }

    if (pickingDate) {
        DateDialog(
            dateIso = state.date,
            onDateSelected = vm::updateDate,
            onDismiss = { pickingDate = false },
        )
    }
}

// ── One-line answers ──────────────────────────────────────────────────────────

private fun firstName(user: User?, currentUserId: String?): String = when {
    user == null -> "Someone"
    user.id == currentUserId -> "You"
    else -> user.name.substringBefore(' ')
}

private fun withSummary(state: AddEditExpenseUiState): String {
    state.selectedGroupId?.let { id ->
        return state.groups.find { it.group.id == id }?.group?.name ?: "Group"
    }
    val names = state.participants.filter { it.id != state.currentUser?.id }.map { firstName(it, null) }
    return when {
        names.isEmpty() -> "Just you"
        names.size <= 2 -> names.joinToString(" and ")
        else -> "${names.first()} and ${names.size - 1} others"
    }
}

private fun payerSummary(state: AddEditExpenseUiState): String {
    if (!state.isMultiPayer) {
        return firstName(state.participants.find { it.id == state.singlePayerId }, state.currentUser?.id)
    }
    val count = state.payerAmountTexts.values.count { it.isNotBlank() }
    return if (count == 1) "1 person" else "$count people"
}

private fun splitSummary(state: AddEditExpenseUiState): String {
    val everyone = state.equalParticipantIds.containsAll(state.participants.map { it.id })
    return if (state.splitMode == SplitMode.EQUAL && !everyone) {
        "Equally, ${state.equalParticipantIds.size} of ${state.participants.size}"
    } else {
        splitModeLabel(state.splitMode)
    }
}

private fun repeatSummary(state: AddEditExpenseUiState): String = when {
    !state.isRecurring -> "Never"
    state.hasEndDate -> "${frequencyLabel(state.recurrenceFrequency)} until ${friendlyDate(state.recurrenceEndDate)}"
    else -> frequencyLabel(state.recurrenceFrequency)
}

// ── Building blocks ───────────────────────────────────────────────────────────

/** Label, current answer, and the editor underneath when open. [expanded] is null for rows that open a dialog. */
@Composable
private fun FormRow(
    label: String,
    value: String,
    expanded: Boolean?,
    onToggle: () -> Unit,
    content: @Composable () -> Unit = {},
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics(mergeDescendants = true) {
                    if (expanded != null) stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 16.dp, end = 6.dp),
            )
            Icon(
                imageVector = if (expanded == true) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(20.dp),
            )
        }
        AnimatedVisibility(visible = expanded == true) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { content() }
        }
    }
}

@Composable
private fun NoticeBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Dismiss") }
        }
    }
}

/** What each person ends up with, updated as you type. */
@Composable
private fun SplitPreview(state: AddEditExpenseUiState) {
    val shares = state.splitPreview?.shares.orEmpty().filter { it.owedMinor > 0L }
    val error = state.previewError
    if (shares.isEmpty() && error == null) return

    val people = state.participants.associateBy { it.id }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            return@Column
        }
        SplitBar(
            parts = shares.map { SplitPart(it.userId, it.owedMinor, personColor(people[it.userId]?.avatarColor)) },
            description = shares.joinToString(prefix = "Split: ") {
                "${firstName(people[it.userId], state.currentUser?.id)} " +
                    MoneyFormatter.format(it.owedMinor, state.currency)
            },
        )
        Spacer(Modifier.height(10.dp))
        shares.forEach { ShareLine(it, people[it.userId], state) }
    }
}

@Composable
private fun ShareLine(share: ExpenseShare, user: User?, state: AddEditExpenseUiState) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarCircle(user?.name.orEmpty(), user?.avatarColor, size = 22.dp)
        Text(
            text = if (share.userId == state.currentUser?.id) "You" else user?.name ?: "Someone",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text(
            text = MoneyFormatter.format(share.owedMinor, state.currency),
            style = MaterialTheme.typography.titleSmall.tabular,
        )
    }
}

// ── Editors ───────────────────────────────────────────────────────────────────

@Composable
private fun WithEditor(
    state: AddEditExpenseUiState,
    onSelectGroup: (String?) -> Unit,
    onToggleFriend: (User) -> Unit,
    onAddPerson: (String) -> Unit,
) {
    val groups = state.groups.filter { !it.group.isArchived || it.group.id == state.selectedGroupId }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (groups.isNotEmpty()) {
            ChipRow {
                ChoiceChip("No group", state.selectedGroupId == null, onClick = { onSelectGroup(null) })
                groups.forEach { summary ->
                    ChoiceChip(
                        label = summary.group.name,
                        selected = state.selectedGroupId == summary.group.id,
                        onClick = { onSelectGroup(summary.group.id) },
                    )
                }
            }
        }
        if (state.selectedGroupId == null) {
            if (state.allFriends.isNotEmpty()) {
                ChipFlow {
                    state.allFriends.forEach { friend ->
                        ChoiceChip(
                            label = friend.name,
                            selected = state.participants.any { it.id == friend.id },
                            onClick = { onToggleFriend(friend) },
                            leading = { AvatarCircle(friend.name, friend.avatarColor, size = 22.dp) },
                        )
                    }
                }
            }
            AddPersonField(onAdd = onAddPerson)
        }
    }
}

@Composable
private fun PayerEditor(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.isMultiPayer) {
            state.participants.forEach { user ->
                PersonValueRow(user, state.currentUser?.id) {
                    MoneyField(
                        value = state.payerAmountTexts[user.id].orEmpty(),
                        onValueChange = { vm.updatePayerAmount(user.id, it) },
                        currency = state.currency,
                        description = "Paid by ${user.name}",
                    )
                }
            }
        } else {
            ChipFlow {
                state.participants.forEach { user ->
                    ChoiceChip(
                        label = firstName(user, state.currentUser?.id),
                        selected = state.singlePayerId == user.id,
                        onClick = { vm.selectSinglePayer(user.id) },
                        leading = { AvatarCircle(user.name, user.avatarColor, size = 22.dp) },
                    )
                }
            }
        }
        if (state.participants.size > 1) {
            LabelledSwitch("More than one person paid", state.isMultiPayer, vm::toggleMultiPayer)
        }
    }
}

@Composable
private fun SplitEditor(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    val me = state.currentUser?.id
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipFlow {
            SplitMode.entries.forEach { mode ->
                ChoiceChip(splitModeLabel(mode), state.splitMode == mode, onClick = { vm.selectSplitMode(mode) })
            }
        }
        when (state.splitMode) {
            SplitMode.EQUAL -> state.participants.forEach { user ->
                val included = user.id in state.equalParticipantIds
                PersonValueRow(user, me, onClick = { vm.toggleEqualParticipant(user.id) }) {
                    Checkbox(checked = included, onCheckedChange = { vm.toggleEqualParticipant(user.id) })
                }
            }
            SplitMode.EXACT -> state.participants.forEach { user ->
                PersonValueRow(user, me) {
                    MoneyField(
                        value = state.exactAmountTexts[user.id].orEmpty(),
                        onValueChange = { vm.updateExactAmount(user.id, it) },
                        currency = state.currency,
                        description = "Amount for ${user.name}",
                    )
                }
            }
            SplitMode.PERCENT -> state.participants.forEach { user ->
                PersonValueRow(user, me) {
                    AppTextField(
                        value = state.percentTexts[user.id].orEmpty(),
                        onValueChange = { vm.updatePercentText(user.id, it) },
                        placeholder = "0",
                        suffix = "%",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .width(112.dp)
                            .semantics { contentDescription = "Percentage for ${user.name}" },
                    )
                }
            }
            SplitMode.SHARES -> state.participants.forEach { user ->
                PersonValueRow(user, me) {
                    ShareStepper(
                        name = user.name,
                        value = state.shareWeightTexts[user.id].orEmpty().ifEmpty { "0" },
                        onStep = { vm.stepShareWeight(user.id, it) },
                    )
                }
            }
            SplitMode.ADJUSTMENT -> {
                Hint("Split equally, then add to or take from anyone's part. Use a minus sign for less.")
                state.participants.forEach { user ->
                    PersonValueRow(user, me) {
                        MoneyField(
                            value = state.adjustmentTexts[user.id].orEmpty(),
                            onValueChange = { vm.updateAdjustmentText(user.id, it) },
                            currency = state.currency,
                            description = "Adjustment for ${user.name}",
                            signed = true,
                        )
                    }
                }
            }
            SplitMode.ITEMIZED -> ItemsEditor(state, vm)
        }
    }
}

@Composable
private fun ItemsEditor(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    val number = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Hint("Pick who had each item. Tax, tip and discount are shared in proportion.")
        state.itemizedLines.forEachIndexed { index, line ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 2.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppTextField(
                        value = line.name,
                        onValueChange = { vm.updateItemizedLineName(line.localId, it) },
                        placeholder = "Item ${index + 1}",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.weight(1f),
                    )
                    if (state.itemizedLines.size > 1) {
                        IconButton(onClick = { vm.removeItemizedLine(line.localId) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove item ${index + 1}")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextField(
                        value = line.quantityText,
                        onValueChange = { vm.updateItemizedLineQuantity(line.localId, it) },
                        label = "Qty",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(84.dp),
                    )
                    AppTextField(
                        value = line.amountText,
                        onValueChange = { vm.updateItemizedLineAmount(line.localId, it) },
                        label = "Line total",
                        prefix = MoneyFormatter.currencySymbol(state.currency),
                        keyboardOptions = number,
                        modifier = Modifier.weight(1f),
                    )
                }
                ChipFlow {
                    state.participants.forEach { user ->
                        ChoiceChip(
                            label = firstName(user, state.currentUser?.id),
                            selected = user.id in line.assignedUserIds,
                            onClick = { vm.toggleItemizedLineParticipant(line.localId, user.id) },
                        )
                    }
                    if (line.assignedUserIds.size < state.participants.size) {
                        TextButton(onClick = { vm.assignAllToItemizedLine(line.localId) }) { Text("Everyone") }
                    }
                }
            }
        }
        SecondaryButton(
            text = "Add item",
            icon = Icons.Default.Add,
            onClick = vm::addItemizedLine,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val third = Modifier.weight(1f)
            AppTextField(state.itemizedTaxText, vm::updateItemizedTax, third, label = "Tax", keyboardOptions = number)
            AppTextField(state.itemizedTipText, vm::updateItemizedTip, third, label = "Tip", keyboardOptions = number)
            AppTextField(
                state.itemizedDiscountText,
                vm::updateItemizedDiscount,
                third,
                label = "Discount",
                keyboardOptions = number,
            )
        }
    }
}

@Composable
private fun CategoryEditor(selected: ExpenseCategory, onSelect: (ExpenseCategory) -> Unit) {
    ChipFlow {
        ExpenseCategory.entries.forEach { category ->
            ChoiceChip(
                label = categoryLabel(category),
                icon = categoryIcon(category),
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
private fun RepeatEditor(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel, container: AppContainer) {
    // Bills are added in the background, so this is the moment a notification becomes useful.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val setRecurring = { on: Boolean ->
        vm.toggleRecurring(on)
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !container.reminderScheduler.hasNotificationPermission()
        ) {
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipFlow {
            ChoiceChip("Never", !state.isRecurring, onClick = { setRecurring(false) })
            RecurrenceFrequency.entries.forEach { frequency ->
                ChoiceChip(
                    label = frequencyLabel(frequency),
                    selected = state.isRecurring && state.recurrenceFrequency == frequency,
                    onClick = {
                        if (!state.isRecurring) setRecurring(true)
                        vm.updateRecurrenceFrequency(frequency)
                    },
                )
            }
        }
        if (state.isRecurring) {
            LabelledSwitch("Stop on a date", state.hasEndDate, vm::toggleHasEndDate)
            if (state.hasEndDate) {
                DatePickerField(
                    dateIso = state.recurrenceEndDate,
                    onDateSelected = vm::updateRecurrenceEndDate,
                    label = "Last date",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.receiptUri != null) Hint("The photo you added will not be kept: recurring bills have no receipt.")
        }
    }
}

@Composable
private fun ReceiptEditor(receiptUri: String?, vm: AddEditExpenseViewModel, storage: ReceiptStorage) {
    var cameraTarget by remember { mutableStateOf<ReceiptStorage.CameraCaptureTarget?>(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.attachGalleryReceipt(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        cameraTarget?.let { vm.attachCameraReceipt(it, success) }
        cameraTarget = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (receiptUri != null) {
            Box(Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.medium)) {
                AsyncImage(
                    model = storage.resolveLocalFile(receiptUri) ?: receiptUri,
                    contentDescription = "Receipt photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                FilledTonalIconButton(
                    onClick = vm::removeReceipt,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                ) { Icon(Icons.Default.Close, contentDescription = "Remove photo") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                text = "Take photo",
                icon = Icons.Default.CameraAlt,
                onClick = {
                    runCatching {
                        val target = storage.createCameraCaptureTarget()
                        cameraTarget = target
                        camera.launch(target.contentUri)
                    }.onFailure {
                        cameraTarget = null
                        vm.showError("This device has no camera app to take the photo with.")
                    }
                },
                modifier = Modifier.weight(1f),
            )
            SecondaryButton(
                text = "Choose",
                icon = Icons.Default.PhotoLibrary,
                onClick = {
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ── Small pieces ──────────────────────────────────────────────────────────────

@Composable
private fun PersonValueRow(
    user: User,
    currentUserId: String?,
    onClick: (() -> Unit)? = null,
    value: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Checkbox, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarCircle(user.name, user.avatarColor, size = 32.dp)
        Text(
            text = if (user.id == currentUserId) "You" else user.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        value()
    }
}

@Composable
private fun MoneyField(
    value: String,
    onValueChange: (String) -> Unit,
    currency: String,
    description: String,
    signed: Boolean = false,
) {
    AppTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = "0",
        prefix = MoneyFormatter.currencySymbol(currency),
        // The decimal pad has no minus key on many keyboards.
        keyboardOptions = KeyboardOptions(keyboardType = if (signed) KeyboardType.Text else KeyboardType.Decimal),
        modifier = Modifier.width(136.dp).semantics { contentDescription = description },
    )
}

@Composable
private fun ShareStepper(name: String, value: String, onStep: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { onStep(-1L) }) {
            Icon(Icons.Default.Remove, contentDescription = "Fewer shares for $name")
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.tabular,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 40.dp),
        )
        FilledTonalIconButton(onClick = { onStep(1L) }) {
            Icon(Icons.Default.Add, contentDescription = "More shares for $name")
        }
    }
}

@Composable
private fun LabelledSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
