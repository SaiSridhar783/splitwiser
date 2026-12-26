package com.splitwiseclone.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.SearchExpensesRequest
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val query: String = "",
    val selectedGroupId: String? = null,
    val selectedFriendId: String? = null,
    val selectedCategory: ExpenseCategory? = null,
    val selectedCurrency: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val minAmountInput: String = "",
    val maxAmountInput: String = "",
    val includeDeleted: Boolean = false,
    val showFilters: Boolean = false,
    val results: List<Expense> = emptyList(),
    val groups: List<GroupSummary> = emptyList(),
    val friends: List<User> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val defaultCurrency: String = "INR",
    val currentUserId: String = "",
) {
    val activeFilterCount: Int
        get() = listOf(
            selectedGroupId != null,
            selectedFriendId != null,
            selectedCategory != null,
            selectedCurrency != null,
            !startDate.isNullOrBlank(),
            !endDate.isNullOrBlank(),
            minAmountInput.isNotBlank(),
            maxAmountInput.isNotBlank(),
            includeDeleted,
        ).count { it }

    fun groupName(groupId: String?): String? =
        groupId?.let { id -> groups.firstOrNull { it.group.id == id }?.group?.name }

    fun totalsByCurrency(): List<Pair<String, Long>> =
        results
            .filterNot { it.isDeleted }
            .groupBy { it.currency.uppercase() }
            .map { (currency, list) -> currency to list.sumOf { it.totalMinor } }
            .sortedByDescending { it.second }

    fun yourNetForExpense(expense: Expense): Long {
        if (currentUserId.isBlank()) return 0L
        val paid = expense.payers.filter { it.userId == currentUserId }.sumOf { it.paidMinor }
        val owed = expense.shares.filter { it.userId == currentUserId }.sumOf { it.owedMinor }
        return paid - owed
    }
}

class SearchViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var hasInitialized = false
    private var searchJob: Job? = null

    fun initialize(initialGroupId: String? = null, initialFriendId: String? = null) {
        if (hasInitialized) return
        hasInitialized = true
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    selectedGroupId = initialGroupId,
                    selectedFriendId = initialFriendId,
                    showFilters = initialGroupId != null || initialFriendId != null,
                )
            }
            engine.getBootstrap().getOrNull()?.let { bootstrap ->
                _uiState.update {
                    it.copy(
                        groups = bootstrap.groups,
                        friends = bootstrap.friends.map { f -> f.user },
                        currencies = bootstrap.currencies,
                        defaultCurrency = bootstrap.settings.defaultCurrency,
                        currentUserId = bootstrap.currentUser.id,
                    )
                }
            }
            executeSearchInternal()
        }
    }

    fun executeSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch { executeSearchInternal() }
    }

    private suspend fun executeSearchInternal() {
        val state = _uiState.value
        val filterCurrency = state.selectedCurrency ?: state.defaultCurrency

        val minMinor = if (state.minAmountInput.isNotBlank()) {
            val parsed = MoneyFormatter.parseToMinorUnits(state.minAmountInput, filterCurrency)
            if (parsed == null || parsed < 0L) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "Enter a valid minimum amount.")
                }
                return
            }
            parsed
        } else {
            null
        }

        val maxMinor = if (state.maxAmountInput.isNotBlank()) {
            val parsed = MoneyFormatter.parseToMinorUnits(state.maxAmountInput, filterCurrency)
            if (parsed == null || parsed < 0L) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "Enter a valid maximum amount.")
                }
                return
            }
            parsed
        } else {
            null
        }

        if (minMinor != null && maxMinor != null && minMinor > maxMinor) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = "Minimum amount cannot exceed maximum amount.")
            }
            return
        }

        if (!state.startDate.isNullOrBlank() && !state.endDate.isNullOrBlank() && state.startDate > state.endDate) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = "Start date cannot be after end date.")
            }
            return
        }

        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        val result = engine.searchExpenses(
            SearchExpensesRequest(
                query = state.query.trim().ifBlank { null },
                groupId = state.selectedGroupId,
                friendId = state.selectedFriendId,
                category = state.selectedCategory,
                currency = state.selectedCurrency,
                startDate = state.startDate?.ifBlank { null },
                endDate = state.endDate?.ifBlank { null },
                minAmountMinor = minMinor,
                maxAmountMinor = maxMinor,
                includeDeleted = state.includeDeleted,
            ),
        )
        result.fold(
            onSuccess = { list ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        results = list.sortedByDescending { e -> e.date + e.createdAt },
                        errorMessage = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Search failed.",
                    )
                }
            },
        )
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
        executeSearch()
    }

    fun selectGroup(groupId: String?) {
        _uiState.update { it.copy(selectedGroupId = groupId) }
        executeSearch()
    }

    fun selectFriend(friendId: String?) {
        _uiState.update { it.copy(selectedFriendId = friendId) }
        executeSearch()
    }

    fun selectCategory(category: ExpenseCategory?) {
        _uiState.update { it.copy(selectedCategory = category) }
        executeSearch()
    }

    fun selectCurrency(currency: String?) {
        _uiState.update { it.copy(selectedCurrency = currency?.uppercase()) }
        executeSearch()
    }

    fun updateStartDate(dateIso: String?) {
        _uiState.update { it.copy(startDate = dateIso?.ifBlank { null }) }
    }

    fun updateEndDate(dateIso: String?) {
        _uiState.update { it.copy(endDate = dateIso?.ifBlank { null }) }
    }

    fun updateMinAmount(input: String) {
        _uiState.update { it.copy(minAmountInput = input) }
    }

    fun updateMaxAmount(input: String) {
        _uiState.update { it.copy(maxAmountInput = input) }
    }

    fun toggleIncludeDeleted(include: Boolean) {
        _uiState.update { it.copy(includeDeleted = include) }
        executeSearch()
    }

    fun toggleFiltersExpanded() {
        _uiState.update { it.copy(showFilters = !it.showFilters) }
    }

    fun clearFilters() {
        _uiState.update {
            it.copy(
                query = "",
                selectedGroupId = null,
                selectedFriendId = null,
                selectedCategory = null,
                selectedCurrency = null,
                startDate = null,
                endDate = null,
                minAmountInput = "",
                maxAmountInput = "",
                includeDeleted = false,
                errorMessage = null,
            )
        }
        executeSearch()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SearchViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SearchViewModel(engine) as T
                }
            }
    }
}
