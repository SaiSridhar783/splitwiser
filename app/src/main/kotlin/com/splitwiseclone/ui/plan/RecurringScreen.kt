package com.splitwiseclone.ui.plan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.RecurringRule
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.UpdateRecurringRequest
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.CategoryBadge
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.EmptyStateView
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.cardItems
import com.splitwiseclone.ui.components.dueIn
import com.splitwiseclone.ui.theme.tabular
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

fun frequencyLabel(frequency: RecurrenceFrequency): String = when (frequency) {
    RecurrenceFrequency.DAILY -> "Daily"
    RecurrenceFrequency.WEEKLY -> "Weekly"
    RecurrenceFrequency.BIWEEKLY -> "Every 2 weeks"
    RecurrenceFrequency.MONTHLY -> "Monthly"
    RecurrenceFrequency.YEARLY -> "Yearly"
}

data class RecurringUiState(
    val isLoading: Boolean = true,
    val rules: List<RecurringRule> = emptyList(),
    val groupNames: Map<String, String> = emptyMap(),
    val message: String? = null,
    val errorMessage: String? = null,
)

class RecurringViewModel(private val engine: SplitwiseEngine) : ViewModel() {

    private val _uiState = MutableStateFlow(RecurringUiState())
    val uiState: StateFlow<RecurringUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun setActive(rule: RecurringRule, active: Boolean, onChanged: () -> Unit) {
        val message = if (active) "${rule.description} resumed" else "${rule.description} paused"
        change(message, onChanged) { engine.updateRecurring(UpdateRecurringRequest(id = rule.id, active = active)) }
    }

    fun delete(rule: RecurringRule, onChanged: () -> Unit) {
        change("${rule.description} will no longer repeat", onChanged) { engine.deleteRecurring(rule.id) }
    }

    private fun change(message: String, onChanged: () -> Unit, action: suspend () -> Result<*>) {
        viewModelScope.launch {
            action().fold(
                onSuccess = {
                    load()
                    _uiState.update { it.copy(message = message) }
                    onChanged()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not update this bill.") }
                },
            )
        }
    }

    private suspend fun load() {
        val rules = engine.listRecurring()
        val groups = engine.listGroups(includeArchived = true)
        _uiState.update { current ->
            current.copy(
                isLoading = false,
                rules = rules.getOrNull()?.sortedBy { it.nextDueDate } ?: current.rules,
                groupNames = groups.getOrNull()?.associate { it.group.id to it.group.name } ?: current.groupNames,
                errorMessage = (rules.exceptionOrNull() ?: groups.exceptionOrNull())?.message,
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    companion object {
        fun factory(engine: SplitwiseEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = RecurringViewModel(engine) as T
            }
    }
}

/** A repeating bill and when it comes round next. */
@Composable
fun RecurringRow(
    rule: RecurringRule,
    context: String?,
    onClick: (() -> Unit)? = null,
    showFrequency: Boolean = true,
    menu: (@Composable () -> Unit)? = null,
) {
    ListRow(
        title = rule.description,
        subtitle = listOfNotNull(
            if (rule.active) dueIn(rule.nextDueDate) else "Paused",
            frequencyLabel(rule.frequency).takeIf { showFrequency },
            context,
        ).joinToString(" · "),
        onClick = onClick,
        leading = { CategoryBadge(rule.category) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = MoneyFormatter.format(rule.totalMinor, rule.currency),
                    style = MaterialTheme.typography.titleSmall.tabular,
                )
                menu?.invoke()
            }
        },
    )
}

@Composable
fun RecurringScreen(
    container: AppContainer,
    refreshVersion: Int,
    onNavigateBack: () -> Unit,
    onAddRecurring: () -> Unit,
    onDataChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: RecurringViewModel = viewModel(
        factory = remember(container.engine) { RecurringViewModel.factory(container.engine) },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var toDelete by remember { mutableStateOf<RecurringRule?>(null) }

    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) vm.refresh()
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            AppTopBar(title = "Recurring bills", onBack = onNavigateBack) {
                IconButton(onClick = onAddRecurring) {
                    Icon(Icons.Default.Add, contentDescription = "Add recurring bill")
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            ) {
                state.errorMessage?.let { message ->
                    item(key = "error") {
                        ErrorBanner(message, onRetry = vm::refresh, onDismiss = vm::clearError)
                    }
                }
                if (state.rules.isEmpty() && !state.isLoading) {
                    item(key = "empty") {
                        EmptyStateView(
                            icon = Icons.Default.Repeat,
                            title = "Bills that add themselves",
                            subtitle = "Rent, internet, a shared subscription: set it up once and it is split " +
                                "again every time it comes due.",
                            actionLabel = "Add a recurring bill",
                            onAction = onAddRecurring,
                        )
                    }
                }
                val (active, paused) = state.rules.partition { it.active }
                listOf("Active" to active, "Paused" to paused).forEach { (title, rules) ->
                    if (rules.isNotEmpty()) {
                        item(key = title) { SectionHeader(title) }
                        cardItems(rules, key = { it.id }) { rule ->
                            RecurringRow(
                                rule = rule,
                                context = rule.groupId?.let(state.groupNames::get),
                                menu = {
                                    RuleMenu(
                                        rule = rule,
                                        onToggle = { vm.setActive(rule, !rule.active, onDataChanged) },
                                        onDelete = { toDelete = rule },
                                    )
                                },
                            )
                        }
                    }
                }
            }
            if (state.isLoading) BusyIndicator()
        }
    }

    toDelete?.let { rule ->
        ConfirmDeleteDialog(
            title = "Stop repeating ${rule.description}?",
            message = "Expenses it has already added stay where they are.",
            confirmLabel = "Stop repeating",
            onConfirm = {
                vm.delete(rule, onDataChanged)
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun RuleMenu(rule: RecurringRule, onToggle: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Options for ${rule.description}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(if (rule.active) "Pause" else "Resume") },
                leadingIcon = { Icon(if (rule.active) Icons.Default.Pause else Icons.Default.PlayArrow, null) },
                onClick = {
                    open = false
                    onToggle()
                },
            )
            DropdownMenuItem(
                text = { Text("Stop repeating") },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}
