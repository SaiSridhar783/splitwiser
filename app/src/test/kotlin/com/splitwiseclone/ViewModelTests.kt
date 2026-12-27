package com.splitwiseclone

import com.splitwiseclone.bridge.EngineThemeMode
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.SplitwiseEngineException
import com.splitwiseclone.ui.activity.ActivityCategoryFilter
import com.splitwiseclone.ui.activity.ActivityViewModel
import com.splitwiseclone.ui.insights.CsvExportAction
import com.splitwiseclone.ui.insights.InsightsDatePreset
import com.splitwiseclone.ui.insights.InsightsViewModel
import com.splitwiseclone.ui.insights.SearchViewModel
import com.splitwiseclone.ui.settings.BackupExportAction
import com.splitwiseclone.ui.settings.SettingsViewModel
import com.splitwiseclone.ui.settle.SettleUpViewModel
import com.splitwiseclone.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelTests {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var engine: FakeSplitwiseEngine

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        engine = FakeSplitwiseEngine()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ── SettleUpViewModel ─────────────────────────────────────────────────────

    @Test
    fun settleUp_loadsSuggestionsValidatesAndRecordsSettlement() = runTest(dispatcher) {
        val vm = SettleUpViewModel(engine)
        vm.initialize(groupId = "g_goa")
        advanceUntilIdle()

        val loaded = vm.uiState.value
        assertFalse(loaded.isLoading)
        assertEquals(2, loaded.suggestedDebts.size)
        assertEquals("u_alex", loaded.fromUserId)
        assertEquals("u_self", loaded.toUserId)
        assertEquals("30.00", loaded.amountInput)

        // Selecting current payee auto-swaps payer & payee; zero amount is rejected
        vm.selectFromUser("u_self")
        assertEquals("u_self", vm.uiState.value.fromUserId)
        assertEquals("u_alex", vm.uiState.value.toUserId)
        vm.swapPayers()
        assertEquals("u_alex", vm.uiState.value.fromUserId)
        assertEquals("u_self", vm.uiState.value.toUserId)
        vm.updateAmount("0")
        vm.submitSettlement()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.errorMessage)
        assertNull(engine.lastRecordedSettlement)

        // Select second suggestion & submit partial UPI payment
        vm.selectSuggestion(loaded.suggestedDebts[1])
        vm.updateAmount("12.50")
        vm.selectPaymentMethod(PaymentMethod.UPI)
        vm.submitSettlement()
        advanceUntilIdle()

        val req = engine.lastRecordedSettlement
        assertNotNull(req)
        assertEquals("u_maya", req?.fromUserId)
        assertEquals("u_self", req?.toUserId)
        assertEquals(1250L, req?.amountMinor)
        assertEquals(PaymentMethod.UPI, req?.paymentMethod)
        assertTrue(vm.uiState.value.settledSuccess)
    }

    @Test
    fun settleUp_buildsUpiLinkAndValidatesMissingAddress() = runTest(dispatcher) {
        val vm = SettleUpViewModel(engine)
        vm.initialize(groupId = "g_goa")
        advanceUntilIdle()

        vm.updateUpiId("")
        vm.buildUpiLink(shareAfter = false)
        assertNotNull(vm.uiState.value.errorMessage)
        assertNull(vm.uiState.value.pendingUpiUri)

        vm.updateUpiId("alex@upi")
        vm.updateAmount("15.00")
        vm.buildUpiLink(shareAfter = true)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.pendingShareText)
        assertTrue(vm.uiState.value.pendingShareText!!.startsWith("upi://pay?pa=alex@upi"))
    }

    // ── ActivityViewModel ─────────────────────────────────────────────────────

    @Test
    fun activity_filtersDeletedAndRestoresExpense() = runTest(dispatcher) {
        val vm = ActivityViewModel(engine)
        vm.loadInitial()
        advanceUntilIdle()

        assertEquals(3, vm.uiState.value.items.size)
        assertTrue("exp_deleted" in vm.uiState.value.restorableExpenseIds)

        vm.selectCategory(ActivityCategoryFilter.DELETED)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.items.size)
        assertEquals("exp_deleted", vm.uiState.value.items.first().expenseId)

        vm.restoreExpense("exp_deleted")
        advanceUntilIdle()
        assertFalse("exp_deleted" in vm.uiState.value.restorableExpenseIds)
        assertTrue(vm.uiState.value.dataChangedSignal > 0)
    }

    @Test
    fun activity_surfacesEngineErrorGracefully() = runTest(dispatcher) {
        engine.failNextCallWith = SplitwiseEngineException("storage_error", "Disk unavailable")
        val vm = ActivityViewModel(engine)
        vm.loadInitial()
        advanceUntilIdle()
        assertEquals("Disk unavailable", vm.uiState.value.errorMessage)
    }

    // ── InsightsViewModel ─────────────────────────────────────────────────────

    @Test
    fun insights_filtersAndExportsCsv() = runTest(dispatcher) {
        val vm = InsightsViewModel(engine)
        vm.initialize(initialGroupId = "g_goa")
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.insights)
        assertEquals("g_goa", engine.lastInsightsRequest?.groupId)

        vm.selectCurrency("INR")
        vm.applyPreset(InsightsDatePreset.THIS_MONTH)
        vm.toggleTrendSeries(showTotal = true)
        advanceUntilIdle()
        assertEquals("INR", engine.lastInsightsRequest?.currency)
        assertTrue(vm.uiState.value.trendShowsTotal)

        vm.updateCustomDateRange("2026-12-30", "2026-12-01")
        assertNotNull(vm.uiState.value.errorMessage)

        vm.exportCsv(CsvExportAction.SHARE)
        advanceUntilIdle()
        assertEquals("g_goa", engine.lastExportCsvRequest?.groupId)
        assertEquals(CsvExportAction.SHARE, vm.uiState.value.pendingCsvAction)
        assertEquals("splitwise_export.csv", vm.uiState.value.pendingCsvExport?.filename)
    }

    // ── SearchViewModel ───────────────────────────────────────────────────────

    @Test
    fun search_multiFilterValidationAndIncludeDeleted() = runTest(dispatcher) {
        val vm = SearchViewModel(engine)
        vm.initialize()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.results.size)

        vm.toggleIncludeDeleted(true)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.results.size)

        vm.selectCategory(ExpenseCategory.GROCERIES)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.results.size)
        assertEquals("exp_2", vm.uiState.value.results.first().id)

        // Min > Max rejected before calling engine
        vm.updateMinAmount("500")
        vm.updateMaxAmount("100")
        vm.executeSearch()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.errorMessage)

        vm.clearFilters()
        advanceUntilIdle()
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(0, vm.uiState.value.activeFilterCount)
        assertEquals(2, vm.uiState.value.results.size)
    }

    // ── SettingsViewModel ─────────────────────────────────────────────────────

    @Test
    fun settings_profileClearFxValidationThemeAndAppLock() = runTest(dispatcher) {
        var syncedTheme: ThemeMode? = null
        var syncedAppLock: Boolean? = null
        var syncedReminders: Pair<Boolean, Int>? = null
        var biometricAvailable = false
        var todaysRates: Result<Map<String, Double>> = Result.failure(java.io.IOException("offline"))

        val vm = SettingsViewModel(
            engine = engine,
            onSyncThemeMode = { syncedTheme = it },
            onSyncAppLock = { syncedAppLock = it },
            onSyncReminders = { enabled, hrs -> syncedReminders = enabled to hrs },
            canAuthenticateBiometric = { biometricAvailable },
            fetchRates = { todaysRates },
        )
        vm.loadInitial()
        advanceUntilIdle()

        // Blank name rejected
        vm.updateProfile("   ", "", "", "", "#1CC29F")
        assertNotNull(vm.uiState.value.errorMessage)

        // Empty email clears field per CONTRACT.md
        vm.updateProfile("Priya S", "", "+1555", "priya@okaxis", "#0F766E")
        advanceUntilIdle()
        assertEquals("", engine.lastProfileUpdate?.email)
        assertNull(vm.uiState.value.currentUser?.email)
        assertEquals("priya@okaxis", vm.uiState.value.currentUser?.upiId)

        // Exchange rates have to be above zero, and are saved together
        var closed = 0
        vm.saveExchangeRates(mapOf("EUR" to "100", "USD" to "-5")) { closed++ }
        advanceUntilIdle()
        assertTrue(vm.uiState.value.errorMessage!!.contains("USD"))
        assertTrue(engine.savedRates.isEmpty())
        vm.saveExchangeRates(mapOf("EUR" to "100", "USD" to "92.5")) { closed++ }
        advanceUntilIdle()
        assertEquals(mapOf("EUR" to 100.0, "USD" to 92.5), engine.savedRates)
        assertEquals(1, closed)

        // Today's come from a service, and nothing changes when it cannot be reached
        vm.getTodaysRates()
        advanceUntilIdle()
        assertEquals("offline", vm.uiState.value.errorMessage)
        assertNull(engine.liveRates)
        todaysRates = Result.success(mapOf("USD" to 1.0, "INR" to 93.0))
        vm.getTodaysRates()
        advanceUntilIdle()
        assertEquals(93.0, engine.liveRates?.get("INR"))

        // Theme sync
        vm.updateThemeMode(ThemeMode.DARK)
        advanceUntilIdle()
        assertEquals(ThemeMode.DARK, syncedTheme)
        assertEquals(EngineThemeMode.DARK, engine.settings.themeMode)

        // App lock blocked when biometric unavailable
        vm.setAppLockEnabled(true)
        advanceUntilIdle()
        assertNull(syncedAppLock)
        assertNotNull(vm.uiState.value.errorMessage)

        biometricAvailable = true
        vm.setAppLockEnabled(true)
        advanceUntilIdle()
        assertEquals(true, syncedAppLock)

        // Reminders sync
        vm.updateReminders(enabled = true, intervalHours = 12)
        advanceUntilIdle()
        assertEquals(true to 12, syncedReminders)
    }

    @Test
    fun settings_backupSampleAndResetFlows() = runTest(dispatcher) {
        var syncedTheme: ThemeMode? = null
        val vm = SettingsViewModel(
            engine = engine,
            onSyncThemeMode = { syncedTheme = it },
        )
        vm.loadInitial()
        advanceUntilIdle()

        vm.prepareBackupExport(BackupExportAction.SAVE_SAF)
        advanceUntilIdle()
        assertEquals(BackupExportAction.SAVE_SAF, vm.uiState.value.pendingBackupAction)
        assertEquals("splitwise_backup.json", vm.uiState.value.pendingBackupExport?.filename)

        vm.importBackupJson("""{"version":1,"groups":[]}""")
        advanceUntilIdle()
        assertEquals(ThemeMode.LIGHT, syncedTheme)
        assertTrue(vm.uiState.value.dataChangedSignal > 0)
        vm.consumeDataChanged()

        vm.loadSampleData()
        advanceUntilIdle()
        assertEquals(1, engine.sampleDataCallCount)
        assertEquals(ThemeMode.DARK, syncedTheme)
        assertTrue(vm.uiState.value.dataChangedSignal > 0)
        vm.consumeDataChanged()

        vm.resetAllData()
        advanceUntilIdle()
        assertEquals(1, engine.resetAllDataCallCount)
        assertEquals(ThemeMode.SYSTEM, syncedTheme)
        assertTrue(vm.uiState.value.dataChangedSignal > 0)
    }
}
