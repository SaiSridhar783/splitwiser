package com.splitwiseclone.ui.settings

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.BuildConfig
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.FxRatesSnapshot
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.LoadingOverlay
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.theme.ThemeMode
import kotlinx.coroutines.launch

private val AvatarPalette = listOf(
    "#1CC29F",
    "#0F766E",
    "#FF652F",
    "#2563EB",
    "#7C3AED",
    "#DB2777",
    "#D97706",
    "#475569",
)

private val ReminderIntervalOptions = listOf(6, 12, 24, 48, 168)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountSettingsScreen(
    container: AppContainer,
    onOpenInsights: () -> Unit,
    onOpenSearch: () -> Unit,
    onDataChanged: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }

    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            engine = container.engine,
            onSyncThemeMode = { mode -> container.appLockManager.setThemeMode(mode) },
            onSyncAppLock = { enabled -> container.appLockManager.setAppLockEnabled(enabled) },
            onSyncReminders = { enabled, intervalHours ->
                container.appLockManager.setReminderSettings(enabled, intervalHours)
                if (enabled) {
                    container.reminderScheduler.scheduleRecurringCheck(intervalHours)
                } else {
                    container.reminderScheduler.cancelRecurringCheck()
                }
            },
            canAuthenticateBiometric = { container.appLockManager.canAuthenticate() },
        ),
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showProfileDialog by remember { mutableStateOf(false) }
    var showCurrencyDialog by remember { mutableStateOf(false) }
    var showFxDialog by remember { mutableStateOf(false) }
    var showSampleDataConfirm by remember { mutableStateOf(false) }
    var showResetStep1 by remember { mutableStateOf(false) }
    var showResetStep2 by remember { mutableStateOf(false) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }
    var backupWaitingForSaf by remember { mutableStateOf<ExportFileResponse?>(null) }
    var pendingReminderInterval by remember { mutableStateOf(24) }

    val saveBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = backupWaitingForSaf
        backupWaitingForSaf = null
        if (uri != null && payload != null) {
            scope.launch {
                container.exportShareHelper.writeTextToUri(uri, payload.content).fold(
                    onSuccess = { viewModel.notifyMessage("Backup saved to ${payload.filename}") },
                    onFailure = { err ->
                        viewModel.notifyMessage(err.message ?: "Failed to save backup file.", isError = true)
                    },
                )
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                container.exportShareHelper.readTextFromUri(uri).fold(
                    onSuccess = { content -> pendingRestoreJson = content },
                    onFailure = { err ->
                        viewModel.notifyMessage(err.message ?: "Failed to read backup file.", isError = true)
                    },
                )
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.updateReminders(enabled = true, intervalHours = pendingReminderInterval)
        } else {
            viewModel.updateReminders(enabled = true, intervalHours = pendingReminderInterval)
            viewModel.notifyMessage(
                "Reminders scheduled; enable notification permission in Android settings for alerts.",
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadInitial()
    }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearInfo()
    }

    LaunchedEffect(state.dataChangedSignal) {
        if (state.dataChangedSignal > 0) {
            viewModel.consumeDataChanged()
            onDataChanged()
        }
    }

    LaunchedEffect(state.pendingBackupExport, state.pendingBackupAction) {
        val exportFile = state.pendingBackupExport ?: return@LaunchedEffect
        val action = state.pendingBackupAction ?: return@LaunchedEffect
        viewModel.consumePendingBackup()
        when (action) {
            BackupExportAction.SAVE_SAF -> {
                backupWaitingForSaf = exportFile
                saveBackupLauncher.launch(exportFile.filename)
            }
            BackupExportAction.SHARE -> {
                container.exportShareHelper.shareJson(exportFile.filename, exportFile.content)
                    .onFailure { err ->
                        viewModel.notifyMessage(err.message ?: "Unable to share backup.", isError = true)
                    }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text("Account & settings") })
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = viewModel::refresh,
                            onDismiss = viewModel::clearError,
                        )
                    }
                }

                // ── Profile Hero ─────────────────────────────────────────────
                item(key = "profile") {
                    val user = state.currentUser
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarCircle(
                                name = user?.name ?: "You",
                                colorHex = user?.avatarColor,
                                size = 56.dp,
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user?.name ?: "Your Account",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                                if (!user?.email.isNullOrBlank()) {
                                    Text(
                                        text = user?.email.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!user?.phone.isNullOrBlank()) {
                                    Text(
                                        text = user?.phone.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!user?.upiId.isNullOrBlank()) {
                                    Text(
                                        text = "UPI: ${user?.upiId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { showProfileDialog = true },
                                modifier = Modifier.semantics {
                                    contentDescription = "Edit profile"
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit profile",
                                )
                            }
                        }
                    }
                }

                // ── Quick Shortcuts ──────────────────────────────────────────
                item(key = "shortcuts") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onOpenInsights,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Insights")
                        }
                        OutlinedButton(
                            onClick = onOpenSearch,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Search")
                        }
                    }
                }

                // ── Preferences ──────────────────────────────────────────────
                item(key = "prefs_header") { SectionHeader(title = "Preferences") }

                item(key = "prefs_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            SettingsClickRow(
                                icon = Icons.Default.CurrencyExchange,
                                title = "Default currency",
                                subtitle = "${state.settings.defaultCurrency} (${
                                    MoneyFormatter.currencySymbol(state.settings.defaultCurrency).trim()
                                })",
                                onClick = { showCurrencyDialog = true },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsClickRow(
                                icon = Icons.Default.CurrencyExchange,
                                title = "Exchange rates (FX)",
                                subtitle = "${state.fxRates?.rates?.size ?: 0} currencies relative to USD",
                                onClick = { showFxDialog = true },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                            // Theme mode toggle
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.DarkMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Appearance",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    val modes = listOf(
                                        ThemeMode.SYSTEM to "System",
                                        ThemeMode.LIGHT to "Light",
                                        ThemeMode.DARK to "Dark",
                                    )
                                    modes.forEachIndexed { index, (mode, label) ->
                                        SegmentedButton(
                                            selected = state.activeThemeMode == mode,
                                            onClick = { viewModel.updateThemeMode(mode) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = modes.size,
                                            ),
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                            // Biometric / App Lock
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "App lock (Biometric)",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = "Require fingerprint, face, or device PIN on launch",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.settings.appLockEnabled,
                                    onCheckedChange = { enable ->
                                        if (!enable) {
                                            viewModel.setAppLockEnabled(false)
                                        } else if (!container.appLockManager.canAuthenticate()) {
                                            viewModel.notifyMessage(
                                                "Set up screen lock or biometrics on this device first.",
                                                isError = true,
                                            )
                                        } else if (activity != null) {
                                            container.appLockManager.authenticate(
                                                activity = activity,
                                                title = "Enable app lock",
                                                subtitle = "Confirm identity to protect your ledger.",
                                                onSuccess = { viewModel.setAppLockEnabled(true) },
                                                onError = { msg -> viewModel.notifyMessage(msg, isError = true) },
                                            )
                                        } else {
                                            viewModel.setAppLockEnabled(true)
                                        }
                                    },
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                            // Recurring reminders
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Notifications,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Recurring reminders",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            text = "Auto-generate due bills every ${state.settings.reminderIntervalHours}h",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = state.settings.remindersEnabled,
                                        onCheckedChange = { enable ->
                                            if (enable &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                !container.reminderScheduler.hasNotificationPermission()
                                            ) {
                                                pendingReminderInterval = state.settings.reminderIntervalHours
                                                notificationPermissionLauncher.launch(
                                                    Manifest.permission.POST_NOTIFICATIONS,
                                                )
                                            } else {
                                                viewModel.updateReminders(
                                                    enabled = enable,
                                                    intervalHours = state.settings.reminderIntervalHours,
                                                )
                                            }
                                        },
                                    )
                                }

                                if (state.settings.remindersEnabled) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ReminderIntervalOptions.forEach { hours ->
                                            val label = if (hours == 168) "Weekly" else "${hours}h"
                                            FilterChip(
                                                selected = state.settings.reminderIntervalHours == hours,
                                                onClick = {
                                                    viewModel.updateReminders(enabled = true, intervalHours = hours)
                                                },
                                                label = { Text(label) },
                                            )
                                        }
                                    }
                                    TextButton(onClick = viewModel::runDueRecurringNow) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Check due recurring bills now")
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Backup & Data ────────────────────────────────────────────
                item(key = "data_header") { SectionHeader(title = "Backup & data") }

                item(key = "data_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            SettingsClickRow(
                                icon = Icons.Default.Download,
                                title = "Export JSON backup",
                                subtitle = "Save full ledger backup to device storage (SAF)",
                                onClick = { viewModel.prepareBackupExport(BackupExportAction.SAVE_SAF) },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsClickRow(
                                icon = Icons.Default.Share,
                                title = "Share JSON backup",
                                subtitle = "Send backup file via another app",
                                onClick = { viewModel.prepareBackupExport(BackupExportAction.SHARE) },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsClickRow(
                                icon = Icons.Default.Upload,
                                title = "Restore JSON backup",
                                subtitle = "Import a previously exported backup file (SAF)",
                                onClick = {
                                    openBackupLauncher.launch(
                                        arrayOf("application/json", "text/plain", "*/*"),
                                    )
                                },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsClickRow(
                                icon = Icons.Default.Science,
                                title = "Load demo / sample data",
                                subtitle = "Populate realistic trips, roommates, and split bills",
                                onClick = { showSampleDataConfirm = true },
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            SettingsClickRow(
                                icon = Icons.Default.DeleteForever,
                                title = "Reset all data",
                                subtitle = "Permanently wipe all local expenses, groups, and friends",
                                tint = MaterialTheme.colorScheme.error,
                                onClick = { showResetStep1 = true },
                            )
                        }
                    }
                }

                // ── About ────────────────────────────────────────────────────
                item(key = "about_header") { SectionHeader(title = "About") }

                item(key = "about_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Splitwiser",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            Text(
                                text = "App version: ${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Rust core engine: v${state.engineVersion.ifBlank { "unknown" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Offline-first expense splitting powered by exact minor-unit integer arithmetic and atomic local storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }

            if (state.isLoading || state.isBusy) {
                LoadingOverlay(
                    message = state.busyMessage ?: "Loading settings…",
                )
            }
        }
    }

    if (showProfileDialog) {
        EditProfileDialog(
            user = state.currentUser,
            onDismiss = { showProfileDialog = false },
            onSave = { name, email, phone, upiId, avatarColor ->
                viewModel.updateProfile(name, email, phone, upiId, avatarColor)
                showProfileDialog = false
            },
        )
    }

    if (showCurrencyDialog) {
        CurrencyPickerDialog(
            currencies = state.currencies,
            selectedCurrency = state.settings.defaultCurrency,
            onSelect = { code ->
                viewModel.updateDefaultCurrency(code)
                showCurrencyDialog = false
            },
            onDismiss = { showCurrencyDialog = false },
        )
    }

    if (showFxDialog) {
        FxRatesEditorDialog(
            fxRates = state.fxRates,
            currencies = state.currencies,
            errorMessage = state.errorMessage,
            onSaveRate = { code, rate -> viewModel.updateFxRate(code, rate) },
            onDismiss = { showFxDialog = false },
        )
    }

    if (showSampleDataConfirm) {
        ConfirmDeleteDialog(
            title = "Load demo data?",
            message = "This replaces your current local dataset with sample groups, friends, and expenses.",
            confirmLabel = "Load demo",
            onConfirm = {
                showSampleDataConfirm = false
                viewModel.loadSampleData()
            },
            onDismiss = { showSampleDataConfirm = false },
        )
    }

    pendingRestoreJson?.let { rawJson ->
        ConfirmDeleteDialog(
            title = "Restore backup?",
            message = "Importing this JSON backup will replace your current local groups, friends, expenses, settlements, and settings.",
            confirmLabel = "Restore",
            onConfirm = {
                pendingRestoreJson = null
                viewModel.importBackupJson(rawJson)
            },
            onDismiss = { pendingRestoreJson = null },
        )
    }

    // Double confirmation for Reset All Data
    if (showResetStep1) {
        ConfirmDeleteDialog(
            title = "Reset all data? (Step 1 of 2)",
            message = "This will permanently erase every group, friend, expense, settlement, recurring rule, and activity item on this device. Export a JSON backup first if you might need it.",
            confirmLabel = "Continue",
            onConfirm = {
                showResetStep1 = false
                showResetStep2 = true
            },
            onDismiss = { showResetStep1 = false },
        )
    }

    if (showResetStep2) {
        ResetConfirmationDialog(
            onConfirm = {
                showResetStep2 = false
                viewModel.resetAllData()
            },
            onDismiss = { showResetStep2 = false },
        )
    }
}

@Composable
private fun SettingsClickRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditProfileDialog(
    user: User?,
    onDismiss: () -> Unit,
    onSave: (name: String, email: String, phone: String, upiId: String, avatarColor: String) -> Unit,
) {
    var name by remember(user) { mutableStateOf(user?.name.orEmpty()) }
    var email by remember(user) { mutableStateOf(user?.email.orEmpty()) }
    var phone by remember(user) { mutableStateOf(user?.phone.orEmpty()) }
    var upiId by remember(user) { mutableStateOf(user?.upiId.orEmpty()) }
    var avatarColor by remember(user) { mutableStateOf(user?.avatarColor ?: AvatarPalette.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = upiId,
                    onValueChange = { upiId = it },
                    label = { Text("UPI ID (optional)") },
                    placeholder = { Text("name@upi") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Avatar color",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AvatarPalette.forEach { hex ->
                        val color = Color(android.graphics.Color.parseColor(hex))
                        val selected = avatarColor.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.onSurface,
                                            CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { avatarColor = hex }
                                .semantics { contentDescription = "Avatar color $hex" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, email, phone, upiId, avatarColor) },
                enabled = name.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun CurrencyPickerDialog(
    currencies: List<CurrencyInfo>,
    selectedCurrency: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val list = remember(currencies) {
        if (currencies.isNotEmpty()) {
            currencies
        } else {
            MoneyFormatter.commonCurrencies.map { code ->
                CurrencyInfo(
                    code = code,
                    name = code,
                    symbol = MoneyFormatter.currencySymbol(code).trim(),
                    minorUnits = MoneyFormatter.minorUnitDigits(code),
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Default currency") },
        text = {
            LazyColumn(
                modifier = Modifier.height(320.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(list, key = { it.code }) { info ->
                    val selected = info.code.equals(selectedCurrency, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(info.code) }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = info.symbol,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.width(44.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = info.code,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                ),
                            )
                            Text(
                                text = info.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun FxRatesEditorDialog(
    fxRates: FxRatesSnapshot?,
    currencies: List<CurrencyInfo>,
    errorMessage: String?,
    onSaveRate: (currencyCode: String, rateInput: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val existingRates = fxRates?.rates.orEmpty()
    val allCodes = remember(existingRates, currencies) {
        (existingRates.keys + currencies.map { it.code }).distinct().sorted()
    }
    val draftValues = remember {
        mutableStateMapOf<String, String>().apply {
            existingRates.forEach { (k, v) -> put(k, v.toString()) }
        }
    }
    val dirtyCodes = remember { mutableSetOf<String>() }
    var lastSeenRates by remember { mutableStateOf(existingRates) }

    LaunchedEffect(existingRates) {
        existingRates.forEach { (k, v) ->
            if (k !in dirtyCodes || lastSeenRates[k] != v) {
                draftValues[k] = v.toString()
                dirtyCodes.remove(k)
            }
        }
        lastSeenRates = existingRates
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("FX rates (per 1.0 USD)") },
        text = {
            Column {
                Text(
                    text = "Rates convert multi-currency balances into your display currency. USD is fixed at 1.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(allCodes, key = { it }) { code ->
                        val isBase = code.equals("USD", ignoreCase = true)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = code,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.width(48.dp),
                            )
                            OutlinedTextField(
                                value = if (isBase) "1.0" else draftValues[code].orEmpty(),
                                onValueChange = {
                                    if (!isBase) {
                                        dirtyCodes.add(code)
                                        draftValues[code] = it
                                    }
                                },
                                enabled = !isBase,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                            if (!isBase) {
                                TextButton(
                                    onClick = { onSaveRate(code, draftValues[code].orEmpty()) },
                                ) {
                                    Text("Save")
                                }
                            } else {
                                Text(
                                    text = "Base",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun ResetConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    val confirmed = typed.trim().equals("RESET", ignoreCase = false)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Final confirmation (Step 2 of 2)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Type RESET in all caps to permanently erase all local data.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = { Text("RESET") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = confirmed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Erase everything")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
