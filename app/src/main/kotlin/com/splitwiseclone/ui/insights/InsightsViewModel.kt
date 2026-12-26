package com.splitwiseclone.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExportCsvRequest
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.GetInsightsRequest
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.InsightsResponse
import com.splitwiseclone.bridge.SplitwiseEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class InsightsDatePreset(val label: String) {
    ALL_TIME("All time"),
    THIS_MONTH("This month"),
    LAST_3_MONTHS("3 months"),
    THIS_YEAR("This year"),
}

enum class CsvExportAction {
    SHARE,
    SAVE_SAF,
}

data class InsightsUiState(
    val isLoading: Boolean = true,
    val isExporting: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val selectedGroupId: String? = null,
    val selectedCurrency: String = "USD",
    val selectedPreset: InsightsDatePreset = InsightsDatePreset.ALL_TIME,
    val startDate: String? = null,
    val endDate: String? = null,
    val trendShowsTotal: Boolean = false,
    val groups: List<GroupSummary> = emptyList(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val insights: InsightsResponse? = null,
    val pendingCsvExport: ExportFileResponse? = null,
    val pendingCsvAction: CsvExportAction? = null,
) {
    fun groupLabel(): String =
        if (selectedGroupId == null) "All groups"
        else groups.firstOrNull { it.group.id == selectedGroupId }?.group?.name ?: "Group"
}

class InsightsViewModel(
    private val engine: SplitwiseEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(InsightsUiState())
    val uiState: StateFlow<InsightsUiState> = _uiState.asStateFlow()

    private var hasInitialized = false

    fun initialize(initialGroupId: String? = null) {
        if (hasInitialized) return
        hasInitialized = true
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, selectedGroupId = initialGroupId) }

            val bootstrapResult = engine.getBootstrap()
            val bootstrap = bootstrapResult.getOrNull()
            val defaultCurrency = bootstrap?.groups
                ?.firstOrNull { it.group.id == initialGroupId }
                ?.group
                ?.defaultCurrency
                ?: bootstrap?.settings?.defaultCurrency
                ?: "USD"

            _uiState.update {
                it.copy(
                    groups = bootstrap?.groups ?: emptyList(),
                    currencies = bootstrap?.currencies ?: emptyList(),
                    selectedCurrency = defaultCurrency.uppercase(),
                )
            }
            fetchInsights()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            engine.getBootstrap().getOrNull()?.let { bootstrap ->
                _uiState.update {
                    it.copy(
                        groups = bootstrap.groups,
                        currencies = bootstrap.currencies,
                    )
                }
            }
            fetchInsights()
        }
    }

    private suspend fun fetchInsights() {
        val current = _uiState.value
        val result = engine.getInsights(
            GetInsightsRequest(
                groupId = current.selectedGroupId,
                currency = current.selectedCurrency,
                startDate = current.startDate,
                endDate = current.endDate,
            ),
        )
        result.fold(
            onSuccess = { response ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        insights = response,
                        errorMessage = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Failed to load insights.",
                    )
                }
            },
        )
    }

    fun selectGroup(groupId: String?) {
        _uiState.update { it.copy(selectedGroupId = groupId, isLoading = true) }
        viewModelScope.launch { fetchInsights() }
    }

    fun selectCurrency(currency: String) {
        _uiState.update { it.copy(selectedCurrency = currency.uppercase(), isLoading = true) }
        viewModelScope.launch { fetchInsights() }
    }

    fun applyPreset(preset: InsightsDatePreset) {
        val today = LocalDate.now()
        val (start, end) = when (preset) {
            InsightsDatePreset.ALL_TIME -> null to null
            InsightsDatePreset.THIS_MONTH -> today.withDayOfMonth(1).toString() to today.toString()
            InsightsDatePreset.LAST_3_MONTHS -> today.minusMonths(3).toString() to today.toString()
            InsightsDatePreset.THIS_YEAR -> today.withDayOfYear(1).toString() to today.toString()
        }
        _uiState.update {
            it.copy(
                selectedPreset = preset,
                startDate = start,
                endDate = end,
                isLoading = true,
            )
        }
        viewModelScope.launch { fetchInsights() }
    }

    fun updateCustomDateRange(startDate: String?, endDate: String?) {
        if (!startDate.isNullOrBlank() && !endDate.isNullOrBlank() && startDate > endDate) {
            _uiState.update { it.copy(errorMessage = "Start date cannot be after end date.") }
            return
        }
        _uiState.update {
            it.copy(
                startDate = startDate?.ifBlank { null },
                endDate = endDate?.ifBlank { null },
                isLoading = true,
                errorMessage = null,
            )
        }
        viewModelScope.launch { fetchInsights() }
    }

    fun toggleTrendSeries(showTotal: Boolean) {
        _uiState.update { it.copy(trendShowsTotal = showTotal) }
    }

    fun exportCsv(action: CsvExportAction) {
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, errorMessage = null) }
            val result = engine.exportCsv(
                ExportCsvRequest(
                    groupId = _uiState.value.selectedGroupId,
                    includeDeleted = false,
                ),
            )
            result.fold(
                onSuccess = { exportFile ->
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            pendingCsvExport = exportFile,
                            pendingCsvAction = action,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            errorMessage = err.message ?: "Failed to export CSV.",
                        )
                    }
                },
            )
        }
    }

    fun consumePendingCsv() {
        _uiState.update { it.copy(pendingCsvExport = null, pendingCsvAction = null) }
    }

    fun notifyMessage(message: String, isError: Boolean = false) {
        _uiState.update {
            if (isError) it.copy(errorMessage = message) else it.copy(infoMessage = message)
        }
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
                    require(modelClass.isAssignableFrom(InsightsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return InsightsViewModel(engine) as T
                }
            }
    }
}
