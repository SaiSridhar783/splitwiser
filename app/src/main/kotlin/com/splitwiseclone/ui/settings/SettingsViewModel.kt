package com.splitwiseclone.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.splitwiseclone.bridge.AppSettings
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.EngineThemeMode
import com.splitwiseclone.bridge.ExchangeRate
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.SetExchangeRateRequest
import com.splitwiseclone.bridge.SetLiveRatesRequest
import com.splitwiseclone.bridge.UpdateProfileRequest
import com.splitwiseclone.bridge.UpdateSettingsRequest
import com.splitwiseclone.bridge.User
import com.splitwiseclone.platform.todaysRates
import com.splitwiseclone.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class BackupExportAction {
    SAVE_SAF,
    SHARE,
}

data class SettingsUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val currentUser: User? = null,
    val settings: AppSettings = AppSettings(),
    val currencies: List<CurrencyInfo> = emptyList(),
    val exchangeRates: List<ExchangeRate> = emptyList(),
    val engineVersion: String = "",
    val pendingBackupExport: ExportFileResponse? = null,
    val pendingBackupAction: BackupExportAction? = null,
    val dataChangedSignal: Int = 0,
) {
    val activeThemeMode: ThemeMode
        get() = settings.themeMode.toUiThemeMode()
}

fun EngineThemeMode.toUiThemeMode(): ThemeMode = when (this) {
    EngineThemeMode.SYSTEM -> ThemeMode.SYSTEM
    EngineThemeMode.LIGHT -> ThemeMode.LIGHT
    EngineThemeMode.DARK -> ThemeMode.DARK
}

fun ThemeMode.toEngineThemeMode(): EngineThemeMode = when (this) {
    ThemeMode.SYSTEM -> EngineThemeMode.SYSTEM
    ThemeMode.LIGHT -> EngineThemeMode.LIGHT
    ThemeMode.DARK -> EngineThemeMode.DARK
}

class SettingsViewModel(
    private val engine: SplitwiseEngine,
    private val onSyncThemeMode: suspend (ThemeMode) -> Unit = {},
    private val onSyncAppLock: suspend (Boolean) -> Unit = {},
    private val onSyncReminders: suspend (Boolean, Int) -> Unit = { _, _ -> },
    private val canAuthenticateBiometric: () -> Boolean = { true },
    private val fetchRates: suspend () -> Result<Map<String, Double>> = ::todaysRates,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState(engineVersion = engine.engineVersion()))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var hasInitialized = false

    fun loadInitial() {
        if (hasInitialized) return
        hasInitialized = true
        refresh()
    }

    fun refresh(showLoading: Boolean = true) {
        viewModelScope.launch {
            if (showLoading) _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val bootstrapResult = engine.getBootstrap()
            bootstrapResult.fold(
                onSuccess = { bootstrap ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            currentUser = bootstrap.currentUser,
                            settings = bootstrap.settings,
                            currencies = bootstrap.currencies,
                            engineVersion = engine.engineVersion(),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Failed to load settings.",
                        )
                    }
                },
            )
        }
    }

    fun updateProfile(
        name: String,
        email: String,
        phone: String,
        upiId: String,
        avatarColor: String,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Name cannot be empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Saving profile…", errorMessage = null) }
            // Pass empty strings directly so CONTRACT.md clears optional fields when blanked out.
            engine.updateProfile(
                UpdateProfileRequest(
                    name = trimmedName,
                    email = email.trim(),
                    phone = phone.trim(),
                    upiId = upiId.trim(),
                    avatarColor = avatarColor.trim().ifBlank { null },
                ),
            ).fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            currentUser = user,
                            infoMessage = "Profile updated.",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to update profile.",
                        )
                    }
                },
            )
        }
    }

    fun updateDefaultCurrency(currencyCode: String) {
        val code = currencyCode.trim().uppercase()
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Updating currency…", errorMessage = null) }
            engine.updateSettings(UpdateSettingsRequest(defaultCurrency = code)).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            settings = updated,
                            infoMessage = "Default currency set to $code.",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to update currency.",
                        )
                    }
                },
            )
        }
    }

    fun setSingleCurrency(isOn: Boolean) {
        viewModelScope.launch {
            engine.updateSettings(UpdateSettingsRequest(singleCurrency = isOn)).fold(
                onSuccess = { updated ->
                    _uiState.update { it.copy(settings = updated, dataChangedSignal = it.dataChangedSignal + 1) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not change this. Try again.") }
                },
            )
        }
    }

    fun loadExchangeRates() {
        viewModelScope.launch {
            engine.listExchangeRates().onSuccess { rates -> _uiState.update { it.copy(exchangeRates = rates, errorMessage = null) } }
        }
    }

    /** Saves what was typed, by currency: what one unit is worth in the main one. */
    fun saveExchangeRates(typed: Map<String, String>, onSaved: () -> Unit) {
        val worth = typed.mapValues { it.value.trim().toDoubleOrNull() }
        worth.entries.firstOrNull { (_, value) -> value == null || !value.isFinite() || value <= 0.0 }?.let { (code, _) ->
            _uiState.update { it.copy(errorMessage = "Enter what 1 $code is worth in ${it.settings.defaultCurrency}.") }
            return
        }
        changeExchangeRates("Exchange rates saved", onSaved) {
            worth.entries.fold(Result.success(emptyList())) { result, (code, value) ->
                result.mapCatching { engine.setExchangeRate(SetExchangeRateRequest(code, value!!)).getOrThrow() }
            }
        }
    }

    fun getTodaysRates() = changeExchangeRates("These are today's rates") {
        fetchRates().mapCatching { engine.setLiveRates(SetLiveRatesRequest(it)).getOrThrow() }
    }

    private fun changeExchangeRates(done: String, onDone: () -> Unit = {}, change: suspend () -> Result<List<ExchangeRate>>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            change().fold(
                onSuccess = { rates ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            exchangeRates = rates,
                            infoMessage = done,
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                    onDone()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isBusy = false, errorMessage = err.message ?: "Could not change the rates. Try again.")
                    }
                },
            )
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            engine.updateSettings(UpdateSettingsRequest(themeMode = mode.toEngineThemeMode())).fold(
                onSuccess = { updated ->
                    onSyncThemeMode(mode)
                    _uiState.update {
                        it.copy(
                            settings = updated,
                            infoMessage = "Theme updated.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to change theme.")
                    }
                },
            )
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        if (enabled && !canAuthenticateBiometric()) {
            _uiState.update {
                it.copy(
                    errorMessage = "Biometric or device credential lock is not configured on this device.",
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            engine.updateSettings(UpdateSettingsRequest(appLockEnabled = enabled)).fold(
                onSuccess = { updated ->
                    onSyncAppLock(enabled)
                    _uiState.update {
                        it.copy(
                            settings = updated,
                            infoMessage = if (enabled) "App lock enabled." else "App lock disabled.",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to update app lock setting.")
                    }
                },
            )
        }
    }

    fun updateReminders(enabled: Boolean, intervalHours: Int) {
        val safeHours = intervalHours.coerceIn(1, 720)
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            engine.updateSettings(
                UpdateSettingsRequest(
                    remindersEnabled = enabled,
                    reminderIntervalHours = safeHours,
                ),
            ).fold(
                onSuccess = { updated ->
                    onSyncReminders(enabled, safeHours)
                    _uiState.update {
                        it.copy(
                            settings = updated,
                            infoMessage = if (enabled) {
                                "Reminders scheduled every ${safeHours}h."
                            } else {
                                "Recurring reminders turned off."
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to update reminders.")
                    }
                },
            )
        }
    }

    fun runDueRecurringNow() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Checking due bills…", errorMessage = null) }
            engine.generateDueRecurring(LocalDate.now().toString()).fold(
                onSuccess = { response ->
                    val count = response.generatedExpenses.size
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            infoMessage = if (count > 0) {
                                "Generated $count due recurring expense${if (count == 1) "" else "s"}."
                            } else {
                                "No recurring bills are due today."
                            },
                            dataChangedSignal = if (count > 0) it.dataChangedSignal + 1 else it.dataChangedSignal,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to check recurring bills.",
                        )
                    }
                },
            )
        }
    }

    fun prepareBackupExport(action: BackupExportAction) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Preparing backup…", errorMessage = null) }
            engine.exportBackupJson().fold(
                onSuccess = { exportFile ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            pendingBackupExport = exportFile,
                            pendingBackupAction = action,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to export backup JSON.",
                        )
                    }
                },
            )
        }
    }

    fun importBackupJson(jsonContent: String) {
        if (jsonContent.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Selected backup file is empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Restoring backup…", errorMessage = null) }
            engine.importBackupJson(jsonContent).fold(
                onSuccess = { bootstrap ->
                    syncPlatformSettings(bootstrap.settings)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            currentUser = bootstrap.currentUser,
                            settings = bootstrap.settings,
                            currencies = bootstrap.currencies,
                            infoMessage = "Backup restored (${bootstrap.groups.size} groups, ${bootstrap.friends.size} friends).",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to import backup JSON.",
                        )
                    }
                },
            )
        }
    }

    fun loadSampleData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Loading demo data…", errorMessage = null) }
            engine.loadSampleData().fold(
                onSuccess = { bootstrap ->
                    syncPlatformSettings(bootstrap.settings)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            currentUser = bootstrap.currentUser,
                            settings = bootstrap.settings,
                            currencies = bootstrap.currencies,
                            infoMessage = "Demo data loaded (${bootstrap.groups.size} groups, ${bootstrap.friends.size} friends).",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to load demo data.",
                        )
                    }
                },
            )
        }
    }

    fun resetAllData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Resetting all data…", errorMessage = null) }
            engine.resetAllData().fold(
                onSuccess = { bootstrap ->
                    syncPlatformSettings(bootstrap.settings)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            currentUser = bootstrap.currentUser,
                            settings = bootstrap.settings,
                            currencies = bootstrap.currencies,
                            infoMessage = "All local data has been reset.",
                            dataChangedSignal = it.dataChangedSignal + 1,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            errorMessage = err.message ?: "Failed to reset data.",
                        )
                    }
                },
            )
        }
    }

    private suspend fun syncPlatformSettings(settings: AppSettings) {
        onSyncThemeMode(settings.themeMode.toUiThemeMode())
        val allowLock = settings.appLockEnabled && canAuthenticateBiometric()
        onSyncAppLock(allowLock)
        onSyncReminders(settings.remindersEnabled, settings.reminderIntervalHours)
    }

    fun consumePendingBackup() {
        _uiState.update { it.copy(pendingBackupExport = null, pendingBackupAction = null) }
    }

    fun consumeDataChanged() {
        _uiState.update { it.copy(dataChangedSignal = 0) }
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
        fun factory(
            engine: SplitwiseEngine,
            onSyncThemeMode: suspend (ThemeMode) -> Unit,
            onSyncAppLock: suspend (Boolean) -> Unit,
            onSyncReminders: suspend (Boolean, Int) -> Unit,
            canAuthenticateBiometric: () -> Boolean,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return SettingsViewModel(
                    engine = engine,
                    onSyncThemeMode = onSyncThemeMode,
                    onSyncAppLock = onSyncAppLock,
                    onSyncReminders = onSyncReminders,
                    canAuthenticateBiometric = canAuthenticateBiometric,
                ) as T
            }
        }
    }
}
