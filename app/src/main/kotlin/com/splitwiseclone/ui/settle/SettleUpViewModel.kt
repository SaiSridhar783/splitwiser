package com.splitwiseclone.ui.settle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.BuildUpiUriRequest
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.GetSimplifiedDebtsRequest
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.ListSettlementsRequest
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.RecordSettlementRequest
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class SettleUpUiState(
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val isBuildingUpi: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val currentUser: User? = null,
    val allUsers: List<User> = emptyList(),
    val groups: List<GroupSummary> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val selectedGroupId: String? = null,
    val suggestedDebts: List<DebtEdge> = emptyList(),
    val fromUserId: String = "",
    val toUserId: String = "",
    val amountInput: String = "",
    val currency: String = "USD",
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val date: String = LocalDate.now().toString(),
    val note: String = "",
    val upiIdOverride: String = "",
    val upiUriPreview: String? = null,
    val recentSettlements: List<Settlement> = emptyList(),
    val pendingUpiUri: String? = null,
    val pendingShareText: String? = null,
    val settledSuccess: Boolean = false,
) {
    fun userById(userId: String): User? = allUsers.firstOrNull { it.id == userId }

    fun displayName(userId: String): String {
        val user = userById(userId)
        return when {
            user == null -> userId.ifBlank { "Unknown" }
            user.isCurrentUser || user.id == currentUser?.id -> "You"
            else -> user.name
        }
    }

    fun groupName(groupId: String?): String =
        if (groupId == null) "Non-group"
        else groups.firstOrNull { it.group.id == groupId }?.group?.name ?: "Group"

    fun matchingSuggestion(): DebtEdge? =
        suggestedDebts.firstOrNull { edge ->
            edge.fromUserId == fromUserId &&
                edge.toUserId == toUserId &&
                edge.currency.equals(currency, ignoreCase = true)
        }
}

class SettleUpViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettleUpUiState())
    val uiState: StateFlow<SettleUpUiState> = _uiState.asStateFlow()

    private var hasInitialized = false

    fun initialize(
        groupId: String? = null,
        friendId: String? = null,
        initialFromUserId: String? = null,
        initialToUserId: String? = null,
        initialAmountMinor: Long? = null,
        initialCurrency: String? = null,
    ) {
        if (hasInitialized) return
        hasInitialized = true
        loadData(
            groupId = groupId,
            friendId = friendId,
            initialFromUserId = initialFromUserId,
            initialToUserId = initialToUserId,
            initialAmountMinor = initialAmountMinor,
            initialCurrency = initialCurrency,
        )
    }

    fun refresh() {
        val current = _uiState.value
        loadData(
            groupId = current.selectedGroupId,
            friendId = null,
            initialFromUserId = current.fromUserId.ifBlank { null },
            initialToUserId = current.toUserId.ifBlank { null },
            initialAmountMinor = null,
            initialCurrency = current.currency,
            preserveForm = true,
        )
    }

    private fun loadData(
        groupId: String?,
        friendId: String?,
        initialFromUserId: String?,
        initialToUserId: String?,
        initialAmountMinor: Long?,
        initialCurrency: String?,
        preserveForm: Boolean = false,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            val bootstrapResult = engine.getBootstrap()
            val bootstrap = bootstrapResult.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Failed to load settlement data.",
                    )
                }
                return@launch
            }

            val allUsers = buildList {
                add(bootstrap.currentUser)
                addAll(bootstrap.friends.map { it.user }.filterNot { it.id == bootstrap.currentUser.id })
            }

            val debtsResult = engine.getSimplifiedDebts(
                GetSimplifiedDebtsRequest(groupId = groupId, forceSimplify = null),
            )
            val settlementsResult = engine.listSettlements(
                ListSettlementsRequest(
                    groupId = groupId,
                    friendId = friendId,
                    includeDeleted = false,
                ),
            )

            val debts = debtsResult.getOrDefault(emptyList())
            val settlements = settlementsResult.getOrDefault(emptyList())
            val loadError = debtsResult.exceptionOrNull()?.message
                ?: settlementsResult.exceptionOrNull()?.message

            val defaultCurrency = initialCurrency?.uppercase()
                ?: bootstrap.groups.firstOrNull { it.group.id == groupId }?.group?.defaultCurrency
                ?: bootstrap.settings.defaultCurrency

            val matchingFriendDebt = if (!friendId.isNullOrBlank()) {
                debts.firstOrNull {
                    (it.fromUserId == bootstrap.currentUser.id && it.toUserId == friendId) ||
                        (it.fromUserId == friendId && it.toUserId == bootstrap.currentUser.id)
                }
            } else {
                null
            }

            val resolvedFrom = when {
                !initialFromUserId.isNullOrBlank() -> initialFromUserId
                matchingFriendDebt != null -> matchingFriendDebt.fromUserId
                debts.isNotEmpty() -> debts.first().fromUserId
                else -> bootstrap.currentUser.id
            }

            val resolvedTo = when {
                !initialToUserId.isNullOrBlank() -> initialToUserId
                matchingFriendDebt != null -> matchingFriendDebt.toUserId
                !friendId.isNullOrBlank() && friendId != resolvedFrom -> friendId
                debts.isNotEmpty() && debts.first().toUserId != resolvedFrom -> debts.first().toUserId
                else -> allUsers.firstOrNull { it.id != resolvedFrom }?.id ?: ""
            }

            val resolvedCurrency = when {
                !initialCurrency.isNullOrBlank() -> initialCurrency.uppercase()
                matchingFriendDebt != null -> matchingFriendDebt.currency.uppercase()
                debts.isNotEmpty() && initialFromUserId == null && initialToUserId == null -> debts.first().currency.uppercase()
                else -> defaultCurrency.uppercase()
            }

            val resolvedAmount = when {
                initialAmountMinor != null && initialAmountMinor > 0L ->
                    MoneyFormatter.toPlainDecimal(initialAmountMinor, resolvedCurrency)
                matchingFriendDebt != null && initialAmountMinor == null ->
                    MoneyFormatter.toPlainDecimal(matchingFriendDebt.amountMinor, resolvedCurrency)
                debts.isNotEmpty() && initialFromUserId == null && initialToUserId == null ->
                    MoneyFormatter.toPlainDecimal(debts.first().amountMinor, resolvedCurrency)
                else -> ""
            }

            _uiState.update { prev ->
                val finalFrom = if (preserveForm && prev.fromUserId.isNotBlank()) prev.fromUserId else resolvedFrom
                val finalTo = if (preserveForm && prev.toUserId.isNotBlank()) prev.toUserId else resolvedTo
                val payeeUpi = allUsers.firstOrNull { it.id == finalTo }?.upiId.orEmpty()
                prev.copy(
                    isLoading = false,
                    errorMessage = loadError,
                    currentUser = bootstrap.currentUser,
                    allUsers = allUsers,
                    groups = bootstrap.groups,
                    currencies = bootstrap.currencies,
                    selectedGroupId = groupId,
                    suggestedDebts = debts,
                    recentSettlements = settlements.sortedByDescending { it.date + it.createdAt },
                    fromUserId = finalFrom,
                    toUserId = finalTo,
                    currency = if (preserveForm) prev.currency else resolvedCurrency,
                    amountInput = if (preserveForm) prev.amountInput else resolvedAmount,
                    upiIdOverride = if (preserveForm && prev.upiIdOverride.isNotBlank()) prev.upiIdOverride else payeeUpi,
                    upiUriPreview = if (preserveForm) prev.upiUriPreview else null,
                )
            }
        }
    }

    fun selectSuggestion(edge: DebtEdge) {
        val payeeUpi = _uiState.value.userById(edge.toUserId)?.upiId.orEmpty()
        _uiState.update {
            it.copy(
                selectedGroupId = edge.groupId ?: it.selectedGroupId,
                fromUserId = edge.fromUserId,
                toUserId = edge.toUserId,
                currency = edge.currency.uppercase(),
                amountInput = MoneyFormatter.toPlainDecimal(edge.amountMinor, edge.currency),
                upiIdOverride = payeeUpi,
                upiUriPreview = null,
                errorMessage = null,
                infoMessage = "Filled suggested payment.",
            )
        }
    }

    fun selectGroup(groupId: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(selectedGroupId = groupId, errorMessage = null) }
            val debtsResult = engine.getSimplifiedDebts(
                GetSimplifiedDebtsRequest(groupId = groupId, forceSimplify = null),
            )
            val settlementsResult = engine.listSettlements(
                ListSettlementsRequest(groupId = groupId, includeDeleted = false),
            )
            _uiState.update { prev ->
                prev.copy(
                    suggestedDebts = debtsResult.getOrDefault(prev.suggestedDebts),
                    recentSettlements = settlementsResult
                        .getOrDefault(prev.recentSettlements)
                        .sortedByDescending { it.date + it.createdAt },
                    errorMessage = debtsResult.exceptionOrNull()?.message
                        ?: settlementsResult.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun selectFromUser(userId: String) {
        _uiState.update { state ->
            val nextTo = if (state.toUserId == userId) state.fromUserId else state.toUserId
            val nextPayeeUpi = if (nextTo != state.toUserId) {
                state.userById(nextTo)?.upiId.orEmpty()
            } else {
                state.upiIdOverride
            }
            state.copy(
                fromUserId = userId,
                toUserId = nextTo,
                upiIdOverride = nextPayeeUpi,
                upiUriPreview = null,
                errorMessage = null,
            )
        }
    }

    fun selectToUser(userId: String) {
        _uiState.update { state ->
            val nextFrom = if (state.fromUserId == userId) state.toUserId else state.fromUserId
            val nextPayeeUpi = state.userById(userId)?.upiId.orEmpty()
            state.copy(
                fromUserId = nextFrom,
                toUserId = userId,
                upiIdOverride = nextPayeeUpi,
                upiUriPreview = null,
                errorMessage = null,
            )
        }
    }

    fun swapPayers() {
        _uiState.update { state ->
            val newTo = state.fromUserId
            val newFrom = state.toUserId
            state.copy(
                fromUserId = newFrom,
                toUserId = newTo,
                upiIdOverride = state.userById(newTo)?.upiId.orEmpty(),
                upiUriPreview = null,
            )
        }
    }

    fun updateAmount(input: String) {
        _uiState.update { it.copy(amountInput = input, upiUriPreview = null, errorMessage = null) }
    }

    fun fillFullSuggestedAmount() {
        val edge = _uiState.value.matchingSuggestion() ?: return
        _uiState.update {
            it.copy(
                amountInput = MoneyFormatter.toPlainDecimal(edge.amountMinor, edge.currency),
                upiUriPreview = null,
                errorMessage = null,
            )
        }
    }

    fun selectCurrency(currencyCode: String) {
        _uiState.update {
            it.copy(
                currency = currencyCode.uppercase(),
                upiUriPreview = null,
                errorMessage = null,
            )
        }
    }

    fun selectPaymentMethod(method: PaymentMethod) {
        _uiState.update { it.copy(paymentMethod = method, errorMessage = null) }
    }

    fun updateDate(dateIso: String) {
        _uiState.update { it.copy(date = dateIso, errorMessage = null) }
    }

    fun updateNote(note: String) {
        _uiState.update { it.copy(note = note, upiUriPreview = null) }
    }

    fun updateUpiId(upiId: String) {
        _uiState.update { it.copy(upiIdOverride = upiId, upiUriPreview = null, errorMessage = null) }
    }

    fun buildUpiLink(shareAfter: Boolean) {
        val state = _uiState.value
        val upiId = state.upiIdOverride.trim()
        if (upiId.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Enter the payee's UPI ID (e.g. name@upi).") }
            return
        }
        val amountMinor = MoneyFormatter.parseToMinorUnits(state.amountInput, state.currency)
        if (amountMinor == null || amountMinor <= 0L) {
            _uiState.update { it.copy(errorMessage = "Enter a valid positive amount before paying.") }
            return
        }
        val payeeName = state.userById(state.toUserId)?.name ?: state.displayName(state.toUserId)

        viewModelScope.launch {
            _uiState.update { it.copy(isBuildingUpi = true, errorMessage = null) }
            val result = engine.buildUpiUri(
                BuildUpiUriRequest(
                    payeeUpiId = upiId,
                    payeeName = payeeName,
                    amountMinor = amountMinor,
                    currency = state.currency,
                    note = state.note.trim().ifBlank { "Splitwiser settlement" },
                ),
            )
            result.fold(
                onSuccess = { response ->
                    _uiState.update {
                        it.copy(
                            isBuildingUpi = false,
                            upiUriPreview = response.uri,
                            pendingUpiUri = if (!shareAfter) response.uri else null,
                            pendingShareText = if (shareAfter) response.uri else null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBuildingUpi = false,
                            errorMessage = err.message ?: "Failed to build UPI link.",
                        )
                    }
                },
            )
        }
    }

    fun submitSettlement() {
        val state = _uiState.value
        if (state.fromUserId.isBlank() || state.toUserId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Select both who paid and who received.") }
            return
        }
        if (state.fromUserId == state.toUserId) {
            _uiState.update { it.copy(errorMessage = "Payer and payee must be different people.") }
            return
        }
        val amountMinor = MoneyFormatter.parseToMinorUnits(state.amountInput, state.currency)
        if (amountMinor == null || amountMinor <= 0L) {
            _uiState.update { it.copy(errorMessage = "Enter a valid amount greater than zero.") }
            return
        }
        val dateValid = runCatching { LocalDate.parse(state.date) }.isSuccess
        if (!dateValid) {
            _uiState.update { it.copy(errorMessage = "Select a valid date (YYYY-MM-DD).") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val result = engine.recordSettlement(
                RecordSettlementRequest(
                    groupId = state.selectedGroupId,
                    fromUserId = state.fromUserId,
                    toUserId = state.toUserId,
                    amountMinor = amountMinor,
                    currency = state.currency,
                    paymentMethod = state.paymentMethod,
                    date = state.date,
                    note = state.note.trim().ifBlank { null },
                ),
            )
            result.fold(
                onSuccess = { recorded ->
                    val debts = engine.getSimplifiedDebts(
                        GetSimplifiedDebtsRequest(groupId = state.selectedGroupId, forceSimplify = null),
                    ).getOrDefault(state.suggestedDebts)
                    val settlements = engine.listSettlements(
                        ListSettlementsRequest(groupId = state.selectedGroupId, includeDeleted = false),
                    ).getOrDefault(state.recentSettlements + recorded)
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            suggestedDebts = debts,
                            recentSettlements = settlements.sortedByDescending { s -> s.date + s.createdAt },
                            infoMessage = "Recorded ${MoneyFormatter.format(recorded.amountMinor, recorded.currency)}.",
                            settledSuccess = true,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.message ?: "Failed to record settlement.",
                        )
                    }
                },
            )
        }
    }

    fun deleteSettlement(id: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            engine.deleteSettlement(id).fold(
                onSuccess = {
                    val state = _uiState.value
                    val debts = engine.getSimplifiedDebts(
                        GetSimplifiedDebtsRequest(groupId = state.selectedGroupId, forceSimplify = null),
                    ).getOrDefault(state.suggestedDebts)
                    val settlements = engine.listSettlements(
                        ListSettlementsRequest(groupId = state.selectedGroupId, includeDeleted = false),
                    ).getOrDefault(state.recentSettlements.filterNot { it.id == id })
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            suggestedDebts = debts,
                            recentSettlements = settlements.sortedByDescending { s -> s.date + s.createdAt },
                            infoMessage = "Settlement deleted.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.message ?: "Failed to delete settlement.",
                        )
                    }
                },
            )
        }
    }

    fun consumePendingUpiUri() {
        _uiState.update { it.copy(pendingUpiUri = null) }
    }

    fun consumePendingShareText() {
        _uiState.update { it.copy(pendingShareText = null) }
    }

    fun consumeSettledSuccess() {
        _uiState.update { it.copy(settledSuccess = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearInfo() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SettleUpViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SettleUpViewModel(engine) as T
                }
            }
    }
}
