package com.splitwiseclone.bridge

/**
 * Clean async interface over all 62 `splitwise-core` commands.
 * Production uses [RustJniEngine] (dispatched on `Dispatchers.IO`); unit tests use fakes.
 */
interface SplitwiseEngine {
    // Health & Bootstrap
    fun engineVersion(): String
    suspend fun ping(): Result<PingResponse>
    suspend fun getBootstrap(): Result<BootstrapData>
    suspend fun loadSampleData(): Result<BootstrapData>
    suspend fun resetAllData(): Result<BootstrapData>

    // Profile & Settings
    suspend fun getProfile(): Result<User>
    suspend fun updateProfile(request: UpdateProfileRequest): Result<User>
    suspend fun getSettings(): Result<AppSettings>
    suspend fun updateSettings(request: UpdateSettingsRequest): Result<AppSettings>

    // Currencies & FX
    suspend fun listCurrencies(): Result<List<CurrencyInfo>>
    suspend fun getFxRates(): Result<FxRatesSnapshot>
    /** What every other currency is worth in the main one. */
    suspend fun listExchangeRates(): Result<List<ExchangeRate>>
    suspend fun setExchangeRate(request: SetExchangeRateRequest): Result<List<ExchangeRate>>
    suspend fun setLiveRates(request: SetLiveRatesRequest): Result<List<ExchangeRate>>
    suspend fun convertAmount(request: ConvertAmountRequest): Result<ConvertAmountResponse>

    // Friends
    suspend fun listFriends(): Result<List<FriendSummary>>
    suspend fun getFriendDetail(id: String): Result<FriendDetail>
    suspend fun addFriend(request: AddFriendRequest): Result<User>
    suspend fun updateFriend(request: UpdateFriendRequest): Result<User>
    suspend fun removeFriend(id: String): Result<DeleteAck>

    // Groups
    suspend fun listGroups(includeArchived: Boolean = false): Result<List<GroupSummary>>
    suspend fun getGroupDetail(id: String): Result<GroupDetail>

    /** [month] is `YYYY-MM`; null means since the start. */
    suspend fun getGroupTotals(id: String, month: String?): Result<List<GroupTotals>>
    suspend fun createGroup(request: CreateGroupRequest): Result<Group>
    suspend fun updateGroup(request: UpdateGroupRequest): Result<Group>
    suspend fun archiveGroup(id: String, archived: Boolean): Result<Group>
    suspend fun deleteGroup(id: String): Result<DeleteAck>
    suspend fun addGroupMember(groupId: String, userId: String): Result<Group>
    suspend fun removeGroupMember(groupId: String, userId: String): Result<Group>
    suspend fun regenerateInviteCode(id: String): Result<Group>
    suspend fun joinGroupByInvite(inviteCode: String): Result<Group>

    // Split Preview & Expenses
    suspend fun previewSplit(request: PreviewSplitRequest): Result<SplitPreviewResponse>
    suspend fun previewItemized(receipt: ItemizedReceiptInput): Result<ItemizedBreakdown>
    suspend fun addExpense(request: CreateExpenseRequest): Result<Expense>
    suspend fun updateExpense(request: UpdateExpenseRequest): Result<Expense>
    suspend fun getExpense(id: String): Result<Expense>
    suspend fun deleteExpense(id: String): Result<Expense>
    suspend fun restoreExpense(id: String): Result<Expense>
    suspend fun listExpenses(request: SearchExpensesRequest = SearchExpensesRequest()): Result<List<Expense>>
    suspend fun searchExpenses(request: SearchExpensesRequest): Result<List<Expense>>

    // Comments
    suspend fun addComment(request: AddCommentRequest): Result<ExpenseComment>
    suspend fun deleteComment(expenseId: String, commentId: String): Result<DeleteCommentAck>

    // Recurring Rules
    suspend fun listRecurring(): Result<List<RecurringRule>>
    suspend fun createRecurring(request: CreateRecurringRequest): Result<RecurringRule>
    suspend fun updateRecurring(request: UpdateRecurringRequest): Result<RecurringRule>
    suspend fun deleteRecurring(id: String): Result<DeleteAck>
    suspend fun generateDueRecurring(todayDate: String): Result<GenerateRecurringResponse>

    // Balances, Debts & Settlements
    suspend fun getBalancesSummary(): Result<BalancesSummary>
    suspend fun getSimplifiedDebts(request: GetSimplifiedDebtsRequest = GetSimplifiedDebtsRequest()): Result<List<DebtEdge>>
    suspend fun buildUpiUri(request: BuildUpiUriRequest): Result<UpiUriResponse>
    suspend fun recordSettlement(request: RecordSettlementRequest): Result<Settlement>
    suspend fun updateSettlement(request: UpdateSettlementRequest): Result<Settlement>
    suspend fun deleteSettlement(id: String): Result<DeleteAck>
    suspend fun listSettlements(request: ListSettlementsRequest = ListSettlementsRequest()): Result<List<Settlement>>
    suspend fun settleFriend(request: SettleFriendRequest): Result<List<Settlement>>
    suspend fun buildQr(text: String): Result<QrCode>

    // Quick add
    suspend fun parseQuickAdd(text: String, todayDate: String): Result<QuickAddDraft>
    suspend fun suggestCategory(description: String): Result<CategorySuggestion>

    // Budgets
    suspend fun listBudgets(month: String): Result<List<BudgetStatus>>
    suspend fun setBudget(request: SetBudgetRequest): Result<Budget>
    suspend fun deleteBudget(id: String): Result<DeleteAck>

    // Activity & Insights
    suspend fun listActivity(request: ListActivityRequest = ListActivityRequest()): Result<List<ActivityItem>>
    suspend fun getInsights(request: GetInsightsRequest = GetInsightsRequest()): Result<InsightsResponse>

    // Export / Import
    suspend fun exportCsv(request: ExportCsvRequest = ExportCsvRequest()): Result<ExportFileResponse>
    suspend fun exportBackupJson(): Result<ExportFileResponse>
    suspend fun importBackupJson(jsonContent: String): Result<BootstrapData>

    // Accounts, and groups shared between people
    suspend fun shareGroup(groupId: String, yourName: String?): Result<SharedGroupInfo>
    /** Makes everything on this phone belong to the account. True unless it did already. */
    suspend fun useAccount(request: UseAccountRequest): Result<Boolean>

    /** Empties the phone, apart from settings that are about the phone itself. */
    suspend fun signOut(): Result<Unit>
    suspend fun newCode(): Result<String>
    suspend fun markGroupOnline(groupId: String): Result<Unit>

    /** Takes a group off this phone without touching it anywhere else. */
    suspend fun dropSharedGroup(groupId: String): Result<DeleteAck>

    /** Codes of groups deleted here that the account still has to leave. */
    suspend fun listGroupsToLeave(): Result<List<String>>
    suspend fun markGroupLeft(code: String): Result<Unit>
    suspend fun listSharedGroups(): Result<List<SharedGroupInfo>>
    suspend fun sharedChanges(groupId: String): Result<List<SharedRecord>>
    suspend fun markSharedPushed(groupId: String, records: List<SharedRecord>): Result<Boolean>
    suspend fun applySharedRecords(groupId: String, records: List<SharedRecord>, cursorMs: Long): Result<Boolean>
    suspend fun previewSharedGroup(records: List<SharedRecord>): Result<SharedGroupPreview>
    suspend fun joinSharedGroup(request: JoinSharedGroupRequest): Result<Group>
    suspend fun findShareCode(text: String): Result<String?>
}

/** The person in [known] with this name, or a new friend if there is none yet. */
suspend fun SplitwiseEngine.findOrAddPerson(name: String, known: List<User>): Result<User> =
    known.firstOrNull { it.name.equals(name, ignoreCase = true) }
        ?.let { Result.success(it) }
        ?: addFriend(AddFriendRequest(name = name))
