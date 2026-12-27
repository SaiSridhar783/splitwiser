package com.splitwiseclone.ui.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.AddFriendRequest
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.FriendDetail
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.UpdateFriendRequest
import com.splitwiseclone.bridge.UpdateSettingsRequest
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FriendBalanceFilter(val label: String) {
    ALL("All"),
    UNSETTLED("Unsettled"),
    YOU_OWE("You owe"),
    OWES_YOU("Owes you"),
}

data class FriendsListUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val searchQuery: String = "",
    val balanceFilter: FriendBalanceFilter = FriendBalanceFilter.ALL,
    val balances: BalancesSummary? = null,
    val friends: List<FriendSummary> = emptyList(),
    val filteredFriends: List<FriendSummary> = emptyList(),
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

class FriendsListViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FriendsListUiState())
    val uiState: StateFlow<FriendsListUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(showLoading: Boolean = _uiState.value.friends.isEmpty()) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            val balancesResult = engine.getBalancesSummary()
            val friendsResult = engine.listFriends()
            val error = balancesResult.exceptionOrNull()?.message
                ?: friendsResult.exceptionOrNull()?.message
            val balances = balancesResult.getOrNull()
            val friends = friendsResult.getOrNull() ?: balances?.friendBalances.orEmpty()

            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    balances = balances ?: current.balances,
                    friends = friends,
                    filteredFriends = applyFilters(friends, current.searchQuery, current.balanceFilter),
                    errorMessage = error,
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { current ->
            current.copy(
                searchQuery = query,
                filteredFriends = applyFilters(current.friends, query, current.balanceFilter),
            )
        }
    }

    fun updateBalanceFilter(filter: FriendBalanceFilter) {
        _uiState.update { current ->
            current.copy(
                balanceFilter = filter,
                filteredFriends = applyFilters(current.friends, current.searchQuery, filter),
            )
        }
    }

    fun addFriend(
        name: String,
        email: String?,
        phone: String?,
        upiId: String?,
        avatarColor: String,
        onAdded: (String) -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Friend name is required.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.addFriend(
                AddFriendRequest(
                    name = trimmed,
                    email = email?.trim()?.takeIf { it.isNotEmpty() },
                    phone = phone?.trim()?.takeIf { it.isNotEmpty() },
                    upiId = upiId?.trim()?.takeIf { it.isNotEmpty() },
                    avatarColor = avatarColor,
                ),
            ).fold(
                onSuccess = { user ->
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Added ${user.name}") }
                    refresh(showLoading = false)
                    onAdded(user.id)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not add friend.")
                    }
                },
            )
        }
    }

    fun updateFriend(
        id: String,
        name: String,
        email: String,
        phone: String,
        upiId: String,
        avatarColor: String,
        onUpdated: () -> Unit = {},
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Friend name is required.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.updateFriend(
                UpdateFriendRequest(
                    id = id,
                    name = trimmed,
                    email = email.trim(),
                    phone = phone.trim(),
                    upiId = upiId.trim(),
                    avatarColor = avatarColor,
                ),
            ).fold(
                onSuccess = { user ->
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Updated ${user.name}") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not update friend.")
                    }
                },
            )
        }
    }

    fun removeFriend(id: String, onRemoved: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.removeFriend(id).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Friend removed") }
                    refresh(showLoading = false)
                    onRemoved()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not remove friend.")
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

    private fun applyFilters(
        friends: List<FriendSummary>,
        query: String,
        filter: FriendBalanceFilter,
    ): List<FriendSummary> {
        val q = query.trim().lowercase()
        return friends.filter { summary ->
            val user = summary.user
            val matchesQuery = q.isEmpty() ||
                user.name.lowercase().contains(q) ||
                user.email?.lowercase()?.contains(q) == true ||
                user.phone?.lowercase()?.contains(q) == true ||
                user.upiId?.lowercase()?.contains(q) == true

            val hasNonZero = summary.balancesByCurrency.any { it.amountMinor != 0L } ||
                summary.convertedNetMinor != 0L
            val matchesFilter = when (filter) {
                FriendBalanceFilter.ALL -> true
                FriendBalanceFilter.UNSETTLED -> hasNonZero
                FriendBalanceFilter.YOU_OWE -> summary.convertedNetMinor < 0L ||
                    summary.balancesByCurrency.any { it.amountMinor < 0L }
                FriendBalanceFilter.OWES_YOU -> summary.convertedNetMinor > 0L ||
                    summary.balancesByCurrency.any { it.amountMinor > 0L }
            }
            matchesQuery && matchesFilter
        }
    }

    companion object {
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    FriendsListViewModel(engine) as T
            }
    }
}

data class FriendDetailUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val currentUser: User? = null,
    val allUsersById: Map<String, User> = emptyMap(),
    val detail: FriendDetail? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
)

class FriendDetailViewModel(
    private val engine: SplitwiseEngine,
    private val friendId: String,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FriendDetailUiState())
    val uiState: StateFlow<FriendDetailUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh(showLoading: Boolean = _uiState.value.detail == null) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            val bootstrapResult = engine.getBootstrap()
            val detailResult = engine.getFriendDetail(friendId)
            val error = detailResult.exceptionOrNull()?.message
                ?: bootstrapResult.exceptionOrNull()?.message
            val bootstrap = bootstrapResult.getOrNull()
            val detail = detailResult.getOrNull()
            val usersMap = buildMap {
                bootstrap?.currentUser?.let { put(it.id, it) }
                bootstrap?.friends?.forEach { put(it.user.id, it.user) }
                detail?.user?.let { put(it.id, it) }
            }
            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    currentUser = bootstrap?.currentUser ?: current.currentUser,
                    allUsersById = if (usersMap.isNotEmpty()) usersMap else current.allUsersById,
                    detail = detail ?: current.detail,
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

    fun updateFriend(
        name: String,
        email: String,
        phone: String,
        upiId: String,
        avatarColor: String,
        onUpdated: () -> Unit = {},
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Friend name is required.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.updateFriend(
                UpdateFriendRequest(
                    id = friendId,
                    name = trimmed,
                    email = email.trim(),
                    phone = phone.trim(),
                    upiId = upiId.trim(),
                    avatarColor = avatarColor,
                ),
            ).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, statusMessage = "Friend updated") }
                    refresh(showLoading = false)
                    onUpdated()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not update friend.")
                    }
                },
            )
        }
    }

    fun removeFriend(onRemoved: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            engine.removeFriend(friendId).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false) }
                    onRemoved()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not remove friend.")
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

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine, friendId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    FriendDetailViewModel(engine, friendId) as T
            }
    }
}
