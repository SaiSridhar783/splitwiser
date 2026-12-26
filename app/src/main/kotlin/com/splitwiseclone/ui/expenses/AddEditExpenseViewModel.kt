package com.splitwiseclone.ui.expenses

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.AdjustmentSplitItem
import com.splitwiseclone.bridge.CreateExpenseRequest
import com.splitwiseclone.bridge.CreateRecurringRequest
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExactSplitItem
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExpensePayer
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.ItemizedBreakdown
import com.splitwiseclone.bridge.ItemizedLineItemInput
import com.splitwiseclone.bridge.ItemizedReceiptInput
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.PercentSplitItem
import com.splitwiseclone.bridge.PreviewSplitRequest
import com.splitwiseclone.bridge.QuickAddDraft
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.SharesSplitItem
import com.splitwiseclone.bridge.SplitInput
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.SplitPreviewResponse
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.UpdateExpenseRequest
import com.splitwiseclone.bridge.User
import com.splitwiseclone.bridge.findOrAddPerson
import com.splitwiseclone.platform.ReceiptStorage
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ItemizedLineDraft(
    val localId: String = UUID.randomUUID().toString(),
    val name: String = "",
    val quantityText: String = "1",
    val amountText: String = "",
    val assignedUserIds: Set<String> = emptySet(),
)

data class AddEditExpenseUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isPreviewLoading: Boolean = false,
    val isEditing: Boolean = false,
    val expenseId: String? = null,
    val currentUser: User? = null,
    val allFriends: List<User> = emptyList(),
    val groups: List<GroupSummary> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val selectedGroupId: String? = null,
    val participants: List<User> = emptyList(),
    val description: String = "",
    val amountText: String = "",
    val currency: String = "INR",
    val category: ExpenseCategory = ExpenseCategory.GENERAL,
    /** True once you pick a category yourself, so typing no longer changes it. */
    val categoryChosen: Boolean = false,
    val date: String = LocalDate.now().toString(),
    val notes: String = "",
    val receiptUri: String? = null,
    val isMultiPayer: Boolean = false,
    val singlePayerId: String = "",
    val payerAmountTexts: Map<String, String> = emptyMap(),
    val splitMode: SplitMode = SplitMode.EQUAL,
    val equalParticipantIds: Set<String> = emptySet(),
    val exactAmountTexts: Map<String, String> = emptyMap(),
    val percentTexts: Map<String, String> = emptyMap(),
    val shareWeightTexts: Map<String, String> = emptyMap(),
    val adjustmentTexts: Map<String, String> = emptyMap(),
    val itemizedLines: List<ItemizedLineDraft> = emptyList(),
    val itemizedTaxText: String = "",
    val itemizedTipText: String = "",
    val itemizedDiscountText: String = "",
    val itemizedPreview: ItemizedBreakdown? = null,
    val splitPreview: SplitPreviewResponse? = null,
    val previewError: String? = null,
    val isRecurring: Boolean = false,
    val recurrenceFrequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val hasEndDate: Boolean = false,
    val recurrenceEndDate: String = "",
    val errorMessage: String? = null,
    val notice: String? = null,
)

class AddEditExpenseViewModel(
    private val engine: SplitwiseEngine,
    private val receiptStorage: ReceiptStorage,
    private val expenseId: String?,
    private val initialGroupId: String?,
    private val initialFriendId: String?,
    private val duplicateOf: String? = null,
    private val quickText: String? = null,
    startRecurring: Boolean = false,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AddEditExpenseUiState(
            isEditing = expenseId != null,
            expenseId = expenseId,
            selectedGroupId = initialGroupId,
            isRecurring = startRecurring,
        ),
    )
    val uiState: StateFlow<AddEditExpenseUiState> = _uiState.asStateFlow()

    private var previewJob: Job? = null
    private var categoryJob: Job? = null
    private var originalReceiptUri: String? = null
    private val sessionReceiptUris = mutableSetOf<String>()

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val bootstrapResult = engine.getBootstrap()
            val bootstrap = bootstrapResult.getOrNull()
            if (bootstrap == null) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = bootstrapResult.exceptionOrNull()?.message
                            ?: "Could not load expense form data.",
                    )
                }
                return@launch
            }

            val currentUser = bootstrap.currentUser
            val allFriends = bootstrap.friends.map { it.user }
            val groups = bootstrap.groups
            val currencies = bootstrap.currencies
            val defaultCurrency = bootstrap.settings.defaultCurrency

            // A duplicate starts from the same details, but saves as a new expense dated today.
            val sourceId = expenseId ?: duplicateOf
            if (sourceId != null) {
                val expenseResult = engine.getExpense(sourceId)
                val expense = expenseResult.getOrNull()
                if (expense == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = expenseResult.exceptionOrNull()?.message
                                ?: "Expense not found.",
                        )
                    }
                    return@launch
                }

                if (expenseId != null) originalReceiptUri = expense.receiptUri
                val groupMembers = if (expense.groupId != null) {
                    engine.getGroupDetail(expense.groupId).getOrNull()?.members.orEmpty()
                } else {
                    emptyList()
                }
                val lookup = buildMap {
                    put(currentUser.id, currentUser)
                    allFriends.forEach { put(it.id, it) }
                    groupMembers.forEach { put(it.id, it) }
                }
                val participants = buildList {
                    if (groupMembers.isNotEmpty()) {
                        addAll(groupMembers)
                    } else {
                        add(currentUser)
                    }
                    (expense.payers.map { it.userId } + expense.shares.map { it.userId }).forEach { uid ->
                        if (none { it.id == uid }) {
                            lookup[uid]?.let(::add)
                        }
                    }
                }.distinctBy { it.id }

                val digits = currencyDigits(expense.currency, currencies)
                val payerTexts = expense.payers.associate {
                    it.userId to MoneyFormatter.toPlainDecimal(it.paidMinor, expense.currency, digits)
                }
                val equalIds = if (expense.splitMode == SplitMode.EQUAL) {
                    expense.shares.map { it.userId }.toSet()
                } else {
                    participants.map { it.id }.toSet()
                }
                val exactTexts = if (expense.splitMode == SplitMode.EXACT) {
                    expense.shares.associate {
                        it.userId to MoneyFormatter.toPlainDecimal(it.owedMinor, expense.currency, digits)
                    }
                } else emptyMap()
                val percentTexts = if (expense.splitMode == SplitMode.PERCENT) {
                    expense.shares.associate {
                        val bp = it.percentBp ?: 0L
                        it.userId to formatBasisPoints(bp)
                    }
                } else emptyMap()
                val weightTexts = if (expense.splitMode == SplitMode.SHARES) {
                    expense.shares.associate { it.userId to (it.weight ?: 1L).toString() }
                } else {
                    participants.associate { it.id to "1" }
                }
                val adjustmentTexts = if (expense.splitMode == SplitMode.ADJUSTMENT) {
                    expense.shares.associate {
                        it.userId to MoneyFormatter.toPlainDecimal(
                            it.adjustmentMinor ?: 0L,
                            expense.currency,
                            digits,
                        )
                    }
                } else emptyMap()

                val itemized = expense.itemized
                val itemizedLines = itemized?.items?.map { line ->
                    ItemizedLineDraft(
                        name = line.name,
                        quantityText = line.quantity.toString(),
                        amountText = MoneyFormatter.toPlainDecimal(line.amountMinor, expense.currency, digits),
                        assignedUserIds = line.assignedUserIds.toSet(),
                    )
                }.orEmpty().ifEmpty {
                    listOf(
                        ItemizedLineDraft(
                            assignedUserIds = participants.map { it.id }.toSet(),
                        ),
                    )
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentUser = currentUser,
                        allFriends = allFriends,
                        groups = groups,
                        currencies = currencies,
                        selectedGroupId = expense.groupId,
                        participants = participants,
                        description = expense.description,
                        amountText = MoneyFormatter.toPlainDecimal(expense.totalMinor, expense.currency, digits),
                        currency = expense.currency,
                        category = expense.category,
                        categoryChosen = true,
                        date = if (expenseId != null) expense.date else LocalDate.now().toString(),
                        notes = expense.notes,
                        receiptUri = if (expenseId != null) expense.receiptUri else null,
                        isMultiPayer = expense.payers.size > 1,
                        singlePayerId = expense.payers.firstOrNull()?.userId ?: currentUser.id,
                        payerAmountTexts = payerTexts,
                        splitMode = expense.splitMode,
                        equalParticipantIds = equalIds,
                        exactAmountTexts = exactTexts,
                        percentTexts = percentTexts,
                        shareWeightTexts = weightTexts,
                        adjustmentTexts = adjustmentTexts,
                        itemizedLines = itemizedLines,
                        itemizedTaxText = itemized?.taxMinor?.takeIf { v -> v != 0L }
                            ?.let { v -> MoneyFormatter.toPlainDecimal(v, expense.currency, digits) }.orEmpty(),
                        itemizedTipText = itemized?.tipMinor?.takeIf { v -> v != 0L }
                            ?.let { v -> MoneyFormatter.toPlainDecimal(v, expense.currency, digits) }.orEmpty(),
                        itemizedDiscountText = itemized?.discountMinor?.takeIf { v -> v != 0L }
                            ?.let { v -> MoneyFormatter.toPlainDecimal(v, expense.currency, digits) }.orEmpty(),
                    )
                }
                schedulePreview()
            } else {
                val draft = quickText?.let { engine.parseQuickAdd(it, LocalDate.now().toString()).getOrNull() }
                val targetGroupId = initialGroupId ?: draft?.groupId
                val selectedGroup = targetGroupId?.let { id -> groups.find { it.group.id == id }?.group }
                val groupMembers = if (targetGroupId != null) {
                    engine.getGroupDetail(targetGroupId).getOrNull()?.members.orEmpty()
                } else {
                    emptyList()
                }
                val participants = when {
                    groupMembers.isNotEmpty() -> groupMembers
                    initialFriendId != null -> buildList {
                        add(currentUser)
                        allFriends.find { it.id == initialFriendId }?.let(::add)
                    }
                    draft != null -> listOf(currentUser) + allFriends.filter { it.id in draft.participantIds }
                    else -> listOf(currentUser)
                }.distinctBy { it.id }

                val currency = draft?.currency ?: selectedGroup?.defaultCurrency ?: defaultCurrency
                val participantIds = participants.map { it.id }.toSet()
                val sharingIds = draft?.participantIds?.toSet() ?: participantIds
                // Naming only some of a group means "split between these", which is an equal split.
                val splitMode = when {
                    sharingIds != participantIds -> SplitMode.EQUAL
                    else -> selectedGroup?.defaultSplitMode ?: SplitMode.EQUAL
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        currentUser = currentUser,
                        allFriends = allFriends,
                        groups = groups,
                        currencies = currencies,
                        selectedGroupId = targetGroupId,
                        participants = participants,
                        description = draft?.description.orEmpty(),
                        amountText = draft?.amountMinor?.let { minor ->
                            MoneyFormatter.toPlainDecimal(minor, currency, currencyDigits(currency, currencies))
                        }.orEmpty(),
                        category = draft?.category ?: it.category,
                        date = draft?.date ?: it.date,
                        notice = draft?.let(::unplacedNames),
                        currency = currency,
                        splitMode = splitMode,
                        singlePayerId = draft?.payerId ?: currentUser.id,
                        equalParticipantIds = sharingIds,
                        shareWeightTexts = participants.associate { p -> p.id to "1" },
                        itemizedLines = listOf(ItemizedLineDraft(assignedUserIds = participantIds)),
                    )
                }
                schedulePreview()
            }
        }
    }

    private fun unplacedNames(draft: QuickAddDraft): String? =
        draft.unmatchedNames.takeIf { it.isNotEmpty() }?.let { names ->
            val who = names.joinToString(" and ")
            if (draft.groupId != null) {
                "$who could not be matched to someone in this group. Check who is included."
            } else {
                "$who could not be matched to a friend. Check who is included."
            }
        }

    fun selectGroup(groupId: String?) {
        if (groupId == _uiState.value.selectedGroupId) return
        viewModelScope.launch {
            val currentUser = _uiState.value.currentUser ?: return@launch
            val newParticipants = if (groupId != null) {
                engine.getGroupDetail(groupId).getOrNull()?.members.orEmpty()
                    .ifEmpty { listOf(currentUser) }
            } else {
                buildList {
                    add(currentUser)
                    initialFriendId?.let { fid ->
                        _uiState.value.allFriends.find { it.id == fid }?.let(::add)
                    }
                }.distinctBy { it.id }
            }
            val group = groupId?.let { id -> _uiState.value.groups.find { it.group.id == id }?.group }
            val newIds = newParticipants.map { it.id }.toSet()
            _uiState.update { state ->
                state.copy(
                    selectedGroupId = groupId,
                    participants = newParticipants,
                    currency = if (!state.isEditing && group != null) group.defaultCurrency else state.currency,
                    singlePayerId = state.singlePayerId.takeIf { it in newIds } ?: currentUser.id,
                    equalParticipantIds = newIds,
                    shareWeightTexts = newParticipants.associate { p ->
                        p.id to (state.shareWeightTexts[p.id] ?: "1")
                    },
                    itemizedLines = state.itemizedLines.map { line ->
                        val kept = line.assignedUserIds.intersect(newIds)
                        line.copy(assignedUserIds = kept.ifEmpty { newIds })
                    },
                    errorMessage = null,
                )
            }
            schedulePreview()
        }
    }

    /** Includes someone by name, making them a friend first if they are new. */
    fun addPerson(name: String) {
        viewModelScope.launch {
            engine.findOrAddPerson(name, _uiState.value.allFriends).fold(
                onSuccess = { person ->
                    _uiState.update { state ->
                        if (state.allFriends.any { it.id == person.id }) {
                            state
                        } else {
                            state.copy(allFriends = state.allFriends + person)
                        }
                    }
                    if (_uiState.value.participants.none { it.id == person.id }) toggleNonGroupFriend(person)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not add $name.") }
                },
            )
        }
    }

    fun toggleNonGroupFriend(friend: User) {
        if (_uiState.value.selectedGroupId != null) return
        _uiState.update { state ->
            val exists = state.participants.any { it.id == friend.id }
            val nextParticipants = if (exists) {
                state.participants.filterNot { it.id == friend.id }
            } else {
                state.participants + friend
            }
            val nextIds = nextParticipants.map { it.id }.toSet()
            val nextEqual = if (exists) state.equalParticipantIds - friend.id else state.equalParticipantIds + friend.id
            state.copy(
                participants = nextParticipants,
                singlePayerId = state.singlePayerId.takeIf { it in nextIds } ?: (state.currentUser?.id ?: ""),
                equalParticipantIds = nextEqual,
                shareWeightTexts = if (exists) {
                    state.shareWeightTexts - friend.id
                } else {
                    state.shareWeightTexts + (friend.id to "1")
                },
                itemizedLines = state.itemizedLines.map { line ->
                    val updated = if (exists) line.assignedUserIds - friend.id else line.assignedUserIds + friend.id
                    line.copy(assignedUserIds = updated)
                },
            )
        }
        schedulePreview()
    }

    fun updateDescription(value: String) {
        _uiState.update { it.copy(description = value, errorMessage = null) }
        if (!_uiState.value.categoryChosen) suggestCategory(value)
    }

    private fun suggestCategory(description: String) {
        categoryJob?.cancel()
        categoryJob = viewModelScope.launch {
            delay(250)
            val suggestion = engine.suggestCategory(description).getOrNull()?.category
            _uiState.update {
                if (it.categoryChosen) it else it.copy(category = suggestion ?: ExpenseCategory.GENERAL)
            }
        }
    }

    fun updateAmountText(value: String) {
        _uiState.update { it.copy(amountText = value, errorMessage = null) }
        schedulePreview()
    }

    fun updateCurrency(code: String) {
        _uiState.update { it.copy(currency = code, errorMessage = null) }
        schedulePreview()
    }

    fun updateCategory(category: ExpenseCategory) {
        _uiState.update { it.copy(category = category, categoryChosen = true) }
    }

    fun updateDate(dateIso: String) {
        _uiState.update { it.copy(date = dateIso) }
    }

    fun updateNotes(value: String) {
        _uiState.update { it.copy(notes = value) }
    }

    fun toggleMultiPayer(multi: Boolean) {
        _uiState.update { state ->
            val updatedTexts = if (multi && state.payerAmountTexts.isEmpty() && state.amountText.isNotBlank()) {
                mapOf(state.singlePayerId to state.amountText)
            } else {
                state.payerAmountTexts
            }
            state.copy(isMultiPayer = multi, payerAmountTexts = updatedTexts, errorMessage = null)
        }
        schedulePreview()
    }

    fun selectSinglePayer(userId: String) {
        _uiState.update { it.copy(singlePayerId = userId, isMultiPayer = false, errorMessage = null) }
        schedulePreview()
    }

    fun updatePayerAmount(userId: String, text: String) {
        _uiState.update { state ->
            state.copy(payerAmountTexts = state.payerAmountTexts + (userId to text), errorMessage = null)
        }
        schedulePreview()
    }

    fun selectSplitMode(mode: SplitMode) {
        _uiState.update { state ->
            val lines = if (mode == SplitMode.ITEMIZED && state.itemizedLines.isEmpty()) {
                listOf(ItemizedLineDraft(assignedUserIds = state.participants.map { p -> p.id }.toSet()))
            } else {
                state.itemizedLines
            }
            state.copy(splitMode = mode, itemizedLines = lines, errorMessage = null)
        }
        schedulePreview()
    }

    fun toggleEqualParticipant(userId: String) {
        _uiState.update { state ->
            val next = if (userId in state.equalParticipantIds) {
                state.equalParticipantIds - userId
            } else {
                state.equalParticipantIds + userId
            }
            state.copy(equalParticipantIds = next, errorMessage = null)
        }
        schedulePreview()
    }

    fun updateExactAmount(userId: String, text: String) {
        _uiState.update { state ->
            state.copy(exactAmountTexts = state.exactAmountTexts + (userId to text), errorMessage = null)
        }
        schedulePreview()
    }

    fun updatePercentText(userId: String, text: String) {
        _uiState.update { state ->
            state.copy(percentTexts = state.percentTexts + (userId to text), errorMessage = null)
        }
        schedulePreview()
    }

    fun updateShareWeight(userId: String, text: String) {
        _uiState.update { state ->
            state.copy(shareWeightTexts = state.shareWeightTexts + (userId to text), errorMessage = null)
        }
        schedulePreview()
    }

    fun stepShareWeight(userId: String, delta: Long) {
        val current = _uiState.value.shareWeightTexts[userId]?.toLongOrNull() ?: 0L
        val next = (current + delta).coerceAtLeast(0L)
        updateShareWeight(userId, next.toString())
    }

    fun updateAdjustmentText(userId: String, text: String) {
        _uiState.update { state ->
            state.copy(adjustmentTexts = state.adjustmentTexts + (userId to text), errorMessage = null)
        }
        schedulePreview()
    }

    // ── Itemized Receipt Editor ───────────────────────────────────────────────

    fun addItemizedLine() {
        val allIds = _uiState.value.participants.map { it.id }.toSet()
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines + ItemizedLineDraft(assignedUserIds = allIds),
                errorMessage = null,
            )
        }
        schedulePreview()
    }

    fun removeItemizedLine(localId: String) {
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.filterNot { it.localId == localId },
                errorMessage = null,
            )
        }
        schedulePreview()
    }

    fun updateItemizedLineName(localId: String, name: String) {
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.map { line ->
                    if (line.localId == localId) line.copy(name = name) else line
                },
            )
        }
        schedulePreview()
    }

    fun updateItemizedLineQuantity(localId: String, qty: String) {
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.map { line ->
                    if (line.localId == localId) line.copy(quantityText = qty) else line
                },
            )
        }
        schedulePreview()
    }

    fun updateItemizedLineAmount(localId: String, amount: String) {
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.map { line ->
                    if (line.localId == localId) line.copy(amountText = amount) else line
                },
            )
        }
        schedulePreview()
    }

    fun toggleItemizedLineParticipant(localId: String, userId: String) {
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.map { line ->
                    if (line.localId == localId) {
                        val next = if (userId in line.assignedUserIds) {
                            line.assignedUserIds - userId
                        } else {
                            line.assignedUserIds + userId
                        }
                        line.copy(assignedUserIds = next)
                    } else line
                },
            )
        }
        schedulePreview()
    }

    fun assignAllToItemizedLine(localId: String) {
        val allIds = _uiState.value.participants.map { it.id }.toSet()
        _uiState.update { state ->
            state.copy(
                itemizedLines = state.itemizedLines.map { line ->
                    if (line.localId == localId) line.copy(assignedUserIds = allIds) else line
                },
            )
        }
        schedulePreview()
    }

    fun updateItemizedTax(text: String) {
        _uiState.update { it.copy(itemizedTaxText = text) }
        schedulePreview()
    }

    fun updateItemizedTip(text: String) {
        _uiState.update { it.copy(itemizedTipText = text) }
        schedulePreview()
    }

    fun updateItemizedDiscount(text: String) {
        _uiState.update { it.copy(itemizedDiscountText = text) }
        schedulePreview()
    }

    // ── Receipts ──────────────────────────────────────────────────────────────

    fun attachGalleryReceipt(uri: Uri) {
        viewModelScope.launch {
            receiptStorage.persistReceiptFromUri(uri).fold(
                onSuccess = { path ->
                    sessionReceiptUris.add(path)
                    _uiState.update { it.copy(receiptUri = path, errorMessage = null) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to attach receipt.") }
                },
            )
        }
    }

    fun attachCameraReceipt(target: ReceiptStorage.CameraCaptureTarget, success: Boolean) {
        if (!success) {
            target.file.delete()
            return
        }
        viewModelScope.launch {
            receiptStorage.persistCameraCapture(target).fold(
                onSuccess = { path ->
                    sessionReceiptUris.add(path)
                    _uiState.update { it.copy(receiptUri = path, errorMessage = null) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to save captured photo.") }
                },
            )
        }
    }

    fun removeReceipt() {
        val current = _uiState.value.receiptUri
        _uiState.update { it.copy(receiptUri = null) }
        if (current != null && current in sessionReceiptUris) {
            sessionReceiptUris.remove(current)
            viewModelScope.launch { receiptStorage.deleteReceipt(current) }
        }
    }

    // ── Recurring ─────────────────────────────────────────────────────────────

    fun toggleRecurring(enabled: Boolean) {
        _uiState.update { it.copy(isRecurring = enabled) }
    }

    fun updateRecurrenceFrequency(frequency: RecurrenceFrequency) {
        _uiState.update { it.copy(recurrenceFrequency = frequency) }
    }

    fun toggleHasEndDate(hasEnd: Boolean) {
        _uiState.update { state ->
            state.copy(
                hasEndDate = hasEnd,
                recurrenceEndDate = if (hasEnd && state.recurrenceEndDate.isBlank()) {
                    runCatching { LocalDate.parse(state.date).plusMonths(6).toString() }
                        .getOrDefault(LocalDate.now().plusMonths(6).toString())
                } else {
                    state.recurrenceEndDate
                },
            )
        }
    }

    fun updateRecurrenceEndDate(dateIso: String) {
        _uiState.update { it.copy(recurrenceEndDate = dateIso) }
    }

    fun showError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null) }
    }

    // ── Live Engine Preview & Save ────────────────────────────────────────────

    private fun schedulePreview() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(250)
            runPreview()
        }
    }

    private suspend fun runPreview() {
        val state = _uiState.value
        val digits = currencyDigits(state.currency, state.currencies)

        if (state.splitMode == SplitMode.ITEMIZED) {
            val receiptInput = buildItemizedInput(state, digits)
            if (receiptInput == null) {
                _uiState.update {
                    it.copy(
                        isPreviewLoading = false,
                        itemizedPreview = null,
                        splitPreview = null,
                        previewError = "Add an item with a name, an amount and who had it.",
                    )
                }
                return
            }
            _uiState.update { it.copy(isPreviewLoading = true, previewError = null) }
            val itemizedResult = engine.previewItemized(receiptInput)
            val breakdown = itemizedResult.getOrNull()
            if (breakdown == null) {
                _uiState.update {
                    it.copy(
                        isPreviewLoading = false,
                        itemizedPreview = null,
                        splitPreview = null,
                        previewError = itemizedResult.exceptionOrNull()?.message
                            ?: "Invalid itemized receipt.",
                    )
                }
                return
            }

            val totalMinor = breakdown.totalMinor
            val payers = buildPayers(state, totalMinor, digits)
            if (payers.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isPreviewLoading = false,
                        itemizedPreview = breakdown,
                        splitPreview = null,
                        previewError = "Enter who paid how much.",
                    )
                }
                return
            }
            val splitResult = engine.previewSplit(
                PreviewSplitRequest(
                    totalMinor = totalMinor,
                    currency = state.currency,
                    payers = payers,
                    splitInput = SplitInput.Itemized(receiptInput),
                ),
            )
            _uiState.update {
                it.copy(
                    isPreviewLoading = false,
                    itemizedPreview = breakdown,
                    splitPreview = splitResult.getOrNull(),
                    previewError = splitResult.exceptionOrNull()?.message,
                )
            }
            return
        }

        val totalMinor = MoneyFormatter.parseToMinorUnits(state.amountText, state.currency, digits)
        if (totalMinor == null || totalMinor <= 0L) {
            _uiState.update {
                it.copy(
                    isPreviewLoading = false,
                    itemizedPreview = null,
                    splitPreview = null,
                    previewError = null,
                )
            }
            return
        }
        val splitInput = buildNonItemizedSplitInput(state, digits)
        if (splitInput == null) {
            _uiState.update {
                it.copy(
                    isPreviewLoading = false,
                    itemizedPreview = null,
                    splitPreview = null,
                    previewError = if (state.splitMode == SplitMode.EQUAL) "Choose at least one person." else "Say how much each person pays.",
                )
            }
            return
        }
        val payers = buildPayers(state, totalMinor, digits)
        if (payers.isEmpty()) {
            _uiState.update {
                it.copy(
                    isPreviewLoading = false,
                    splitPreview = null,
                    previewError = "Enter who paid how much.",
                )
            }
            return
        }

        _uiState.update { it.copy(isPreviewLoading = true, previewError = null) }
        val result = engine.previewSplit(
            PreviewSplitRequest(
                totalMinor = totalMinor,
                currency = state.currency,
                payers = payers,
                splitInput = splitInput,
            ),
        )
        _uiState.update {
            it.copy(
                isPreviewLoading = false,
                itemizedPreview = null,
                splitPreview = result.getOrNull(),
                previewError = result.exceptionOrNull()?.message,
            )
        }
    }

    fun save(onSaved: (String?) -> Unit) {
        val state = _uiState.value
        val description = state.description.trim()
        if (description.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Say what this was for.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            val digits = currencyDigits(state.currency, state.currencies)

            val resolvedSplitInput: SplitInput
            val resolvedTotalMinor: Long

            if (state.splitMode == SplitMode.ITEMIZED) {
                val receiptInput = buildItemizedInput(state, digits)
                if (receiptInput == null) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = "Add an item with a name, an amount and who had it.",
                        )
                    }
                    return@launch
                }
                val preview = engine.previewItemized(receiptInput)
                val breakdown = preview.getOrNull()
                if (breakdown == null) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = preview.exceptionOrNull()?.message ?: "Invalid itemized receipt.",
                        )
                    }
                    return@launch
                }
                resolvedTotalMinor = breakdown.totalMinor
                resolvedSplitInput = SplitInput.Itemized(receiptInput)
            } else {
                val parsed = MoneyFormatter.parseToMinorUnits(state.amountText, state.currency, digits)
                if (parsed == null || parsed <= 0L) {
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = "Enter an amount above 0.")
                    }
                    return@launch
                }
                val splitInput = buildNonItemizedSplitInput(state, digits)
                if (splitInput == null) {
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = "Say how much each person pays.")
                    }
                    return@launch
                }
                resolvedTotalMinor = parsed
                resolvedSplitInput = splitInput
            }

            val payers = buildPayers(state, resolvedTotalMinor, digits)
            if (payers.isEmpty()) {
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = "Enter who paid how much.")
                }
                return@launch
            }

            // Final engine validation before saving (especially useful for recurring rules too)
            val validation = engine.previewSplit(
                PreviewSplitRequest(
                    totalMinor = resolvedTotalMinor,
                    currency = state.currency,
                    payers = payers,
                    splitInput = resolvedSplitInput,
                ),
            )
            if (validation.isFailure) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = validation.exceptionOrNull()?.message ?: "Invalid split.",
                    )
                }
                return@launch
            }

            val result: Result<String?> = when {
                state.isEditing && state.expenseId != null -> {
                    engine.updateExpense(
                        UpdateExpenseRequest(
                            id = state.expenseId,
                            groupId = state.selectedGroupId,
                            description = description,
                            totalMinor = resolvedTotalMinor,
                            currency = state.currency,
                            category = state.category,
                            date = state.date,
                            notes = state.notes.trim(),
                            receiptUri = state.receiptUri,
                            payers = payers,
                            splitInput = resolvedSplitInput,
                        ),
                    ).map { updated ->
                        // Delete old receipt only after the updated expense persists successfully
                        val old = originalReceiptUri
                        if (old != null && old != state.receiptUri) {
                            receiptStorage.deleteReceipt(old)
                        }
                        val staleSession = sessionReceiptUris.filter { it != state.receiptUri }
                        sessionReceiptUris.clear()
                        staleSession.forEach { receiptStorage.deleteReceipt(it) }
                        updated.id
                    }
                }
                state.isRecurring -> {
                    engine.createRecurring(
                        CreateRecurringRequest(
                            groupId = state.selectedGroupId,
                            description = description,
                            totalMinor = resolvedTotalMinor,
                            currency = state.currency,
                            category = state.category,
                            notes = state.notes.trim(),
                            payers = payers,
                            splitInput = resolvedSplitInput,
                            frequency = state.recurrenceFrequency,
                            startDate = state.date,
                            endDate = state.recurrenceEndDate.takeIf { state.hasEndDate && it.isNotBlank() },
                        ),
                    ).mapCatching { rule ->
                        val today = LocalDate.now().toString()
                        val generatedId = if (rule.startDate <= today) {
                            engine.generateDueRecurring(today).getOrNull()
                                ?.generatedExpenses
                                ?.lastOrNull { it.recurringRuleId == rule.id }
                                ?.id
                        } else null
                        val toDelete = sessionReceiptUris.toList()
                        sessionReceiptUris.clear()
                        toDelete.forEach { receiptStorage.deleteReceipt(it) }
                        generatedId
                    }
                }
                else -> {
                    engine.addExpense(
                        CreateExpenseRequest(
                            groupId = state.selectedGroupId,
                            description = description,
                            totalMinor = resolvedTotalMinor,
                            currency = state.currency,
                            category = state.category,
                            date = state.date,
                            notes = state.notes.trim(),
                            receiptUri = state.receiptUri,
                            payers = payers,
                            splitInput = resolvedSplitInput,
                        ),
                    ).map { created ->
                        val staleSession = sessionReceiptUris.filter { it != state.receiptUri }
                        sessionReceiptUris.clear()
                        staleSession.forEach { receiptStorage.deleteReceipt(it) }
                        created.id
                    }
                }
            }

            result.fold(
                onSuccess = { savedId ->
                    _uiState.update { it.copy(isSaving = false) }
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = err.message ?: "Could not save expense.")
                    }
                },
            )
        }
    }

    private fun buildPayers(
        state: AddEditExpenseUiState,
        totalMinor: Long,
        digits: Int,
    ): List<ExpensePayer> {
        return if (!state.isMultiPayer) {
            val payerId = state.singlePayerId.ifBlank { state.currentUser?.id.orEmpty() }
            if (payerId.isBlank()) emptyList() else listOf(ExpensePayer(payerId, totalMinor))
        } else {
            state.participants.mapNotNull { user ->
                val raw = state.payerAmountTexts[user.id].orEmpty()
                val minor = MoneyFormatter.parseToMinorUnits(raw, state.currency, digits)
                if (minor != null && minor > 0L) ExpensePayer(user.id, minor) else null
            }
        }
    }

    private fun buildNonItemizedSplitInput(
        state: AddEditExpenseUiState,
        digits: Int,
    ): SplitInput? {
        return when (state.splitMode) {
            SplitMode.EQUAL -> {
                val ids = state.participants.map { it.id }.filter { it in state.equalParticipantIds }
                if (ids.isEmpty()) null else SplitInput.Equal(ids)
            }
            SplitMode.EXACT -> {
                val items = state.participants.mapNotNull { user ->
                    val raw = state.exactAmountTexts[user.id].orEmpty().trim()
                    if (raw.isEmpty()) return@mapNotNull null
                    val minor = MoneyFormatter.parseToMinorUnits(raw, state.currency, digits)
                        ?: return null
                    if (minor == 0L) null else ExactSplitItem(user.id, minor)
                }
                if (items.isEmpty()) null else SplitInput.Exact(items)
            }
            SplitMode.PERCENT -> {
                val items = state.participants.mapNotNull { user ->
                    val raw = state.percentTexts[user.id].orEmpty().trim()
                    if (raw.isEmpty()) return@mapNotNull null
                    val bp = parsePercentToBp(raw) ?: return null
                    if (bp == 0L) null else PercentSplitItem(user.id, bp)
                }
                if (items.isEmpty()) null else SplitInput.Percent(items)
            }
            SplitMode.SHARES -> {
                val items = state.participants.mapNotNull { user ->
                    val raw = state.shareWeightTexts[user.id].orEmpty().trim()
                    if (raw.isEmpty()) return@mapNotNull null
                    val weight = raw.toLongOrNull() ?: return null
                    if (weight == 0L) null else SharesSplitItem(user.id, weight)
                }
                if (items.isEmpty()) null else SplitInput.Shares(items)
            }
            SplitMode.ADJUSTMENT -> {
                val items = state.participants.map { user ->
                    val raw = state.adjustmentTexts[user.id].orEmpty().trim()
                    val adj = if (raw.isEmpty()) {
                        0L
                    } else {
                        MoneyFormatter.parseToMinorUnits(raw, state.currency, digits) ?: return null
                    }
                    AdjustmentSplitItem(user.id, adj)
                }
                if (items.isEmpty()) null else SplitInput.Adjustment(items)
            }
            SplitMode.ITEMIZED -> null
        }
    }

    private fun buildItemizedInput(
        state: AddEditExpenseUiState,
        digits: Int,
    ): ItemizedReceiptInput? {
        val validItems = state.itemizedLines.mapNotNull { line ->
            val name = line.name.trim()
            val amountMinor = MoneyFormatter.parseToMinorUnits(line.amountText, state.currency, digits)
            val qty = line.quantityText.trim().toLongOrNull() ?: 1L
            if (name.isEmpty() || amountMinor == null || amountMinor <= 0L || line.assignedUserIds.isEmpty()) {
                return@mapNotNull null
            }
            ItemizedLineItemInput(
                name = name,
                amountMinor = amountMinor,
                quantity = qty.coerceAtLeast(1L),
                assignedUserIds = state.participants.map { it.id }.filter { it in line.assignedUserIds },
            )
        }
        if (validItems.isEmpty()) return null
        val tax = if (state.itemizedTaxText.isBlank()) 0L
        else MoneyFormatter.parseToMinorUnits(state.itemizedTaxText, state.currency, digits) ?: return null
        val tip = if (state.itemizedTipText.isBlank()) 0L
        else MoneyFormatter.parseToMinorUnits(state.itemizedTipText, state.currency, digits) ?: return null
        val discount = if (state.itemizedDiscountText.isBlank()) 0L
        else MoneyFormatter.parseToMinorUnits(state.itemizedDiscountText, state.currency, digits) ?: return null

        return ItemizedReceiptInput(
            items = validItems,
            taxMinor = tax,
            tipMinor = tip,
            discountMinor = discount,
        )
    }

    private fun currencyDigits(code: String, currencies: List<CurrencyInfo>): Int =
        currencies.find { it.code.equals(code, ignoreCase = true) }?.minorUnits
            ?: MoneyFormatter.minorUnitDigits(code)

    private fun parsePercentToBp(input: String): Long? {
        val cleaned = input.trim().replace("%", "")
        if (cleaned.isEmpty()) return null
        return runCatching {
            BigDecimal(cleaned)
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()
    }

    private fun formatBasisPoints(bp: Long): String =
        BigDecimal.valueOf(bp).movePointLeft(2).stripTrailingZeros().toPlainString()

    override fun onCleared() {
        previewJob?.cancel()
        val unsaved = sessionReceiptUris.toList()
        if (unsaved.isNotEmpty()) {
            // Best-effort cleanup for orphaned temporary receipt files if user cancelled.
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                unsaved.forEach { receiptStorage.deleteReceipt(it) }
            }
        }
        super.onCleared()
    }

    companion object {
        fun factory(
            engine: SplitwiseEngine,
            receiptStorage: ReceiptStorage,
            expenseId: String?,
            initialGroupId: String?,
            initialFriendId: String?,
            duplicateOf: String?,
            quickText: String?,
            startRecurring: Boolean,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AddEditExpenseViewModel(
                    engine = engine,
                    receiptStorage = receiptStorage,
                    expenseId = expenseId,
                    initialGroupId = initialGroupId,
                    initialFriendId = initialFriendId,
                    duplicateOf = duplicateOf,
                    quickText = quickText,
                    startRecurring = startRecurring,
                ) as T
        }
    }
}
