package com.splitwiseclone.ui.expenses

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.splitwiseclone.ui.groups.groupTypeIcon
import com.splitwiseclone.ui.groups.splitModeLabel
import com.splitwiseclone.ui.plan.frequencyLabel
import com.splitwiseclone.ui.theme.SplitwiseTheme
import com.splitwiseclone.ui.theme.tabular
import java.time.LocalDate

/** From this many people on, their chips scroll sideways instead of filling the screen. */
private const val SCROLL_FROM = 7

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
    /** The new expense, if there is one to show, and a sentence about what happened. */
    onSaved: (expenseId: String?, message: String) -> Unit,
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
    val startsBlank = listOfNotNull(expenseId, duplicateOf, quickText).isEmpty()
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var showReceipt by rememberSaveable { mutableStateOf(false) }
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
                    onClick = {
                        vm.save { savedId ->
                            val name = state.description.trim()
                            when {
                                state.isEditing -> onSaved(savedId.takeIf { it != expenseId }, "Changes saved")
                                savedId != null && !state.isRecurring -> onSaved(savedId, "$name added")
                                else -> onSaved(null, "$name will repeat ${frequencyLabel(state.recurrenceFrequency).lowercase()}")
                            }
                        }
                    },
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
                        autoFocus = startsBlank,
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
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            With(state, vm)
                            if (state.participants.size > 1) {
                                Line()
                                PaidBy(state, vm)
                                Line()
                                Split(state, vm)
                            }
                        }
                    }

                    ListCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Part(if (state.isRecurring) "First due" else "Date") {
                                DateChips(state.date, onPick = vm::updateDate, onOther = { pickingDate = true })
                            }
                            Line()
                            Part("Category") { CategoryChips(state.category, vm::updateCategory) }
                            if (state.isRecurring) {
                                Line()
                                Part("Repeats") { RepeatEditor(state, vm) }
                            }
                            if (showNotes || state.notes.isNotEmpty()) {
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
                            if ((showReceipt || state.receiptUri != null) && !state.isRecurring) {
                                ReceiptEditor(state.receiptUri, vm, container.receiptStorage)
                            }
                            Extras(
                                state = state,
                                vm = vm,
                                container = container,
                                onNote = { showNotes = true }.takeUnless { showNotes || state.notes.isNotEmpty() },
                                onReceipt = { showReceipt = true }
                                    .takeUnless { showReceipt || state.receiptUri != null || state.isRecurring },
                            )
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

private fun firstName(user: User?, currentUserId: String?): String = when {
    user == null -> "Someone"
    user.id == currentUserId -> "You"
    else -> user.name.substringBefore(' ')
}

// ── Building blocks ───────────────────────────────────────────────────────────

/** One question on the form: its label, and every answer in reach underneath. */
@Composable
private fun Part(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

@Composable
private fun Line() = HorizontalDivider(color = SplitwiseTheme.colors.hairline)

/** Chips for people: they wrap while there are only a few. */
@Composable
private fun PeopleChips(count: Int, content: @Composable () -> Unit) {
    if (count >= SCROLL_FROM) ChipRow { content() } else ChipFlow(content = content)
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

// ── Editors ───────────────────────────────────────────────────────────────────

/** Everyone you could split with, one tap each. */
@Composable
private fun With(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    // What the form was opened with comes first; after that the order stays put.
    val first = remember { setOfNotNull(state.selectedGroupId) + state.participants.map { it.id } }
    val groups = state.groups.map { it.group }
        .filter { !it.isArchived || it.id == state.selectedGroupId }
        .sortedByDescending { it.id in first }
    val friends = state.allFriends.sortedByDescending { it.id in first }
    var adding by rememberSaveable { mutableStateOf(state.allFriends.isEmpty()) }

    Part("With") {
        if (groups.isNotEmpty()) {
            ChipRow {
                groups.forEach { group ->
                    val chosen = state.selectedGroupId == group.id
                    ChoiceChip(
                        label = group.name,
                        icon = groupTypeIcon(group.groupType),
                        selected = chosen,
                        onClick = { vm.selectGroup(if (chosen) null else group.id) },
                    )
                }
            }
        }
        if (state.selectedGroupId == null) {
            PeopleChips(friends.size) {
                friends.forEach { friend ->
                    ChoiceChip(
                        label = friend.name,
                        selected = state.participants.any { it.id == friend.id },
                        onClick = { vm.toggleNonGroupFriend(friend) },
                        leading = { AvatarCircle(friend.name, friend.avatarColor, size = 22.dp) },
                    )
                }
                if (!adding) {
                    ChoiceChip("Someone new", selected = false, icon = Icons.Default.PersonAdd, onClick = { adding = true })
                }
            }
            if (adding) AddPersonField(onAdd = vm::addPerson)
        }
    }
}

@Composable
private fun PaidBy(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    Part("Paid by") {
        PeopleChips(state.participants.size) {
            state.participants.forEach { user ->
                ChoiceChip(
                    label = firstName(user, state.currentUser?.id),
                    selected = !state.isMultiPayer && state.singlePayerId == user.id,
                    onClick = { vm.selectSinglePayer(user.id) },
                    leading = { AvatarCircle(user.name, user.avatarColor, size = 22.dp) },
                )
            }
            ChoiceChip(
                label = "Several",
                icon = Icons.Default.People,
                selected = state.isMultiPayer,
                onClick = { vm.toggleMultiPayer(true) },
            )
        }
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
        }
    }
}

/** How it is divided. Everyone is on one line, with what they pay and the way to change it. */
@Composable
private fun Split(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    val me = state.currentUser?.id
    val shares = state.splitPreview?.shares.orEmpty().filter { it.owedMinor > 0L }
    val people = state.participants.associateBy { it.id }
    val cost = { user: User ->
        shares.firstOrNull { it.userId == user.id }?.let { MoneyFormatter.format(it.owedMinor, state.currency) }
    }
    Part("Split") {
        ChipFlow {
            SplitMode.entries.forEach { mode ->
                ChoiceChip(splitModeLabel(mode), state.splitMode == mode, onClick = { vm.selectSplitMode(mode) })
            }
        }
        if (state.splitMode == SplitMode.ADJUSTMENT) {
            Hint("Split equally, then add to or take from anyone's part. Use a minus sign for less.")
        }
        if (state.splitMode == SplitMode.ITEMIZED) ItemsEditor(state, vm)
        if (shares.isNotEmpty()) {
            SplitBar(
                parts = shares.map { SplitPart(it.userId, it.owedMinor, personColor(people[it.userId]?.avatarColor)) },
                description = shares.joinToString(prefix = "Split: ") {
                    "${firstName(people[it.userId], me)} ${MoneyFormatter.format(it.owedMinor, state.currency)}"
                },
            )
        }
        Column {
            when (state.splitMode) {
                SplitMode.EQUAL -> state.participants.forEach { user ->
                    val included = user.id in state.equalParticipantIds
                    PersonValueRow(user, me, cost(user), onClick = { vm.toggleEqualParticipant(user.id) }) {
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
                    PersonValueRow(user, me, cost(user)) {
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
                    PersonValueRow(user, me, cost(user)) {
                        ShareStepper(
                            name = user.name,
                            value = state.shareWeightTexts[user.id].orEmpty().ifEmpty { "0" },
                            onStep = { vm.stepShareWeight(user.id, it) },
                        )
                    }
                }
                SplitMode.ADJUSTMENT -> {
                    state.participants.forEach { user ->
                        PersonValueRow(user, me, cost(user)) {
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
                SplitMode.ITEMIZED -> state.participants.forEach { user -> PersonValueRow(user, me, cost(user)) {} }
            }
        }
        state.previewError?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun DateChips(date: String, onPick: (String) -> Unit, onOther: () -> Unit) {
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    val isOther = date != today.toString() && date != yesterday.toString()
    ChipFlow {
        ChoiceChip("Today", date == today.toString(), onClick = { onPick(today.toString()) })
        ChoiceChip("Yesterday", date == yesterday.toString(), onClick = { onPick(yesterday.toString()) })
        ChoiceChip(
            label = if (isOther) friendlyDate(date) else "Other day",
            icon = Icons.Default.CalendarToday,
            selected = isOther,
            onClick = onOther,
        )
    }
}

/** Follows the choice, because what you type can change it while it is off to the side. */
@Composable
private fun CategoryChips(selected: ExpenseCategory, onSelect: (ExpenseCategory) -> Unit) {
    val scroll = rememberLazyListState()
    LaunchedEffect(selected) { scroll.animateScrollToItem((selected.ordinal - 1).coerceAtLeast(0)) }
    LazyRow(state = scroll, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ExpenseCategory.entries) { category ->
            ChoiceChip(
                label = categoryLabel(category),
                icon = categoryIcon(category),
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

/** The parts most expenses do without. Null once it is already on the form. */
@Composable
private fun Extras(
    state: AddEditExpenseUiState,
    vm: AddEditExpenseViewModel,
    container: AppContainer,
    onNote: (() -> Unit)?,
    onReceipt: (() -> Unit)?,
) {
    // Bills are added in the background, so this is the moment a notification becomes useful.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val repeat = {
        vm.toggleRecurring(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !container.reminderScheduler.hasNotificationPermission()
        ) {
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    ChipFlow {
        if (!state.isRecurring && !state.isEditing) {
            ChoiceChip("Repeat", selected = false, icon = Icons.Default.Repeat, onClick = repeat)
        }
        if (onNote != null) {
            ChoiceChip("Note", selected = false, icon = Icons.AutoMirrored.Filled.Notes, onClick = onNote)
        }
        if (onReceipt != null) {
            ChoiceChip("Receipt", selected = false, icon = Icons.Default.PhotoCamera, onClick = onReceipt)
        }
    }
}

@Composable
private fun RepeatEditor(state: AddEditExpenseUiState, vm: AddEditExpenseViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ChipFlow {
            ChoiceChip("Never", !state.isRecurring, onClick = { vm.toggleRecurring(false) })
            RecurrenceFrequency.entries.forEach { frequency ->
                ChoiceChip(
                    label = frequencyLabel(frequency),
                    selected = state.isRecurring && state.recurrenceFrequency == frequency,
                    onClick = {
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
    cost: String? = null,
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
        if (cost != null) {
            Text(cost, style = MaterialTheme.typography.titleSmall.tabular, modifier = Modifier.padding(end = 8.dp))
        }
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
