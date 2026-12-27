package com.splitwiseclone.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.CreateGroupRequest
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.GroupDetail
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.GroupTotals
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.RecurringRule
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.SplitwiseEngineException
import com.splitwiseclone.bridge.UpdateGroupRequest
import com.splitwiseclone.bridge.UpdateSettingsRequest
import com.splitwiseclone.bridge.User
import com.splitwiseclone.bridge.findOrAddPerson
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GroupsListUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val showArchived: Boolean = false,
    val currentUser: User? = null,
    val defaultCurrency: String = "INR",
    val balances: BalancesSummary? = null,
    /** Archived ones too. */
    val groups: List<GroupSummary> = emptyList(),
    val friends: List<FriendSummary> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val upcoming: List<RecurringRule> = emptyList(),
    val quickText: String = "",
    val errorMessage: String? = null,
    val statusMessage: String? = null,
) {
    val isBrandNew: Boolean get() = !isLoading && friends.isEmpty() && groups.isEmpty()

    /** Groups with something to settle come first. */
    val shownGroups: List<GroupSummary>
        get() = groups.filter { showArchived || !it.group.isArchived }
            .sortedWith(compareBy({ it.group.isArchived }, { it.yourBalancesByCurrency.isEmpty() }))
}

class GroupsListViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(GroupsListUiState())
    val uiState: StateFlow<GroupsListUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(showLoading: Boolean = _uiState.value.groups.isEmpty()) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            val today = LocalDate.now()
            // Add any bills that came due first, so the balances below include them.
            engine.generateDueRecurring(today.toString())
            val bootstrapResult = engine.getBootstrap()
            val groupsResult = engine.listGroups(includeArchived = true)
            val rules = engine.listRecurring()

            val error = bootstrapResult.exceptionOrNull()?.message
                ?: groupsResult.exceptionOrNull()?.message

            val bootstrap = bootstrapResult.getOrNull()
            val groups = groupsResult.getOrNull() ?: bootstrap?.groups.orEmpty()

            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    currentUser = bootstrap?.currentUser ?: current.currentUser,
                    defaultCurrency = bootstrap?.settings?.defaultCurrency ?: current.defaultCurrency,
                    balances = bootstrap?.balances ?: current.balances,
                    friends = bootstrap?.friends ?: current.friends,
                    currencies = bootstrap?.currencies ?: current.currencies,
                    groups = groups,
                    upcoming = rules.getOrDefault(current.upcoming)
                        .filter { it.active && it.nextDueDate <= today.plusDays(31).toString() }
                        .sortedBy { it.nextDueDate },
                    errorMessage = error,
                )
            }
        }
    }

    fun toggleShowArchived() {
        _uiState.update { it.copy(showArchived = !it.showArchived) }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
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

    fun createGroup(
        name: String,
        groupType: GroupType,
        memberIds: List<String>,
        newPeople: List<String>,
        simplifyDebts: Boolean,
        defaultSplitMode: SplitMode,
        defaultCurrency: String,
        onCreated: (String) -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please enter a group name.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val currentUserId = _uiState.value.currentUser?.id
            val fullMembers = buildList {
                if (currentUserId != null) add(currentUserId)
                addAll(memberIds)
                newPeople.forEach { person ->
                    val added = engine.findOrAddPerson(person, _uiState.value.friends.map { it.user }).getOrElse { err ->
                        _uiState.update {
                            it.copy(isBusy = false, errorMessage = err.message ?: "Could not add $person.")
                        }
                        return@launch
                    }
                    add(added.id)
                }
            }.distinct()
            val result = engine.createGroup(
                CreateGroupRequest(
                    name = trimmed,
                    groupType = groupType,
                    memberIds = fullMembers,
                    simplifyDebts = simplifyDebts,
                    defaultSplitMode = defaultSplitMode,
                    defaultCurrency = defaultCurrency,
                ),
            )
            result.fold(
                onSuccess = { group ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Created \"${group.name}\"",
                        )
                    }
                    refresh(showLoading = false)
                    onCreated(group.id)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Failed to create group.")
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
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    GroupsListViewModel(engine) as T
            }
    }
}

data class GroupDetailUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val currentUser: User? = null,
    val detail: GroupDetail? = null,
    val allFriends: List<FriendSummary> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    /** The month the totals are for, as `YYYY-MM`, or null for all of them. */
    val totalsMonth: String? = null,
    val totals: List<GroupTotals> = emptyList(),
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val isDeleted: Boolean = false,
)

class GroupDetailViewModel(
    private val engine: SplitwiseEngine,
    private val groupId: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(GroupDetailUiState())
    val uiState: StateFlow<GroupDetailUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(showLoading: Boolean = _uiState.value.detail == null) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            val bootstrapResult = engine.getBootstrap()
            val detailResult = engine.getGroupDetail(groupId)
            val totals = engine.getGroupTotals(groupId, _uiState.value.totalsMonth)
            // Deleted on another device, or somebody took you out of it.
            val isGone = (detailResult.exceptionOrNull() as? SplitwiseEngineException)?.code == "not_found"
            val error = if (isGone) {
                "This group is not on this phone any more."
            } else {
                detailResult.exceptionOrNull()?.message ?: bootstrapResult.exceptionOrNull()?.message
            }
            val bootstrap = bootstrapResult.getOrNull()
            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    currentUser = bootstrap?.currentUser ?: current.currentUser,
                    allFriends = bootstrap?.friends ?: current.allFriends,
                    currencies = bootstrap?.currencies ?: current.currencies,
                    detail = if (isGone) null else detailResult.getOrNull() ?: current.detail,
                    totals = totals.getOrDefault(current.totals),
                    errorMessage = error,
                )
            }
        }
    }

    fun showInOneCurrency(isOn: Boolean, onChanged: () -> Unit) {
        viewModelScope.launch {
            engine.updateSettings(UpdateSettingsRequest(singleCurrency = isOn)).onSuccess {
                refresh()
                onChanged()
            }
        }
    }

    fun showTotalsFor(month: String?) {
        viewModelScope.launch {
            engine.getGroupTotals(groupId, month).onSuccess { totals ->
                _uiState.update { it.copy(totalsMonth = month, totals = totals) }
            }
        }
    }

    fun toggleSimplifyDebts(enabled: Boolean, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.updateGroup(
                UpdateGroupRequest(
                    id = groupId,
                    simplifyDebts = enabled,
                ),
            ).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = if (enabled) "Debts simplified" else "Showing every debt as it was made",
                        )
                    }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not update simplify debts.")
                    }
                },
            )
        }
    }

    fun updateGroup(
        name: String,
        groupType: GroupType,
        simplifyDebts: Boolean,
        defaultSplitMode: SplitMode,
        defaultCurrency: String,
        onUpdated: () -> Unit = {},
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Group name cannot be empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.updateGroup(
                UpdateGroupRequest(
                    id = groupId,
                    name = trimmed,
                    groupType = groupType,
                    simplifyDebts = simplifyDebts,
                    defaultSplitMode = defaultSplitMode,
                    defaultCurrency = defaultCurrency,
                ),
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Group updated") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not update group.")
                    }
                },
            )
        }
    }

    fun archiveGroup(archived: Boolean, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.archiveGroup(groupId, archived).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = if (archived) "Group archived" else "Group unarchived",
                        )
                    }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not update archive status.")
                    }
                },
            )
        }
    }

    fun deleteGroup(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.deleteGroup(groupId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, isDeleted = true) }
                    onDeleted()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not delete group.")
                    }
                },
            )
        }
    }

    /** Adds someone who may not be a friend yet. */
    fun addPerson(name: String, onUpdated: () -> Unit = {}) {
        val state = _uiState.value
        if (state.detail?.members.orEmpty().any { it.name.equals(name, ignoreCase = true) }) {
            _uiState.update {
                it.copy(errorMessage = "$name is already in this group. Add a surname to tell them apart.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.findOrAddPerson(name, state.allFriends.map { it.user }).fold(
                onSuccess = { addMember(it.id, onUpdated) },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not add $name.")
                    }
                },
            )
        }
    }

    fun addMember(userId: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.addGroupMember(groupId, userId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Member added") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not add member.")
                    }
                },
            )
        }
    }

    fun removeMember(userId: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.removeGroupMember(groupId, userId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Member removed") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not remove member.")
                    }
                },
            )
        }
    }

    fun restoreExpense(expenseId: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.restoreExpense(expenseId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Expense restored") }
                    refresh(showLoading = false)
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

    fun deleteSettlement(settlementId: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.deleteSettlement(settlementId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Settlement removed") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not delete settlement.")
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
        fun factory(engine: SplitwiseEngine, groupId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    GroupDetailViewModel(engine, groupId) as T
            }
    }
}
