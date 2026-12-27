package com.splitwiseclone

import com.splitwiseclone.bridge.ActivityItem
import com.splitwiseclone.bridge.ActivityType
import com.splitwiseclone.bridge.AddCommentRequest
import com.splitwiseclone.bridge.AddFriendRequest
import com.splitwiseclone.bridge.AppSettings
import com.splitwiseclone.bridge.BalancesSummary
import com.splitwiseclone.bridge.BootstrapData
import com.splitwiseclone.bridge.BuildUpiUriRequest
import com.splitwiseclone.bridge.CategoryBreakdownItem
import com.splitwiseclone.bridge.ConvertAmountRequest
import com.splitwiseclone.bridge.ConvertAmountResponse
import com.splitwiseclone.bridge.CreateExpenseRequest
import com.splitwiseclone.bridge.CreateGroupRequest
import com.splitwiseclone.bridge.CreateRecurringRequest
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.CurrencyInfo
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.DeleteAck
import com.splitwiseclone.bridge.DeleteCommentAck
import com.splitwiseclone.bridge.EngineThemeMode
import com.splitwiseclone.bridge.Expense
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExpenseComment
import com.splitwiseclone.bridge.ExpensePayer
import com.splitwiseclone.bridge.ExpenseShare
import com.splitwiseclone.bridge.ExportCsvRequest
import com.splitwiseclone.bridge.ExportFileResponse
import com.splitwiseclone.bridge.FriendDetail
import com.splitwiseclone.bridge.FriendSummary
import com.splitwiseclone.bridge.FxRatesSnapshot
import com.splitwiseclone.bridge.GenerateRecurringResponse
import com.splitwiseclone.bridge.GetInsightsRequest
import com.splitwiseclone.bridge.GetSimplifiedDebtsRequest
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.GroupDetail
import com.splitwiseclone.bridge.GroupInsightTotal
import com.splitwiseclone.bridge.GroupSummary
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.InsightsResponse
import com.splitwiseclone.bridge.ItemizedBreakdown
import com.splitwiseclone.bridge.ItemizedReceiptInput
import com.splitwiseclone.bridge.ItemizedUserBreakdown
import com.splitwiseclone.bridge.ListActivityRequest
import com.splitwiseclone.bridge.ListSettlementsRequest
import com.splitwiseclone.bridge.MemberBalance
import com.splitwiseclone.bridge.MemberInsightTotal
import com.splitwiseclone.bridge.MoneyFormatter
import com.splitwiseclone.bridge.MonthlyTrendPoint
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.PingResponse
import com.splitwiseclone.bridge.PreviewSplitRequest
import com.splitwiseclone.bridge.RecordSettlementRequest
import com.splitwiseclone.bridge.RecurringRule
import com.splitwiseclone.bridge.SearchExpensesRequest
import com.splitwiseclone.bridge.Settlement
import com.splitwiseclone.bridge.SplitInput
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.SplitPreviewResponse
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.Budget
import com.splitwiseclone.bridge.BudgetStatus
import com.splitwiseclone.bridge.CategorySuggestion
import com.splitwiseclone.bridge.QrCode
import com.splitwiseclone.bridge.QuickAddDraft
import com.splitwiseclone.bridge.JoinSharedGroupRequest
import com.splitwiseclone.bridge.SetBudgetRequest
import com.splitwiseclone.bridge.SharedGroupInfo
import com.splitwiseclone.bridge.SharedGroupPreview
import com.splitwiseclone.bridge.SharedRecord
import com.splitwiseclone.bridge.SettleFriendRequest
import com.splitwiseclone.bridge.SplitwiseEngineException
import com.splitwiseclone.bridge.UpdateExpenseRequest
import com.splitwiseclone.bridge.UpdateFriendRequest
import com.splitwiseclone.bridge.ExchangeRate
import com.splitwiseclone.bridge.SetExchangeRateRequest
import com.splitwiseclone.bridge.SetLiveRatesRequest
import com.splitwiseclone.bridge.UpdateGroupRequest
import com.splitwiseclone.bridge.UpdateProfileRequest
import com.splitwiseclone.bridge.UpdateRecurringRequest
import com.splitwiseclone.bridge.UpdateSettlementRequest
import com.splitwiseclone.bridge.UpdateSettingsRequest
import com.splitwiseclone.bridge.UpiUriResponse
import com.splitwiseclone.bridge.UseAccountRequest
import com.splitwiseclone.bridge.User
import java.net.URLEncoder

/**
 * Pure-Kotlin in-memory fake implementation of all 62 [SplitwiseEngine] commands for JVM tests.
 */
class FakeSplitwiseEngine : SplitwiseEngine {

    var version: String = "1.0.0"
    var failNextCallWith: SplitwiseEngineException? = null

    var currentUser: User = User(
        id = "u_self",
        name = "Priya",
        email = "priya@example.com",
        phone = "+15550001111",
        upiId = "priya@upi",
        avatarColor = "#1CC29F",
        isCurrentUser = true,
        createdAt = "2026-12-01T09:00:00Z",
    )

    var settings: AppSettings = AppSettings(
        defaultCurrency = "USD",
        themeMode = EngineThemeMode.SYSTEM,
        appLockEnabled = false,
        remindersEnabled = true,
        reminderIntervalHours = 24,
    )

    var currencies: List<CurrencyInfo> = listOf(
        CurrencyInfo("USD", "US Dollar", "$", 2),
        CurrencyInfo("INR", "Indian Rupee", "₹", 2),
        CurrencyInfo("EUR", "Euro", "€", 2),
        CurrencyInfo("GBP", "British Pound", "£", 2),
        CurrencyInfo("JPY", "Japanese Yen", "¥", 0),
        CurrencyInfo("KWD", "Kuwaiti Dinar", "KD", 3),
    )

    var fxRates: MutableMap<String, Double> = mutableMapOf(
        "USD" to 1.0,
        "INR" to 84.0,
        "EUR" to 0.92,
        "GBP" to 0.79,
        "JPY" to 150.0,
        "KWD" to 0.31,
    )

    var friends: MutableList<User> = mutableListOf(
        User(
            id = "u_alex",
            name = "Alex",
            email = "alex@example.com",
            upiId = "alex@upi",
            avatarColor = "#2563EB",
            createdAt = "2026-12-01T09:05:00Z",
        ),
        User(
            id = "u_maya",
            name = "Maya",
            email = "maya@example.com",
            avatarColor = "#FF652F",
            createdAt = "2026-12-01T09:06:00Z",
        ),
    )

    var groups: MutableList<Group> = mutableListOf(
        Group(
            id = "g_goa",
            name = "Goa Trip",
            groupType = GroupType.TRIP,
            memberIds = listOf("u_self", "u_alex", "u_maya"),
            simplifyDebts = true,
            defaultSplitMode = SplitMode.EQUAL,
            defaultCurrency = "USD",
            inviteCode = "GOA2026",
            inviteLink = "splitwiseclone://join/GOA2026",
        ),
        Group(
            id = "g_home",
            name = "Apartment",
            groupType = GroupType.HOME,
            memberIds = listOf("u_self", "u_alex"),
            simplifyDebts = true,
            defaultSplitMode = SplitMode.EQUAL,
            defaultCurrency = "INR",
            inviteCode = "HOME01",
            inviteLink = "splitwiseclone://join/HOME01",
        ),
    )

    var expenses: MutableList<Expense> = mutableListOf(
        Expense(
            id = "exp_1",
            groupId = "g_goa",
            description = "Beachside Dinner",
            totalMinor = 9000L,
            currency = "USD",
            category = ExpenseCategory.DINING,
            date = "2026-12-20",
            notes = "Seafood shack",
            payers = listOf(ExpensePayer("u_self", 9000L)),
            splitMode = SplitMode.EQUAL,
            shares = listOf(
                ExpenseShare("u_self", 3000L),
                ExpenseShare("u_alex", 3000L),
                ExpenseShare("u_maya", 3000L),
            ),
            createdBy = "u_self",
            createdAt = "2026-12-20T18:00:00Z",
            updatedAt = "2026-12-20T18:00:00Z",
        ),
        Expense(
            id = "exp_2",
            groupId = "g_home",
            description = "Groceries",
            totalMinor = 200000L,
            currency = "INR",
            category = ExpenseCategory.GROCERIES,
            date = "2026-12-22",
            notes = "Vegetables & milk",
            payers = listOf(ExpensePayer("u_alex", 200000L)),
            splitMode = SplitMode.EQUAL,
            shares = listOf(
                ExpenseShare("u_self", 100000L),
                ExpenseShare("u_alex", 100000L),
            ),
            createdBy = "u_alex",
            createdAt = "2026-12-22T11:00:00Z",
            updatedAt = "2026-12-22T11:00:00Z",
        ),
        Expense(
            id = "exp_deleted",
            groupId = null,
            description = "Old Coffee",
            totalMinor = 600L,
            currency = "USD",
            category = ExpenseCategory.DINING,
            date = "2026-12-18",
            notes = "Entered twice",
            payers = listOf(ExpensePayer("u_self", 600L)),
            splitMode = SplitMode.EQUAL,
            shares = listOf(
                ExpenseShare("u_self", 300L),
                ExpenseShare("u_alex", 300L),
            ),
            createdBy = "u_self",
            createdAt = "2026-12-18T10:00:00Z",
            updatedAt = "2026-12-19T10:00:00Z",
            isDeleted = true,
            deletedAt = "2026-12-19T10:00:00Z",
        ),
    )

    var settlements: MutableList<Settlement> = mutableListOf(
        Settlement(
            id = "st_1",
            groupId = "g_goa",
            fromUserId = "u_maya",
            toUserId = "u_self",
            amountMinor = 1000L,
            currency = "USD",
            paymentMethod = PaymentMethod.UPI,
            date = "2026-12-21",
            note = "Partial dinner payback",
            createdAt = "2026-12-21T12:00:00Z",
            updatedAt = "2026-12-21T12:00:00Z",
        ),
    )

    var recurringRules: MutableList<RecurringRule> = mutableListOf()

    var budgets: MutableList<Budget> = mutableListOf()
    var quickAddDraft: QuickAddDraft? = null
    var suggestedCategory: ExpenseCategory? = null
    var lastSettleFriend: SettleFriendRequest? = null

    var activities: MutableList<ActivityItem> = mutableListOf(
        ActivityItem(
            id = "act_1",
            activityType = ActivityType.EXPENSE_ADDED,
            timestamp = "2026-12-20T18:00:00Z",
            actorId = "u_self",
            groupId = "g_goa",
            expenseId = "exp_1",
            summary = "You added \"Beachside Dinner\" ($90.00)",
            currency = "USD",
            userNetImpactMinor = 6000L,
        ),
        ActivityItem(
            id = "act_2",
            activityType = ActivityType.SETTLEMENT_ADDED,
            timestamp = "2026-12-21T12:00:00Z",
            actorId = "u_maya",
            groupId = "g_goa",
            settlementId = "st_1",
            summary = "Maya paid you $10.00",
            currency = "USD",
            userNetImpactMinor = -1000L,
        ),
        ActivityItem(
            id = "act_3",
            activityType = ActivityType.EXPENSE_DELETED,
            timestamp = "2026-12-19T10:00:00Z",
            actorId = "u_self",
            expenseId = "exp_deleted",
            summary = "You deleted \"Old Coffee\" ($6.00)",
            currency = "USD",
            userNetImpactMinor = -300L,
        ),
    )

    // Captured calls for assertions
    var lastProfileUpdate: UpdateProfileRequest? = null
    var lastSettingsUpdate: UpdateSettingsRequest? = null
    var lastRecordedSettlement: RecordSettlementRequest? = null
    var lastSearchRequest: SearchExpensesRequest? = null
    var lastInsightsRequest: GetInsightsRequest? = null
    var lastActivityRequest: ListActivityRequest? = null
    var lastExportCsvRequest: ExportCsvRequest? = null
    var lastImportedBackupJson: String? = null
    var sampleDataCallCount: Int = 0
    var resetAllDataCallCount: Int = 0

    private var nextIdSeq = 100
    private fun nextId(prefix: String): String = "${prefix}_${++nextIdSeq}"

    private fun <T> maybeFail(): Result<T>? {
        val error = failNextCallWith ?: return null
        failNextCallWith = null
        return Result.failure(error)
    }

    private fun buildBootstrap(): BootstrapData = BootstrapData(
        currentUser = currentUser,
        settings = settings,
        currencies = currencies,
        fxRates = FxRatesSnapshot("USD", fxRates.toMap(), "2026-12-25T10:00:00Z"),
        friends = friends.map { user ->
            FriendSummary(
                user = user,
                balancesByCurrency = emptyList(),
                convertedNetMinor = 0L,
                displayCurrency = settings.defaultCurrency,
                sharedGroupCount = groups.count { user.id in it.memberIds },
            )
        },
        groups = groups.map { group ->
            GroupSummary(
                group = group,
                memberCount = group.memberIds.size,
                totalSpentByCurrency = emptyList(),
                yourBalancesByCurrency = emptyList(),
                yourConvertedNetMinor = 0L,
                displayCurrency = settings.defaultCurrency,
                expenseCount = expenses.count { !it.isDeleted && it.groupId == group.id },
            )
        },
        balances = BalancesSummary(
            displayCurrency = settings.defaultCurrency,
            simplifiedSuggestions = computeDefaultDebts(),
        ),
    )

    private fun computeDefaultDebts(groupId: String? = null): List<DebtEdge> {
        val edges = listOf(
            DebtEdge("u_alex", "u_self", "USD", 3000L, "g_goa"),
            DebtEdge("u_maya", "u_self", "USD", 2000L, "g_goa"),
            DebtEdge("u_self", "u_alex", "INR", 100000L, "g_home"),
        )
        return if (groupId == null) edges else edges.filter { it.groupId == groupId }
    }

    // ── Health & Bootstrap ────────────────────────────────────────────────────

    override fun engineVersion(): String = version

    override suspend fun ping(): Result<PingResponse> =
        maybeFail() ?: Result.success(PingResponse(version = version, status = "ok"))

    override suspend fun getBootstrap(): Result<BootstrapData> =
        maybeFail() ?: Result.success(buildBootstrap())

    override suspend fun loadSampleData(): Result<BootstrapData> {
        maybeFail<BootstrapData>()?.let { return it }
        sampleDataCallCount++
        settings = settings.copy(defaultCurrency = "USD", themeMode = EngineThemeMode.DARK)
        return Result.success(buildBootstrap())
    }

    override suspend fun resetAllData(): Result<BootstrapData> {
        maybeFail<BootstrapData>()?.let { return it }
        resetAllDataCallCount++
        friends.clear()
        groups.clear()
        expenses.clear()
        settlements.clear()
        recurringRules.clear()
        activities.clear()
        settings = AppSettings(defaultCurrency = "USD", themeMode = EngineThemeMode.SYSTEM)
        return Result.success(buildBootstrap())
    }

    // ── Profile & Settings ────────────────────────────────────────────────────

    override suspend fun getProfile(): Result<User> =
        maybeFail() ?: Result.success(currentUser)

    override suspend fun updateProfile(request: UpdateProfileRequest): Result<User> {
        maybeFail<User>()?.let { return it }
        lastProfileUpdate = request
        currentUser = currentUser.copy(
            name = request.name ?: currentUser.name,
            email = when (request.email) {
                null -> currentUser.email
                "" -> null
                else -> request.email
            },
            phone = when (request.phone) {
                null -> currentUser.phone
                "" -> null
                else -> request.phone
            },
            upiId = when (request.upiId) {
                null -> currentUser.upiId
                "" -> null
                else -> request.upiId
            },
            avatarColor = request.avatarColor ?: currentUser.avatarColor,
        )
        return Result.success(currentUser)
    }

    override suspend fun getSettings(): Result<AppSettings> =
        maybeFail() ?: Result.success(settings)

    override suspend fun updateSettings(request: UpdateSettingsRequest): Result<AppSettings> {
        maybeFail<AppSettings>()?.let { return it }
        lastSettingsUpdate = request
        settings = settings.copy(
            defaultCurrency = request.defaultCurrency ?: settings.defaultCurrency,
            themeMode = request.themeMode ?: settings.themeMode,
            appLockEnabled = request.appLockEnabled ?: settings.appLockEnabled,
            remindersEnabled = request.remindersEnabled ?: settings.remindersEnabled,
            reminderIntervalHours = request.reminderIntervalHours ?: settings.reminderIntervalHours,
        )
        return Result.success(settings)
    }

    // ── Currencies & FX ───────────────────────────────────────────────────────

    override suspend fun listCurrencies(): Result<List<CurrencyInfo>> =
        maybeFail() ?: Result.success(currencies)

    override suspend fun getFxRates(): Result<FxRatesSnapshot> =
        maybeFail() ?: Result.success(FxRatesSnapshot("USD", fxRates.toMap(), "2026-12-25T10:00:00Z"))

    val savedRates = mutableMapOf<String, Double>()
    var liveRates: Map<String, Double>? = null

    override suspend fun listExchangeRates(): Result<List<ExchangeRate>> =
        maybeFail() ?: Result.success(savedRates.map { (code, worth) -> ExchangeRate(code, code, worth) })

    override suspend fun setExchangeRate(request: SetExchangeRateRequest): Result<List<ExchangeRate>> {
        maybeFail<List<ExchangeRate>>()?.let { return it }
        savedRates[request.currency] = request.worth
        return listExchangeRates()
    }

    override suspend fun setLiveRates(request: SetLiveRatesRequest): Result<List<ExchangeRate>> {
        maybeFail<List<ExchangeRate>>()?.let { return it }
        liveRates = request.rates
        return listExchangeRates()
    }

    override suspend fun convertAmount(request: ConvertAmountRequest): Result<ConvertAmountResponse> {
        maybeFail<ConvertAmountResponse>()?.let { return it }
        val rFrom = fxRates[request.fromCurrency.uppercase()] ?: 1.0
        val rTo = fxRates[request.toCurrency.uppercase()] ?: 1.0
        val fromDigits = MoneyFormatter.minorUnitDigits(request.fromCurrency)
        val toDigits = MoneyFormatter.minorUnitDigits(request.toCurrency)
        val majorFrom = request.amountMinor / Math.pow(10.0, fromDigits.toDouble())
        val majorTo = (majorFrom / rFrom) * rTo
        val minorTo = Math.round(majorTo * Math.pow(10.0, toDigits.toDouble()))
        return Result.success(
            ConvertAmountResponse(
                fromCurrency = request.fromCurrency.uppercase(),
                toCurrency = request.toCurrency.uppercase(),
                fromAmountMinor = request.amountMinor,
                toAmountMinor = minorTo,
                rateUsed = rTo / rFrom,
            ),
        )
    }

    // ── Friends ───────────────────────────────────────────────────────────────

    override suspend fun listFriends(): Result<List<FriendSummary>> =
        maybeFail() ?: Result.success(buildBootstrap().friends)

    override suspend fun getFriendDetail(id: String): Result<FriendDetail> {
        maybeFail<FriendDetail>()?.let { return it }
        val user = friends.firstOrNull { it.id == id }
            ?: return Result.failure(SplitwiseEngineException("not_found", "Friend not found"))
        return Result.success(FriendDetail(user = user))
    }

    override suspend fun addFriend(request: AddFriendRequest): Result<User> {
        maybeFail<User>()?.let { return it }
        val user = User(
            id = nextId("u"),
            name = request.name,
            email = request.email,
            phone = request.phone,
            upiId = request.upiId,
            avatarColor = request.avatarColor ?: "#1CC29F",
        )
        friends.add(user)
        return Result.success(user)
    }

    override suspend fun updateFriend(request: UpdateFriendRequest): Result<User> {
        maybeFail<User>()?.let { return it }
        val idx = friends.indexOfFirst { it.id == request.id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Friend not found"))
        val updated = friends[idx].copy(name = request.name ?: friends[idx].name)
        friends[idx] = updated
        return Result.success(updated)
    }

    override suspend fun removeFriend(id: String): Result<DeleteAck> {
        maybeFail<DeleteAck>()?.let { return it }
        friends.removeAll { it.id == id }
        return Result.success(DeleteAck(true, id))
    }

    // ── Groups ────────────────────────────────────────────────────────────────

    override suspend fun listGroups(includeArchived: Boolean): Result<List<GroupSummary>> =
        maybeFail() ?: Result.success(
            buildBootstrap().groups.filter { includeArchived || !it.group.isArchived },
        )

    override suspend fun getGroupTotals(id: String, month: String?) =
        Result.success(emptyList<com.splitwiseclone.bridge.GroupTotals>())

    override suspend fun getGroupDetail(id: String): Result<GroupDetail> {
        maybeFail<GroupDetail>()?.let { return it }
        val group = groups.firstOrNull { it.id == id }
            ?: return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        return Result.success(
            GroupDetail(
                group = group,
                members = (listOf(currentUser) + friends).filter { it.id in group.memberIds },
                memberBalances = listOf(MemberBalance(currentUser.id, group.defaultCurrency, 0L, 0L, 0L)),
                simplifiedDebts = computeDefaultDebts(id),
                activeDebts = computeDefaultDebts(id),
                expenses = expenses.filter { !it.isDeleted && it.groupId == id },
                settlements = settlements.filter { !it.isDeleted && it.groupId == id },
            ),
        )
    }

    override suspend fun createGroup(request: CreateGroupRequest): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val group = Group(
            id = nextId("g"),
            name = request.name,
            groupType = request.groupType,
            memberIds = request.memberIds,
            simplifyDebts = request.simplifyDebts ?: true,
            defaultSplitMode = request.defaultSplitMode ?: SplitMode.EQUAL,
            defaultCurrency = request.defaultCurrency ?: settings.defaultCurrency,
            inviteCode = "INV123",
            inviteLink = "splitwiseclone://join/INV123",
        )
        groups.add(group)
        return Result.success(group)
    }

    override suspend fun updateGroup(request: UpdateGroupRequest): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val idx = groups.indexOfFirst { it.id == request.id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        val updated = groups[idx].copy(name = request.name ?: groups[idx].name)
        groups[idx] = updated
        return Result.success(updated)
    }

    override suspend fun archiveGroup(id: String, archived: Boolean): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val idx = groups.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        val updated = groups[idx].copy(isArchived = archived)
        groups[idx] = updated
        return Result.success(updated)
    }

    override suspend fun deleteGroup(id: String): Result<DeleteAck> {
        maybeFail<DeleteAck>()?.let { return it }
        groups.removeAll { it.id == id }
        return Result.success(DeleteAck(true, id))
    }

    override suspend fun addGroupMember(groupId: String, userId: String): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val idx = groups.indexOfFirst { it.id == groupId }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        val g = groups[idx]
        val updated = g.copy(memberIds = (g.memberIds + userId).distinct())
        groups[idx] = updated
        return Result.success(updated)
    }

    override suspend fun removeGroupMember(groupId: String, userId: String): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val idx = groups.indexOfFirst { it.id == groupId }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        val g = groups[idx]
        val updated = g.copy(memberIds = g.memberIds.filterNot { it == userId })
        groups[idx] = updated
        return Result.success(updated)
    }

    override suspend fun regenerateInviteCode(id: String): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val idx = groups.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Group not found"))
        val code = nextId("CODE").uppercase()
        val updated = groups[idx].copy(inviteCode = code, inviteLink = "splitwiseclone://join/$code")
        groups[idx] = updated
        return Result.success(updated)
    }

    override suspend fun joinGroupByInvite(inviteCode: String): Result<Group> {
        maybeFail<Group>()?.let { return it }
        val group = groups.firstOrNull { it.inviteCode.equals(inviteCode, ignoreCase = true) }
            ?: return Result.failure(SplitwiseEngineException("not_found", "Invalid invite code"))
        return Result.success(group)
    }

    // ── Split Preview & Expenses ──────────────────────────────────────────────

    override suspend fun previewSplit(request: PreviewSplitRequest): Result<SplitPreviewResponse> =
        maybeFail() ?: Result.success(
            SplitPreviewResponse(
                totalMinor = request.totalMinor,
                currency = request.currency,
                splitMode = when (request.splitInput) {
                    is SplitInput.Equal -> SplitMode.EQUAL
                    is SplitInput.Exact -> SplitMode.EXACT
                    is SplitInput.Percent -> SplitMode.PERCENT
                    is SplitInput.Shares -> SplitMode.SHARES
                    is SplitInput.Adjustment -> SplitMode.ADJUSTMENT
                    is SplitInput.Itemized -> SplitMode.ITEMIZED
                },
                payers = request.payers,
            ),
        )

    override suspend fun previewItemized(receipt: ItemizedReceiptInput): Result<ItemizedBreakdown> {
        maybeFail<ItemizedBreakdown>()?.let { return it }
        val subtotal = receipt.items.sumOf { it.amountMinor }
        return Result.success(
            ItemizedBreakdown(
                subtotalMinor = subtotal,
                taxMinor = receipt.taxMinor,
                tipMinor = receipt.tipMinor,
                discountMinor = receipt.discountMinor,
                totalMinor = subtotal + receipt.taxMinor + receipt.tipMinor - receipt.discountMinor,
                perUser = emptyList<ItemizedUserBreakdown>(),
            ),
        )
    }

    override suspend fun addExpense(request: CreateExpenseRequest): Result<Expense> {
        maybeFail<Expense>()?.let { return it }
        val exp = Expense(
            id = nextId("exp"),
            groupId = request.groupId,
            description = request.description,
            totalMinor = request.totalMinor,
            currency = request.currency,
            category = request.category,
            date = request.date,
            notes = request.notes.orEmpty(),
            receiptUri = request.receiptUri,
            payers = request.payers,
            splitMode = SplitMode.EQUAL,
            itemized = (request.splitInput as? SplitInput.Itemized)?.receipt,
            createdBy = currentUser.id,
        )
        expenses.add(exp)
        return Result.success(exp)
    }

    override suspend fun updateExpense(request: UpdateExpenseRequest): Result<Expense> {
        maybeFail<Expense>()?.let { return it }
        val idx = expenses.indexOfFirst { it.id == request.id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Expense not found"))
        val updated = expenses[idx].copy(
            description = request.description,
            totalMinor = request.totalMinor,
            currency = request.currency,
            category = request.category,
            date = request.date,
            notes = request.notes.orEmpty(),
            groupId = request.groupId,
            receiptUri = request.receiptUri,
        )
        expenses[idx] = updated
        return Result.success(updated)
    }

    override suspend fun getExpense(id: String): Result<Expense> {
        maybeFail<Expense>()?.let { return it }
        val exp = expenses.firstOrNull { it.id == id }
            ?: return Result.failure(SplitwiseEngineException("not_found", "Expense not found"))
        return Result.success(exp)
    }

    override suspend fun deleteExpense(id: String): Result<Expense> {
        maybeFail<Expense>()?.let { return it }
        val idx = expenses.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Expense not found"))
        val deleted = expenses[idx].copy(isDeleted = true, deletedAt = "2026-12-25T10:00:00Z")
        expenses[idx] = deleted
        return Result.success(deleted)
    }

    override suspend fun restoreExpense(id: String): Result<Expense> {
        maybeFail<Expense>()?.let { return it }
        val idx = expenses.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Expense not found"))
        val restored = expenses[idx].copy(isDeleted = false, deletedAt = null)
        expenses[idx] = restored
        activities.add(
            ActivityItem(
                id = nextId("act"),
                activityType = ActivityType.EXPENSE_RESTORED,
                timestamp = "2026-12-25T10:15:00Z",
                actorId = currentUser.id,
                groupId = restored.groupId,
                expenseId = restored.id,
                summary = "You restored \"${restored.description}\"",
            ),
        )
        return Result.success(restored)
    }

    override suspend fun listExpenses(request: SearchExpensesRequest): Result<List<Expense>> =
        searchExpenses(request)

    override suspend fun searchExpenses(request: SearchExpensesRequest): Result<List<Expense>> {
        maybeFail<List<Expense>>()?.let { return it }
        lastSearchRequest = request
        val filtered = expenses.filter { exp ->
            (request.includeDeleted || !exp.isDeleted) &&
                (request.groupId == null || exp.groupId == request.groupId) &&
                (request.friendId == null ||
                    exp.payers.any { it.userId == request.friendId } ||
                    exp.shares.any { it.userId == request.friendId }) &&
                (request.category == null || exp.category == request.category) &&
                (request.currency == null || exp.currency.equals(request.currency, ignoreCase = true)) &&
                (request.startDate == null || exp.date >= request.startDate) &&
                (request.endDate == null || exp.date <= request.endDate) &&
                (request.minAmountMinor == null || exp.totalMinor >= request.minAmountMinor) &&
                (request.maxAmountMinor == null || exp.totalMinor <= request.maxAmountMinor) &&
                (request.query.isNullOrBlank() ||
                    exp.description.contains(request.query, ignoreCase = true) ||
                    exp.notes.contains(request.query, ignoreCase = true))
        }
        return Result.success(filtered)
    }

    // ── Comments ──────────────────────────────────────────────────────────────

    override suspend fun addComment(request: AddCommentRequest): Result<ExpenseComment> =
        maybeFail() ?: Result.success(
            ExpenseComment(nextId("cmt"), request.authorId ?: currentUser.id, request.body, "2026-12-25T10:00:00Z"),
        )

    override suspend fun deleteComment(expenseId: String, commentId: String): Result<DeleteCommentAck> =
        maybeFail() ?: Result.success(DeleteCommentAck(true, expenseId, commentId))

    // ── Recurring Rules ───────────────────────────────────────────────────────

    override suspend fun listRecurring(): Result<List<RecurringRule>> =
        maybeFail() ?: Result.success(recurringRules.toList())

    override suspend fun createRecurring(request: CreateRecurringRequest): Result<RecurringRule> {
        maybeFail<RecurringRule>()?.let { return it }
        val rule = RecurringRule(
            id = nextId("rec"),
            groupId = request.groupId,
            description = request.description,
            totalMinor = request.totalMinor,
            currency = request.currency,
            category = request.category,
            notes = request.notes.orEmpty(),
            payers = request.payers,
            splitInput = request.splitInput,
            frequency = request.frequency,
            startDate = request.startDate,
            anchorDay = 1,
            nextDueDate = request.startDate,
            endDate = request.endDate,
        )
        recurringRules.add(rule)
        return Result.success(rule)
    }

    override suspend fun updateRecurring(request: UpdateRecurringRequest): Result<RecurringRule> {
        maybeFail<RecurringRule>()?.let { return it }
        val idx = recurringRules.indexOfFirst { it.id == request.id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Rule not found"))
        val updated = recurringRules[idx].copy(active = request.active ?: recurringRules[idx].active)
        recurringRules[idx] = updated
        return Result.success(updated)
    }

    override suspend fun deleteRecurring(id: String): Result<DeleteAck> {
        maybeFail<DeleteAck>()?.let { return it }
        recurringRules.removeAll { it.id == id }
        return Result.success(DeleteAck(true, id))
    }

    override suspend fun generateDueRecurring(todayDate: String): Result<GenerateRecurringResponse> =
        maybeFail() ?: Result.success(GenerateRecurringResponse())

    // ── Balances, Debts & Settlements ─────────────────────────────────────────

    override suspend fun getBalancesSummary(): Result<BalancesSummary> =
        maybeFail() ?: Result.success(buildBootstrap().balances)

    override suspend fun getSimplifiedDebts(request: GetSimplifiedDebtsRequest): Result<List<DebtEdge>> =
        maybeFail() ?: Result.success(computeDefaultDebts(request.groupId))

    override suspend fun buildUpiUri(request: BuildUpiUriRequest): Result<UpiUriResponse> {
        maybeFail<UpiUriResponse>()?.let { return it }
        val cur = request.currency ?: "INR"
        val decimal = MoneyFormatter.toPlainDecimal(request.amountMinor, cur)
        val encodedName = URLEncoder.encode(request.payeeName, "UTF-8")
        val encodedNote = URLEncoder.encode(request.note ?: "Settle up", "UTF-8")
        return Result.success(
            UpiUriResponse("upi://pay?pa=${request.payeeUpiId}&pn=$encodedName&am=$decimal&cu=$cur&tn=$encodedNote"),
        )
    }

    override suspend fun recordSettlement(request: RecordSettlementRequest): Result<Settlement> {
        maybeFail<Settlement>()?.let { return it }
        lastRecordedSettlement = request
        val recorded = Settlement(
            id = nextId("st"),
            groupId = request.groupId,
            fromUserId = request.fromUserId,
            toUserId = request.toUserId,
            amountMinor = request.amountMinor,
            currency = request.currency,
            paymentMethod = request.paymentMethod,
            date = request.date,
            note = request.note.orEmpty(),
            createdAt = "2026-12-25T10:30:00Z",
            updatedAt = "2026-12-25T10:30:00Z",
        )
        settlements.add(recorded)
        return Result.success(recorded)
    }

    override suspend fun updateSettlement(request: UpdateSettlementRequest): Result<Settlement> {
        maybeFail<Settlement>()?.let { return it }
        val idx = settlements.indexOfFirst { it.id == request.id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Settlement not found"))
        val updated = settlements[idx].copy(amountMinor = request.amountMinor ?: settlements[idx].amountMinor)
        settlements[idx] = updated
        return Result.success(updated)
    }

    override suspend fun deleteSettlement(id: String): Result<DeleteAck> {
        maybeFail<DeleteAck>()?.let { return it }
        val idx = settlements.indexOfFirst { it.id == id }
        if (idx < 0) return Result.failure(SplitwiseEngineException("not_found", "Settlement not found"))
        settlements[idx] = settlements[idx].copy(isDeleted = true)
        return Result.success(DeleteAck(true, id))
    }

    override suspend fun listSettlements(request: ListSettlementsRequest): Result<List<Settlement>> {
        maybeFail<List<Settlement>>()?.let { return it }
        return Result.success(
            settlements.filter { s ->
                (request.includeDeleted || !s.isDeleted) &&
                    (request.groupId == null || s.groupId == request.groupId) &&
                    (request.friendId == null || s.fromUserId == request.friendId || s.toUserId == request.friendId)
            },
        )
    }

    // ── Activity & Insights ───────────────────────────────────────────────────

    override suspend fun listActivity(request: ListActivityRequest): Result<List<ActivityItem>> {
        maybeFail<List<ActivityItem>>()?.let { return it }
        lastActivityRequest = request
        val filtered = activities.filter { item ->
            (request.groupId == null || item.groupId == request.groupId) &&
                (request.activityType == null || item.activityType == request.activityType) &&
                (request.query.isNullOrBlank() || item.summary.contains(request.query, ignoreCase = true))
        }
        return Result.success(if (request.limit != null) filtered.take(request.limit) else filtered)
    }

    override suspend fun getInsights(request: GetInsightsRequest): Result<InsightsResponse> {
        maybeFail<InsightsResponse>()?.let { return it }
        lastInsightsRequest = request
        val active = expenses.filter { !it.isDeleted && (request.groupId == null || it.groupId == request.groupId) }
        val currency = request.currency ?: settings.defaultCurrency
        val total = active.sumOf { it.totalMinor }
        return Result.success(
            InsightsResponse(
                currency = currency,
                monthlyTrend = listOf(MonthlyTrendPoint("2026-12", total, total / 2, total)),
                categoryBreakdown = listOf(
                    CategoryBreakdownItem(ExpenseCategory.DINING, 9000L, 3000L, 5000L, 1),
                    CategoryBreakdownItem(ExpenseCategory.GROCERIES, 2000L, 1000L, 5000L, 1),
                ),
                memberTotals = listOf(
                    MemberInsightTotal("u_self", "Priya", 9000L, 3000L, 6000L),
                    MemberInsightTotal("u_alex", "Alex", 2000L, 4000L, -2000L),
                ),
                groupTotals = listOf(
                    GroupInsightTotal("g_goa", "Goa Trip", 9000L, 3000L, 1),
                    GroupInsightTotal(null, "Non-group", 2000L, 1000L, 1),
                ),
                totalSpentMinor = total,
                yourTotalShareMinor = total / 2,
                yourTotalPaidMinor = total,
                expenseCount = active.size,
            ),
        )
    }

    // ── Quick add, Budgets & Friend settlement ────────────────────────────────

    override suspend fun settleFriend(request: SettleFriendRequest): Result<List<Settlement>> {
        maybeFail<List<Settlement>>()?.let { return it }
        lastSettleFriend = request
        return Result.success(emptyList())
    }

    override suspend fun buildQr(text: String): Result<QrCode> =
        maybeFail() ?: Result.success(QrCode(size = 1, modules = "1"))

    // Sharing is tested against the real engine, in GroupSyncTest.
    override suspend fun shareGroup(groupId: String, yourName: String?) = notFaked<SharedGroupInfo>()
    override suspend fun useAccount(request: UseAccountRequest) = notFaked<Boolean>()
    override suspend fun signOut() = notFaked<Unit>()
    override suspend fun newCode() = notFaked<String>()
    override suspend fun markGroupOnline(groupId: String) = notFaked<Unit>()
    override suspend fun dropSharedGroup(groupId: String) = notFaked<DeleteAck>()
    override suspend fun listGroupsToLeave() = Result.success(emptyList<String>())
    override suspend fun markGroupLeft(code: String) = notFaked<Unit>()
    override suspend fun listSharedGroups() = Result.success(emptyList<SharedGroupInfo>())
    override suspend fun sharedChanges(groupId: String) = notFaked<List<SharedRecord>>()
    override suspend fun markSharedPushed(groupId: String, records: List<SharedRecord>) = notFaked<Boolean>()
    override suspend fun applySharedRecords(groupId: String, records: List<SharedRecord>, cursorMs: Long) =
        notFaked<Boolean>()
    override suspend fun previewSharedGroup(records: List<SharedRecord>) = notFaked<SharedGroupPreview>()
    override suspend fun joinSharedGroup(request: JoinSharedGroupRequest) = notFaked<Group>()
    override suspend fun findShareCode(text: String) = Result.success<String?>(null)
    private fun <T> notFaked(): Result<T> = Result.failure(UnsupportedOperationException("not faked"))

    override suspend fun parseQuickAdd(text: String, todayDate: String): Result<QuickAddDraft> =
        maybeFail() ?: Result.success(
            quickAddDraft ?: QuickAddDraft(
                description = text,
                currency = settings.defaultCurrency,
                date = todayDate,
                participantIds = listOf(currentUser.id),
                payerId = currentUser.id,
            ),
        )

    override suspend fun suggestCategory(description: String): Result<CategorySuggestion> =
        maybeFail() ?: Result.success(CategorySuggestion(suggestedCategory))

    override suspend fun listBudgets(month: String): Result<List<BudgetStatus>> =
        maybeFail() ?: Result.success(
            budgets.map { BudgetStatus(budget = it, month = month, remainingMinor = it.amountMinor) },
        )

    override suspend fun setBudget(request: SetBudgetRequest): Result<Budget> {
        maybeFail<Budget>()?.let { return it }
        val budget = Budget(nextId("bud"), request.category, request.amountMinor, request.currency)
        budgets.removeAll { it.category == request.category }
        budgets.add(budget)
        return Result.success(budget)
    }

    override suspend fun deleteBudget(id: String): Result<DeleteAck> {
        maybeFail<DeleteAck>()?.let { return it }
        budgets.removeAll { it.id == id }
        return Result.success(DeleteAck(true, id))
    }

    // ── Export / Import ───────────────────────────────────────────────────────

    override suspend fun exportCsv(request: ExportCsvRequest): Result<ExportFileResponse> {
        maybeFail<ExportFileResponse>()?.let { return it }
        lastExportCsvRequest = request
        return Result.success(
            ExportFileResponse(
                filename = "splitwise_export.csv",
                mimeType = "text/csv",
                content = "id,description,amount\nexp_1,Beachside Dinner,90.00\n",
            ),
        )
    }

    override suspend fun exportBackupJson(): Result<ExportFileResponse> =
        maybeFail() ?: Result.success(
            ExportFileResponse(
                filename = "splitwise_backup.json",
                mimeType = "application/json",
                content = """{"version":1,"current_user":"u_self"}""",
            ),
        )

    override suspend fun importBackupJson(jsonContent: String): Result<BootstrapData> {
        maybeFail<BootstrapData>()?.let { return it }
        lastImportedBackupJson = jsonContent
        if (!jsonContent.contains("version")) {
            return Result.failure(SplitwiseEngineException("import_error", "Missing backup version"))
        }
        settings = settings.copy(themeMode = EngineThemeMode.LIGHT, defaultCurrency = "EUR")
        return Result.success(buildBootstrap())
    }
}
