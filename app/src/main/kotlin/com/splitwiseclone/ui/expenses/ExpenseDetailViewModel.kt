package com.splitwiseclone.ui.expenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.AddCommentRequest
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.ItemizedBreakdown
import com.splitwiseclone.bridge.RecurringRule
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExpenseDetailUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val currentUser: User? = null,
    val usersById: Map<String, User> = emptyMap(),
    val group: Group? = null,
    val expense: Expense? = null,
    val itemizedBreakdown: ItemizedBreakdown? = null,
    val recurringRule: RecurringRule? = null,
    val commentDraft: String = "",
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

class ExpenseDetailViewModel(
    private val engine: SplitwiseEngine,
    private val expenseId: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExpenseDetailUiState())
    val uiState: StateFlow<ExpenseDetailUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(showLoading: Boolean = _uiState.value.expense == null) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            val bootstrapResult = engine.getBootstrap()
            val expenseResult = engine.getExpense(expenseId)
            val error = expenseResult.exceptionOrNull()?.message
                ?: bootstrapResult.exceptionOrNull()?.message

            val bootstrap = bootstrapResult.getOrNull()
            val expense = expenseResult.getOrNull()

            val usersMap = buildMap {
                bootstrap?.currentUser?.let { put(it.id, it) }
                bootstrap?.friends?.forEach { put(it.user.id, it.user) }
                expense?.groupId?.let { gid ->
                    engine.getGroupDetail(gid).getOrNull()?.members?.forEach { put(it.id, it) }
                }
            }
            val group = expense?.groupId?.let { gid ->
                bootstrap?.groups?.find { it.group.id == gid }?.group
            }
            val breakdown = expense?.itemized?.let { receipt ->
                engine.previewItemized(receipt).getOrNull()
            }
            val rule = expense?.recurringRuleId?.let { ruleId ->
                engine.listRecurring().getOrNull()?.find { it.id == ruleId }
            }

            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    currentUser = bootstrap?.currentUser ?: current.currentUser,
                    usersById = if (usersMap.isNotEmpty()) usersMap else current.usersById,
                    group = group ?: current.group,
                    expense = expense ?: current.expense,
                    itemizedBreakdown = breakdown,
                    recurringRule = rule,
                    errorMessage = error,
                )
            }
        }
    }

    fun updateCommentDraft(text: String) {
        _uiState.update { it.copy(commentDraft = text) }
    }

    fun addComment(onUpdated: () -> Unit = {}) {
        val body = _uiState.value.commentDraft.trim()
        if (body.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.addComment(
                AddCommentRequest(
                    expenseId = expenseId,
                    body = body,
                    authorId = _uiState.value.currentUser?.id,
                ),
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, commentDraft = "") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not add comment.")
                    }
                },
            )
        }
    }

    fun deleteComment(commentId: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.deleteComment(expenseId, commentId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Comment deleted") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not delete comment.")
                    }
                },
            )
        }
    }

    fun deleteExpense(onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.deleteExpense(expenseId).fold(
                onSuccess = { tombstone ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            expense = tombstone,
                            statusMessage = "Expense deleted — you can restore it anytime",
                        )
                    }
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not delete expense.")
                    }
                },
            )
        }
    }

    fun restoreExpense(onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.restoreExpense(expenseId).fold(
                onSuccess = { restored ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            expense = restored,
                            statusMessage = "Expense restored",
                        )
                    }
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not restore expense.")
                    }
                },
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine, expenseId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ExpenseDetailViewModel(engine, expenseId) as T
            }
    }
}
