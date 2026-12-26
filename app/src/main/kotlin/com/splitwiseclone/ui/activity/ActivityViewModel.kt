package com.splitwiseclone.ui.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.ActivityItem
import com.splitwiseclone.bridge.ActivityType
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.ListActivityRequest
import com.splitwiseclone.bridge.SearchExpensesRequest
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ActivityCategoryFilter(val label: String) {
    ALL("All"),
    EXPENSES("Expenses"),
    SETTLEMENTS("Settlements"),
    GROUPS("Groups"),
    DELETED("Deleted"),
    RECURRING("Recurring"),
    ;

    fun matches(type: ActivityType): Boolean = when (this) {
        ALL -> true
        EXPENSES -> type in setOf(
            ActivityType.EXPENSE_ADDED,
            ActivityType.EXPENSE_UPDATED,
            ActivityType.EXPENSE_DELETED,
            ActivityType.EXPENSE_RESTORED,
            ActivityType.COMMENT_ADDED,
            ActivityType.COMMENT_DELETED,
        )
        SETTLEMENTS -> type in setOf(
            ActivityType.SETTLEMENT_ADDED,
            ActivityType.SETTLEMENT_UPDATED,
            ActivityType.SETTLEMENT_DELETED,
        )
        GROUPS -> type in setOf(
            ActivityType.GROUP_CREATED,
            ActivityType.GROUP_UPDATED,
            ActivityType.GROUP_ARCHIVED,
            ActivityType.GROUP_DELETED,
            ActivityType.MEMBER_ADDED,
            ActivityType.MEMBER_REMOVED,
        )
        DELETED -> type in setOf(
            ActivityType.EXPENSE_DELETED,
            ActivityType.SETTLEMENT_DELETED,
            ActivityType.GROUP_DELETED,
        )
        RECURRING -> type in setOf(
            ActivityType.RECURRING_CREATED,
            ActivityType.RECURRING_UPDATED,
            ActivityType.RECURRING_DELETED,
            ActivityType.RECURRING_GENERATED,
        )
    }
}

data class ActivityUiState(
    val isLoading: Boolean = true,
    val isRestoringId: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val items: List<ActivityItem> = emptyList(),
    val query: String = "",
    val selectedCategory: ActivityCategoryFilter = ActivityCategoryFilter.ALL,
    val selectedGroupId: String? = null,
    val selectedFriendId: String? = null,
    val groups: List<GroupSummary> = emptyList(),
    val friends: List<User> = emptyList(),
    val currentUser: User? = null,
    val restorableExpenseIds: Set<String> = emptySet(),
    val dataChangedSignal: Int = 0,
) {
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() ||
            selectedCategory != ActivityCategoryFilter.ALL ||
            selectedGroupId != null ||
            selectedFriendId != null

    fun groupName(groupId: String?): String? =
        groupId?.let { id -> groups.firstOrNull { it.group.id == id }?.group?.name }

    fun actorName(actorId: String): String {
        if (actorId.isBlank()) return "System"
        if (actorId == currentUser?.id) return "You"
        return friends.firstOrNull { it.id == actorId }?.name ?: actorId
    }
}

class ActivityViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ActivityUiState())
    val uiState: StateFlow<ActivityUiState> = _uiState.asStateFlow()

    private var hasLoadedOnce = false
    private var filterJob: Job? = null

    fun loadInitial() {
        if (hasLoadedOnce) return
        hasLoadedOnce = true
        refresh()
    }

    fun refresh() {
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            val bootstrapResult = engine.getBootstrap()
            val bootstrap = bootstrapResult.getOrNull()

            val current = _uiState.value
            val activityResult = engine.listActivity(
                ListActivityRequest(
                    groupId = current.selectedGroupId,
                    friendId = current.selectedFriendId,
                    query = current.query.trim().ifBlank { null },
                    limit = 200,
                ),
            )
            val deletedIds = engine.listExpenses(SearchExpensesRequest(includeDeleted = true))
                .getOrDefault(emptyList())
                .filter { it.isDeleted }
                .map { it.id }
                .toSet()

            activityResult.fold(
                onSuccess = { rawItems ->
                    val filtered = rawItems
                        .filter { current.selectedCategory.matches(it.activityType) }
                        .sortedByDescending { it.timestamp }
                    _uiState.update { prev ->
                        prev.copy(
                            isLoading = false,
                            errorMessage = bootstrapResult.exceptionOrNull()?.message,
                            items = filtered,
                            groups = bootstrap?.groups ?: prev.groups,
                            friends = bootstrap?.friends?.map { it.user } ?: prev.friends,
                            currentUser = bootstrap?.currentUser ?: prev.currentUser,
                            restorableExpenseIds = deletedIds,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load activity feed.",
                        )
                    }
                },
            )
        }
    }

    private fun fetchFilteredActivity() {
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val current = _uiState.value
            val activityResult = engine.listActivity(
                ListActivityRequest(
                    groupId = current.selectedGroupId,
                    friendId = current.selectedFriendId,
                    query = current.query.trim().ifBlank { null },
                    limit = 200,
                ),
            )
            val deletedIds = engine.listExpenses(SearchExpensesRequest(includeDeleted = true))
                .getOrDefault(emptyList())
                .filter { it.isDeleted }
                .map { it.id }
                .toSet()

            activityResult.fold(
                onSuccess = { rawItems ->
                    val filtered = rawItems
                        .filter { current.selectedCategory.matches(it.activityType) }
                        .sortedByDescending { it.timestamp }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            items = filtered,
                            restorableExpenseIds = deletedIds,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to filter activity.",
                        )
                    }
                },
            )
        }
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
        fetchFilteredActivity()
    }

    fun selectCategory(category: ActivityCategoryFilter) {
        _uiState.update { it.copy(selectedCategory = category) }
        fetchFilteredActivity()
    }

    fun selectGroupFilter(groupId: String?) {
        _uiState.update { it.copy(selectedGroupId = groupId) }
        fetchFilteredActivity()
    }

    fun selectFriendFilter(friendId: String?) {
        _uiState.update { it.copy(selectedFriendId = friendId) }
        fetchFilteredActivity()
    }

    fun clearFilters() {
        _uiState.update {
            it.copy(
                query = "",
                selectedCategory = ActivityCategoryFilter.ALL,
                selectedGroupId = null,
                selectedFriendId = null,
            )
        }
        fetchFilteredActivity()
    }

    fun restoreExpense(expenseId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRestoringId = expenseId, errorMessage = null) }
            engine.restoreExpense(expenseId).fold(
                onSuccess = { restored ->
                    _uiState.update {
                        it.copy(
                            isRestoringId = null,
                            restorableExpenseIds = it.restorableExpenseIds - expenseId,
                            infoMessage = "Restored \"${restored.description}\".",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                    fetchFilteredActivity()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isRestoringId = null,
                            errorMessage = err.message ?: "Failed to restore expense.",
                        )
                    }
                },
            )
        }
    }

    fun consumeDataChanged() {
        _uiState.update { it.copy(dataChangedSignal = 0) }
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
                    require(modelClass.isAssignableFrom(ActivityViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ActivityViewModel(engine) as T
                }
            }
    }
}
