package com.splitwiseclone.ui.settings

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.splitwiseclone.AppContainer
import com.splitwiseclone.BuildConfig
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.ExchangeRate
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.User
import com.splitwiseclone.platform.RATES_BY
import com.splitwiseclone.platform.RATES_BY_URL
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ChipFlow
import com.splitwiseclone.ui.components.ChoiceChip
import com.splitwiseclone.ui.components.ConfirmDeleteDialog
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.IconTile
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PersonFields
import com.splitwiseclone.ui.components.PersonForm
import com.splitwiseclone.ui.components.RowChevron
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.components.SwitchRow
import com.splitwiseclone.ui.components.currencyLabel
import com.splitwiseclone.cloud.overall
import com.splitwiseclone.ui.share.rememberDeleteAccount
import com.splitwiseclone.ui.share.rememberSignIn
import com.splitwiseclone.ui.share.savingState
import com.splitwiseclone.ui.share.signedInMessage
import com.splitwiseclone.ui.theme.ThemeMode
import java.math.BigDecimal
import java.math.MathContext
import kotlinx.coroutines.launch

private val ReminderIntervalOptions = listOf(6, 12, 24, 48, 168)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountSettingsScreen(
    container: AppContainer,
    refreshVersion: Int = 0,
    onOpenInsights: () -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenRecurring: () -> Unit,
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
    val cloudUser by container.sync.user.collectAsStateWithLifecycle()
    val syncStatus by container.sync.status.collectAsStateWithLifecycle()
    val signIn = rememberSignIn(container.sync) { groups, error ->
        when {
            error != null -> viewModel.notifyMessage(error, isError = true)
            groups != null -> {
                viewModel.refresh()
                onDataChanged()
                viewModel.notifyMessage(signedInMessage(groups))
            }
        }
    }
    // Something may have changed elsewhere, such as a name on another device.
    LaunchedEffect(refreshVersion) {
        if (refreshVersion > 0) viewModel.refresh(showLoading = false)
    }
    var showDeleteAccount by remember { mutableStateOf(false) }
    val leftAccount = { message: String ->
        scope.launch {
            container.receiptStorage.deleteAll()
            viewModel.refresh()
            onDataChanged()
            viewModel.notifyMessage(message)
        }
        Unit
    }
    val deleteAccount = rememberDeleteAccount(container.sync) { isDeleted, error ->
        when {
            error != null -> viewModel.notifyMessage(error, isError = true)
            isDeleted == true -> leftAccount("Your account is deleted")
        }
    }
    /** Whether something would be lost by signing out. Null while not asking. */
    var signOutLoses by remember { mutableStateOf<Boolean?>(null) }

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
        modifier = modifier,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = { AppTopBar(title = "Account") },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                if (state.errorMessage != null && !showFxDialog) {
                    item(key = "error") {
                        ErrorBanner(
                            message = state.errorMessage.orEmpty(),
                            onRetry = { viewModel.refresh() },
                            onDismiss = viewModel::clearError,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }

                item(key = "profile") {
                    val user = state.currentUser
                    ListCard {
                        ListRow(
                            title = user?.name ?: "You",
                            subtitle = listOfNotNull(user?.email, user?.phone, user?.upiId)
                                .firstOrNull { it.isNotBlank() } ?: "Add your name and contact details",
                            onClick = { showProfileDialog = true },
                            leading = { AvatarCircle(user?.name ?: "You", user?.avatarColor, size = 56.dp) },
                            trailing = { Icon(Icons.Default.Edit, contentDescription = "Edit profile") },
                        )
                    }
                }

                if (container.sync.available) {
                    item(key = "google") {
                        val account = cloudUser
                        ListCard(Modifier.padding(top = 12.dp)) {
                            ListRow(
                                title = if (account == null) "Sign in with Google" else savingState(syncStatus.overall()).first,
                                subtitle = if (account == null) {
                                    "Saves everything to your account, so it is there on any phone or browser"
                                } else {
                                    account.email
                                },
                                subtitleMaxLines = 2,
                                onClick = signIn.takeIf { account == null },
                                leading = {
                                    IconTile(if (account == null) Icons.Default.AccountCircle else savingState(syncStatus.overall()).second)
                                },
                                trailing = {
                                    if (account == null) {
                                        RowChevron()
                                    } else {
                                        TextButton(onClick = { scope.launch { signOutLoses = container.sync.hasUnsaved() } }) {
                                            Text("Sign out")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                item(key = "money_header") { SectionHeader("Money") }
                item(key = "money") {
                    ListCard {
                        SettingsRow(Icons.Default.PieChart, "Budgets", onClick = onOpenBudgets)
                        RowDivider()
                        SettingsRow(Icons.Default.Repeat, "Recurring bills", onClick = onOpenRecurring)
                        RowDivider()
                        SettingsRow(Icons.Default.Insights, "Insights", onClick = onOpenInsights)
                        RowDivider()
                        SettingsRow(
                            icon = Icons.Default.Payments,
                            title = "Main currency",
                            subtitle = "Totals are shown in ${currencyLabel(state.settings.defaultCurrency)}",
                            onClick = { showCurrencyDialog = true },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = Icons.Default.CurrencyExchange,
                            title = "Exchange rates",
                            subtitle = "What others are worth in ${state.settings.defaultCurrency}, set by you",
                            onClick = { showFxDialog = true },
                        )
                        RowDivider()
                        SwitchRow(
                            title = "Show balances in one currency",
                            subtitle = "Everything in ${currencyLabel(state.settings.defaultCurrency)}, at your exchange rates",
                            checked = state.settings.singleCurrency,
                            onCheckedChange = viewModel::setSingleCurrency,
                        )
                    }
                }

                item(key = "app_header") { SectionHeader("App") }
                item(key = "app") {
                    ListCard {
                        Column(Modifier.padding(16.dp)) {
                            Text("Appearance", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    ThemeMode.SYSTEM to "Automatic",
                                    ThemeMode.LIGHT to "Light",
                                    ThemeMode.DARK to "Dark",
                                ).forEach { (mode, label) ->
                                    ChoiceChip(
                                        label = label,
                                        selected = state.activeThemeMode == mode,
                                        onClick = { viewModel.updateThemeMode(mode) },
                                    )
                                }
                            }
                        }
                        RowDivider()
                        SwitchRow(
                            title = "App lock",
                            subtitle = "Ask for your fingerprint, face or PIN when the app opens",
                            checked = state.settings.appLockEnabled,
                            onCheckedChange = { enable ->
                                if (!enable) {
                                    viewModel.setAppLockEnabled(false)
                                } else if (!container.appLockManager.canAuthenticate()) {
                                    viewModel.notifyMessage(
                                        "Set up a screen lock on this phone first.",
                                        isError = true,
                                    )
                                } else if (activity != null) {
                                    container.appLockManager.authenticate(
                                        activity = activity,
                                        title = "Turn on app lock",
                                        subtitle = "Confirm it is you.",
                                        onSuccess = { viewModel.setAppLockEnabled(true) },
                                        onError = { msg -> viewModel.notifyMessage(msg, isError = true) },
                                    )
                                } else {
                                    viewModel.setAppLockEnabled(true)
                                }
                            },
                        )
                        RowDivider()
                        SwitchRow(
                            title = "Add recurring bills in the background",
                            subtitle = "And notify you when one is added",
                            checked = state.settings.remindersEnabled,
                            onCheckedChange = { enable ->
                                if (enable &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !container.reminderScheduler.hasNotificationPermission()
                                ) {
                                    pendingReminderInterval = state.settings.reminderIntervalHours
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateReminders(
                                        enabled = enable,
                                        intervalHours = state.settings.reminderIntervalHours,
                                    )
                                }
                            },
                        )
                        if (state.settings.remindersEnabled) {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                ChipFlow {
                                    ReminderIntervalOptions.forEach { hours ->
                                        ChoiceChip(
                                            label = when {
                                                hours < 24 -> "Every $hours hours"
                                                hours == 24 -> "Daily"
                                                hours == 168 -> "Weekly"
                                                else -> "Every ${hours / 24} days"
                                            },
                                            selected = state.settings.reminderIntervalHours == hours,
                                            onClick = {
                                                viewModel.updateReminders(enabled = true, intervalHours = hours)
                                            },
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = viewModel::runDueRecurringNow,
                                    contentPadding = PaddingValues(0.dp),
                                ) { Text("Check for due bills now") }
                            }
                        }
                    }
                }

                item(key = "data_header") { SectionHeader("Your data") }
                item(key = "data") {
                    ListCard {
                        SettingsRow(
                            icon = Icons.Default.Download,
                            title = "Save a backup",
                            subtitle = "Everything except receipt photos",
                            onClick = { viewModel.prepareBackupExport(BackupExportAction.SAVE_SAF) },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = Icons.Default.Share,
                            title = "Share a backup",
                            onClick = { viewModel.prepareBackupExport(BackupExportAction.SHARE) },
                        )
                        // These replace what is on the phone, which is not what anyone wants for their account.
                        if (cloudUser == null) {
                            RowDivider()
                            SettingsRow(
                                icon = Icons.Default.Upload,
                                title = "Restore a backup",
                                subtitle = "Replaces what is on this phone",
                                onClick = {
                                    openBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                            )
                            RowDivider()
                            SettingsRow(
                                icon = Icons.Default.Science,
                                title = "Load sample data",
                                subtitle = "Replaces what is on this phone",
                                onClick = { showSampleDataConfirm = true },
                            )
                            RowDivider()
                            ListRow(
                                title = "Erase everything",
                                titleColor = MaterialTheme.colorScheme.error,
                                onClick = { showResetStep1 = true },
                                leading = {
                                    IconTile(
                                        icon = Icons.Default.DeleteForever,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        background = MaterialTheme.colorScheme.errorContainer,
                                    )
                                },
                            )
                        } else {
                            RowDivider()
                            ListRow(
                                title = "Delete account",
                                titleColor = MaterialTheme.colorScheme.error,
                                onClick = { showDeleteAccount = true },
                                leading = {
                                    IconTile(
                                        icon = Icons.Default.DeleteForever,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        background = MaterialTheme.colorScheme.errorContainer,
                                    )
                                },
                            )
                        }
                    }
                }

                item(key = "send_app") {
                    ListCard(Modifier.padding(top = 12.dp)) {
                        SettingsRow(
                            icon = Icons.Default.Android,
                            title = "Send the app to a friend",
                            subtitle = "Shares the install file",
                            onClick = {
                                scope.launch {
                                    container.exportShareHelper.shareApp().onFailure {
                                        viewModel.notifyMessage("Could not prepare the install file.", isError = true)
                                    }
                                }
                            },
                        )
                    }
                }

                item(key = "about") {
                    Text(
                        text = "Splitwiser ${BuildConfig.VERSION_NAME}, engine ${state.engineVersion.ifBlank { "unknown" }}. " +
                            if (cloudUser != null) {
                                "Everything is saved to your account, except receipt photos. Only people you invite can see a group."
                            } else {
                                "Everything stays on this phone until you sign in."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp),
                    )
                    // Both pages are on the website, which there is none of without a Firebase project.
                    if (BuildConfig.FIREBASE_PROJECT.isNotEmpty()) {
                        val uriHandler = LocalUriHandler.current
                        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            listOf("Privacy policy" to "privacy", "Terms" to "terms").forEach { (title, page) ->
                                TextButton(
                                    onClick = { uriHandler.openUri("https://${BuildConfig.FIREBASE_PROJECT}.firebaseapp.com/$page.html") },
                                    contentPadding = PaddingValues(0.dp),
                                ) { Text(title) }
                            }
                        }
                    }
                }
            }
            if (state.isLoading || state.isBusy) BusyIndicator(blocking = state.isBusy)
        }
    }

    if (showProfileDialog) {
        EditProfileDialog(
            user = state.currentUser,
            onDismiss = { showProfileDialog = false },
            onSave = { form ->
                viewModel.updateProfile(form.name, form.email, form.phone, form.upiId, form.avatarColor)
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
        LaunchedEffect(Unit) { viewModel.loadExchangeRates() }
        ExchangeRatesDialog(
            mainCurrency = state.settings.defaultCurrency,
            rates = state.exchangeRates,
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            onGetTodays = viewModel::getTodaysRates,
            onSave = { typed -> viewModel.saveExchangeRates(typed) { showFxDialog = false } },
            onDismiss = {
                viewModel.clearError()
                showFxDialog = false
            },
        )
    }

    signOutLoses?.let { hasUnsaved ->
        ConfirmDeleteDialog(
            title = "Sign out?",
            message = if (hasUnsaved) {
                "Some changes are not saved online yet. If you sign out now, they are lost. " +
                    "Check your connection and wait a moment to keep them."
            } else {
                "Your groups and expenses leave this phone, and come back when you sign in again. " +
                    "Receipt photos are only kept here, so they are deleted."
            },
            confirmLabel = "Sign out",
            onConfirm = {
                signOutLoses = null
                scope.launch {
                    container.sync.signOut().fold(
                        onSuccess = { leftAccount("Signed out") },
                        onFailure = { viewModel.notifyMessage(it.message ?: "Could not sign out. Try again.", isError = true) },
                    )
                }
            },
            onDismiss = { signOutLoses = null },
        )
    }

    if (showDeleteAccount) {
        ConfirmDeleteDialog(
            title = "Delete your account?",
            message = "Your friends, expenses, budgets and any group only you use are deleted everywhere, and this cannot " +
                "be undone. In groups you share, the others keep the expenses and your name, so that their balances " +
                "still add up. Save a backup first if you might need it. Google asks you to choose your account once more.",
            confirmLabel = "Continue with Google",
            onConfirm = {
                showDeleteAccount = false
                deleteAccount()
            },
            onDismiss = { showDeleteAccount = false },
        )
    }

    if (showSampleDataConfirm) {
        ConfirmDeleteDialog(
            title = "Load sample data?",
            message = "Everything on this phone is replaced with example friends, groups and expenses. Save a backup first if you want to keep your own.",
            confirmLabel = "Replace my data",
            onConfirm = {
                showSampleDataConfirm = false
                viewModel.loadSampleData()
            },
            onDismiss = { showSampleDataConfirm = false },
        )
    }

    pendingRestoreJson?.let { rawJson ->
        ConfirmDeleteDialog(
            title = "Restore this backup?",
            message = "Everything on this phone is replaced with what is in the backup.",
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
            title = "Erase everything?",
            message = "Every friend, group, expense and payment on this phone is deleted, and it cannot be undone. Save a backup first if you might need it.",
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
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        leading = { IconTile(icon) },
        trailing = { RowChevron() },
    )
}

@Composable
private fun EditProfileDialog(
    user: User?,
    onDismiss: () -> Unit,
    onSave: (PersonForm) -> Unit,
) {
    var form by remember(user) { mutableStateOf(PersonForm.from(user)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your profile") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                PersonFields(form = form, onChange = { form = it })
            }
        },
        confirmButton = {
            Button(onClick = { onSave(form) }, enabled = form.name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
        title = { Text("Main currency") },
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

/** What each currency is worth in the main one, as many digits as anybody types. */
private fun ExchangeRate.short(): String = BigDecimal(worth).round(MathContext(5)).stripTrailingZeros().toPlainString()

@Composable
private fun ExchangeRatesDialog(
    mainCurrency: String,
    rates: List<ExchangeRate>,
    isBusy: Boolean,
    errorMessage: String?,
    onGetTodays: () -> Unit,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    // Only what somebody typed. New rates take its place.
    val typed = remember(rates) { mutableStateMapOf<String, String>() }
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exchange rates") },
        text = {
            Column {
                Text(
                    text = "What each currency is worth in ${currencyLabel(mainCurrency)}. Used to add up different " +
                        "currencies, never to change what was paid.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                errorMessage?.let { ErrorBanner(it, Modifier.padding(top = 10.dp)) }
                SecondaryButton(
                    text = if (isBusy) "One moment" else "Get today's rates",
                    icon = Icons.Default.CurrencyExchange,
                    enabled = !isBusy,
                    onClick = onGetTodays,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                )
                LazyColumn(modifier = Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rates, key = { it.currency }) { rate ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rate.currency, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = rate.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AppTextField(
                                value = typed[rate.currency] ?: rate.short(),
                                onValueChange = { typed[rate.currency] = it },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(132.dp).semantics {
                                    contentDescription = "1 ${rate.currency} in $mainCurrency"
                                },
                            )
                        }
                    }
                    // Together with the rates, or the list would open at its end.
                    if (rates.isNotEmpty()) item(key = "source") {
                        TextButton(onClick = { uriHandler.openUri(RATES_BY_URL) }, contentPadding = PaddingValues(0.dp)) {
                            Text("Today's rates by $RATES_BY")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(typed.toMap()) }, enabled = typed.isNotEmpty() && !isBusy) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (typed.isEmpty()) "Done" else "Cancel") } },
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
        title = { Text("Are you sure?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Type RESET to erase everything on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                AppTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = "RESET",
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
