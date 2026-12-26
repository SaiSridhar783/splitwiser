package com.splitwiseclone.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.BudgetStatus
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.SetBudgetRequest
import com.splitwiseclone.bridge.SplitwiseEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

data class BudgetsUiState(
    val isLoading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val budgets: List<BudgetStatus> = emptyList(),
    val defaultCurrency: String = "INR",
    val currencies: List<CurrencyInfo> = emptyList(),
    val errorMessage: String? = null,
)

class BudgetsViewModel(private val engine: SplitwiseEngine) : ViewModel() {

    private val _uiState = MutableStateFlow(BudgetsUiState())
    val uiState: StateFlow<BudgetsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            engine.getBootstrap().onSuccess { boot ->
                _uiState.update {
                    it.copy(defaultCurrency = boot.settings.defaultCurrency, currencies = boot.currencies)
                }
            }
            load()
        }
    }

    fun changeMonth(by: Long) {
        _uiState.update { it.copy(month = it.month.plusMonths(by)) }
        viewModelScope.launch { load() }
    }

    fun save(
        category: ExpenseCategory?,
        amountText: String,
        currency: String,
        onSaved: () -> Unit,
    ) {
        val amount = MoneyFormatter.parseToMinorUnits(amountText, currency)
        if (amount == null || amount <= 0L) {
            _uiState.update { it.copy(errorMessage = "Enter a budget amount above 0.") }
            return
        }
        change(onSaved) { engine.setBudget(SetBudgetRequest(category, amount, currency)) }
    }

    fun delete(id: String, onDeleted: () -> Unit) {
        change(onDeleted) { engine.deleteBudget(id) }
    }

    private fun change(onDone: () -> Unit, action: suspend () -> Result<*>) {
        viewModelScope.launch {
            action().fold(
                onSuccess = {
                    load()
                    onDone()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not save the budget.") }
                },
            )
        }
    }

    private suspend fun load() {
        val result = engine.listBudgets(_uiState.value.month.toString())
        _uiState.update {
            it.copy(
                isLoading = false,
                budgets = result.getOrDefault(it.budgets),
                errorMessage = result.exceptionOrNull()?.message,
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
                override fun <T : ViewModel> create(modelClass: Class<T>): T = BudgetsViewModel(engine) as T
            }
    }
}
