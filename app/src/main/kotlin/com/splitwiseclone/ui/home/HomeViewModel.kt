package com.splitwiseclone.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.BudgetStatus
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.RecurringRule
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

data class HomeUiState(
    val isLoading: Boolean = true,
    val currentUser: User? = null,
    val balances: BalancesSummary? = null,
    val friends: List<FriendSummary> = emptyList(),
    val hasGroups: Boolean = false,
    val openBalances: List<FriendSummary> = emptyList(),
    val upcoming: List<RecurringRule> = emptyList(),
    val budget: BudgetStatus? = null,
    val recent: List<Expense> = emptyList(),
    val groupNames: Map<String, String> = emptyMap(),
    val quickText: String = "",
    val errorMessage: String? = null,
) {
    val usersById: Map<String, User>
        get() = (friends.map { it.user } + listOfNotNull(currentUser)).associateBy { it.id }

    val isBrandNew: Boolean
        get() = !isLoading && friends.isEmpty() && !hasGroups && recent.isEmpty()
}

class HomeViewModel(private val engine: SplitwiseEngine) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val today = LocalDate.now()
            // Add any bills that came due first, so the balances below include them.
            engine.generateDueRecurring(today.toString())
            val bootstrap = engine.getBootstrap()
            val rules = engine.listRecurring()
            val budgets = engine.listBudgets(YearMonth.from(today).toString())
            val expenses = engine.listExpenses()
            val error = listOf(bootstrap, rules, budgets, expenses)
                .firstNotNullOfOrNull { it.exceptionOrNull() }

            _uiState.update { current ->
                val boot = bootstrap.getOrNull()
                val friends = boot?.friends ?: current.friends
                val horizon = today.plusDays(31).toString()
                current.copy(
                    isLoading = false,
                    currentUser = boot?.currentUser ?: current.currentUser,
                    balances = boot?.balances ?: current.balances,
                    friends = friends,
                    hasGroups = boot?.groups?.isNotEmpty() ?: current.hasGroups,
                    groupNames = boot?.groups?.associate { it.group.id to it.group.name } ?: current.groupNames,
                    openBalances = friends
                        .filter { friend -> friend.balancesByCurrency.any { it.amountMinor != 0L } }
                        .sortedByDescending { abs(it.convertedNetMinor) },
                    upcoming = rules.getOrDefault(current.upcoming)
                        .filter { it.active && it.nextDueDate <= horizon }
                        .sortedBy { it.nextDueDate },
                    budget = budgets.getOrNull()?.firstOrNull(),
                    recent = expenses.getOrNull()?.take(5) ?: current.recent,
                    errorMessage = error?.let { it.message ?: "Could not load your balances." },
                )
            }
        }
    }

    fun updateQuickText(text: String) {
        _uiState.update { it.copy(quickText = text) }
    }

    fun loadSampleData(onLoaded: () -> Unit) {
        viewModelScope.launch {
            engine.loadSampleData().fold(
                onSuccess = {
                    refresh()
                    onLoaded()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not load the sample data.") }
                },
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(engine) as T
            }
    }
}
