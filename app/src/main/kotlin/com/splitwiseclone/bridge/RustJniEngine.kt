package com.splitwiseclone.bridge

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Production [SplitwiseEngine] backed by the Rust JNI library `libsplitwise_core.so`.
 *
 * Unit commands omit `"payload"` completely to match `splitwise-core`'s tagged serde enum;
 * payload commands wrap their serialized request DTO under `"payload"`.
 */
class RustJniEngine(
    private val dataDir: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val json: Json = SplitwiseJson,
) : SplitwiseEngine {

    override fun engineVersion(): String {
        if (!NativeBridge.isLoaded) return "unavailable"
        return runCatching { NativeBridge.getEngineVersion() }.getOrDefault("unknown")
    }

    private suspend fun <T> callUnit(
        cmd: String,
        responseSerializer: KSerializer<T>,
    ): Result<T> = execute(cmd = cmd, payloadElement = null, responseSerializer = responseSerializer)

    private suspend fun <Req, Res> callPayload(
        cmd: String,
        request: Req,
        requestSerializer: KSerializer<Req>,
        responseSerializer: KSerializer<Res>,
    ): Result<Res> {
        val payload = runCatching {
            json.encodeToJsonElement(requestSerializer, request)
        }.getOrElse { error ->
            return Result.failure(
                SplitwiseEngineException("invalid_json", error.message ?: "Failed to encode $cmd request"),
            )
        }
        return execute(cmd = cmd, payloadElement = payload, responseSerializer = responseSerializer)
    }

    private suspend fun <T> execute(
        cmd: String,
        payloadElement: JsonElement?,
        responseSerializer: KSerializer<T>,
    ): Result<T> = withContext(ioDispatcher) {
        if (!NativeBridge.isLoaded) {
            val cause = NativeBridge.loadFailure()?.message ?: "Native library not loaded"
            return@withContext Result.failure(
                SplitwiseEngineException("internal_error", "Splitwise native engine unavailable: $cause"),
            )
        }

        val requestJson = buildJsonObject {
            put("cmd", cmd)
            if (payloadElement != null) {
                put("payload", payloadElement)
            }
        }.toString()

        val rawResponse = try {
            NativeBridge.executeCommand(dataDir, requestJson)
        } catch (t: Throwable) {
            return@withContext Result.failure(
                SplitwiseEngineException("internal_error", t.message ?: "Native call failed for $cmd"),
            )
        }

        val envelope = try {
            json.decodeFromString(EngineResponse.serializer(), rawResponse)
        } catch (t: Throwable) {
            return@withContext Result.failure(
                SplitwiseEngineException(
                    "invalid_json",
                    "Failed to parse engine response for $cmd: ${t.message}",
                ),
            )
        }

        if (!envelope.ok) {
            val err = envelope.error ?: EngineError("internal_error", "Unknown engine error for $cmd")
            return@withContext Result.failure(SplitwiseEngineException(err.code, err.message))
        }

        val dataElement = envelope.data ?: return@withContext Result.failure(
            SplitwiseEngineException("invalid_json", "Engine returned null data for $cmd"),
        )

        try {
            Result.success(json.decodeFromJsonElement(responseSerializer, dataElement))
        } catch (t: Throwable) {
            Result.failure(
                SplitwiseEngineException(
                    "invalid_json",
                    "Failed to decode response payload for $cmd: ${t.message}",
                ),
            )
        }
    }

    // ── Health & Bootstrap ────────────────────────────────────────────────────

    override suspend fun ping(): Result<PingResponse> =
        callUnit("ping", PingResponse.serializer())

    override suspend fun getBootstrap(): Result<BootstrapData> =
        callUnit("get_bootstrap", BootstrapData.serializer())

    override suspend fun loadSampleData(): Result<BootstrapData> =
        callUnit("load_sample_data", BootstrapData.serializer())

    override suspend fun resetAllData(): Result<BootstrapData> =
        callUnit("reset_all_data", BootstrapData.serializer())

    // ── Profile & Settings ────────────────────────────────────────────────────

    override suspend fun getProfile(): Result<User> =
        callUnit("get_profile", User.serializer())

    override suspend fun updateProfile(request: UpdateProfileRequest): Result<User> =
        callPayload("update_profile", request, UpdateProfileRequest.serializer(), User.serializer())

    override suspend fun getSettings(): Result<AppSettings> =
        callUnit("get_settings", AppSettings.serializer())

    override suspend fun updateSettings(request: UpdateSettingsRequest): Result<AppSettings> =
        callPayload("update_settings", request, UpdateSettingsRequest.serializer(), AppSettings.serializer())

    // ── Currencies & FX ───────────────────────────────────────────────────────

    override suspend fun listCurrencies(): Result<List<CurrencyInfo>> =
        callUnit("list_currencies", ListSerializer(CurrencyInfo.serializer()))

    override suspend fun getFxRates(): Result<FxRatesSnapshot> =
        callUnit("get_fx_rates", FxRatesSnapshot.serializer())

    override suspend fun listExchangeRates(): Result<List<ExchangeRate>> =
        callUnit("list_exchange_rates", ListSerializer(ExchangeRate.serializer()))

    override suspend fun setExchangeRate(request: SetExchangeRateRequest): Result<List<ExchangeRate>> =
        callPayload(
            "set_exchange_rate",
            request,
            SetExchangeRateRequest.serializer(),
            ListSerializer(ExchangeRate.serializer()),
        )

    override suspend fun setLiveRates(request: SetLiveRatesRequest): Result<List<ExchangeRate>> =
        callPayload("set_live_rates", request, SetLiveRatesRequest.serializer(), ListSerializer(ExchangeRate.serializer()))

    override suspend fun convertAmount(request: ConvertAmountRequest): Result<ConvertAmountResponse> =
        callPayload("convert_amount", request, ConvertAmountRequest.serializer(), ConvertAmountResponse.serializer())

    // ── Friends ───────────────────────────────────────────────────────────────

    override suspend fun listFriends(): Result<List<FriendSummary>> =
        callUnit("list_friends", ListSerializer(FriendSummary.serializer()))

    override suspend fun getFriendDetail(id: String): Result<FriendDetail> =
        callPayload("get_friend_detail", IdRequest(id), IdRequest.serializer(), FriendDetail.serializer())

    override suspend fun addFriend(request: AddFriendRequest): Result<User> =
        callPayload("add_friend", request, AddFriendRequest.serializer(), User.serializer())

    override suspend fun updateFriend(request: UpdateFriendRequest): Result<User> =
        callPayload("update_friend", request, UpdateFriendRequest.serializer(), User.serializer())

    override suspend fun removeFriend(id: String): Result<DeleteAck> =
        callPayload("remove_friend", IdRequest(id), IdRequest.serializer(), DeleteAck.serializer())

    // ── Groups ────────────────────────────────────────────────────────────────

    override suspend fun listGroups(includeArchived: Boolean): Result<List<GroupSummary>> =
        callPayload(
            "list_groups",
            ListGroupsRequest(includeArchived = includeArchived),
            ListGroupsRequest.serializer(),
            ListSerializer(GroupSummary.serializer()),
        )

    override suspend fun getGroupDetail(id: String): Result<GroupDetail> =
        callPayload("get_group_detail", IdRequest(id), IdRequest.serializer(), GroupDetail.serializer())

    override suspend fun getGroupTotals(id: String, month: String?): Result<List<GroupTotals>> =
        callPayload(
            "get_group_totals",
            GroupTotalsRequest(id, month),
            GroupTotalsRequest.serializer(),
            ListSerializer(GroupTotals.serializer()),
        )

    override suspend fun createGroup(request: CreateGroupRequest): Result<Group> =
        callPayload("create_group", request, CreateGroupRequest.serializer(), Group.serializer())

    override suspend fun updateGroup(request: UpdateGroupRequest): Result<Group> =
        callPayload("update_group", request, UpdateGroupRequest.serializer(), Group.serializer())

    override suspend fun archiveGroup(id: String, archived: Boolean): Result<Group> =
        callPayload(
            "archive_group",
            ArchiveGroupRequest(id = id, archived = archived),
            ArchiveGroupRequest.serializer(),
            Group.serializer(),
        )

    override suspend fun deleteGroup(id: String): Result<DeleteAck> =
        callPayload("delete_group", IdRequest(id), IdRequest.serializer(), DeleteAck.serializer())

    override suspend fun addGroupMember(groupId: String, userId: String): Result<Group> =
        callPayload(
            "add_group_member",
            GroupMemberRequest(groupId = groupId, userId = userId),
            GroupMemberRequest.serializer(),
            Group.serializer(),
        )

    override suspend fun removeGroupMember(groupId: String, userId: String): Result<Group> =
        callPayload(
            "remove_group_member",
            GroupMemberRequest(groupId = groupId, userId = userId),
            GroupMemberRequest.serializer(),
            Group.serializer(),
        )

    override suspend fun regenerateInviteCode(id: String): Result<Group> =
        callPayload("regenerate_invite_code", IdRequest(id), IdRequest.serializer(), Group.serializer())

    override suspend fun joinGroupByInvite(inviteCode: String): Result<Group> =
        callPayload(
            "join_group_by_invite",
            JoinGroupByInviteRequest(inviteCode = inviteCode),
            JoinGroupByInviteRequest.serializer(),
            Group.serializer(),
        )

    // ── Split Preview & Expenses ──────────────────────────────────────────────

    override suspend fun previewSplit(request: PreviewSplitRequest): Result<SplitPreviewResponse> =
        callPayload("preview_split", request, PreviewSplitRequest.serializer(), SplitPreviewResponse.serializer())

    override suspend fun previewItemized(receipt: ItemizedReceiptInput): Result<ItemizedBreakdown> =
        callPayload("preview_itemized", receipt, ItemizedReceiptInput.serializer(), ItemizedBreakdown.serializer())

    override suspend fun addExpense(request: CreateExpenseRequest): Result<Expense> =
        callPayload("add_expense", request, CreateExpenseRequest.serializer(), Expense.serializer())

    override suspend fun updateExpense(request: UpdateExpenseRequest): Result<Expense> =
        callPayload("update_expense", request, UpdateExpenseRequest.serializer(), Expense.serializer())

    override suspend fun getExpense(id: String): Result<Expense> =
        callPayload("get_expense", IdRequest(id), IdRequest.serializer(), Expense.serializer())

    override suspend fun deleteExpense(id: String): Result<Expense> =
        callPayload("delete_expense", IdRequest(id), IdRequest.serializer(), Expense.serializer())

    override suspend fun restoreExpense(id: String): Result<Expense> =
        callPayload("restore_expense", IdRequest(id), IdRequest.serializer(), Expense.serializer())

    override suspend fun listExpenses(request: SearchExpensesRequest): Result<List<Expense>> =
        callPayload(
            "list_expenses",
            request,
            SearchExpensesRequest.serializer(),
            ListSerializer(Expense.serializer()),
        )

    override suspend fun searchExpenses(request: SearchExpensesRequest): Result<List<Expense>> =
        callPayload(
            "search_expenses",
            request,
            SearchExpensesRequest.serializer(),
            ListSerializer(Expense.serializer()),
        )

    // ── Comments ──────────────────────────────────────────────────────────────

    override suspend fun addComment(request: AddCommentRequest): Result<ExpenseComment> =
        callPayload("add_comment", request, AddCommentRequest.serializer(), ExpenseComment.serializer())

    override suspend fun deleteComment(expenseId: String, commentId: String): Result<DeleteCommentAck> =
        callPayload(
            "delete_comment",
            DeleteCommentRequest(expenseId = expenseId, commentId = commentId),
            DeleteCommentRequest.serializer(),
            DeleteCommentAck.serializer(),
        )

    // ── Recurring Rules ───────────────────────────────────────────────────────

    override suspend fun listRecurring(): Result<List<RecurringRule>> =
        callUnit("list_recurring", ListSerializer(RecurringRule.serializer()))

    override suspend fun createRecurring(request: CreateRecurringRequest): Result<RecurringRule> =
        callPayload("create_recurring", request, CreateRecurringRequest.serializer(), RecurringRule.serializer())

    override suspend fun updateRecurring(request: UpdateRecurringRequest): Result<RecurringRule> =
        callPayload("update_recurring", request, UpdateRecurringRequest.serializer(), RecurringRule.serializer())

    override suspend fun deleteRecurring(id: String): Result<DeleteAck> =
        callPayload("delete_recurring", IdRequest(id), IdRequest.serializer(), DeleteAck.serializer())

    override suspend fun generateDueRecurring(todayDate: String): Result<GenerateRecurringResponse> =
        callPayload(
            "generate_due_recurring",
            GenerateDueRecurringRequest(todayDate = todayDate),
            GenerateDueRecurringRequest.serializer(),
            GenerateRecurringResponse.serializer(),
        )

    // ── Balances, Debts & Settlements ─────────────────────────────────────────

    override suspend fun getBalancesSummary(): Result<BalancesSummary> =
        callUnit("get_balances_summary", BalancesSummary.serializer())

    override suspend fun getSimplifiedDebts(request: GetSimplifiedDebtsRequest): Result<List<DebtEdge>> =
        callPayload(
            "get_simplified_debts",
            request,
            GetSimplifiedDebtsRequest.serializer(),
            ListSerializer(DebtEdge.serializer()),
        )

    override suspend fun buildUpiUri(request: BuildUpiUriRequest): Result<UpiUriResponse> =
        callPayload("build_upi_uri", request, BuildUpiUriRequest.serializer(), UpiUriResponse.serializer())

    override suspend fun recordSettlement(request: RecordSettlementRequest): Result<Settlement> =
        callPayload("record_settlement", request, RecordSettlementRequest.serializer(), Settlement.serializer())

    override suspend fun updateSettlement(request: UpdateSettlementRequest): Result<Settlement> =
        callPayload("update_settlement", request, UpdateSettlementRequest.serializer(), Settlement.serializer())

    override suspend fun deleteSettlement(id: String): Result<DeleteAck> =
        callPayload("delete_settlement", IdRequest(id), IdRequest.serializer(), DeleteAck.serializer())

    override suspend fun listSettlements(request: ListSettlementsRequest): Result<List<Settlement>> =
        callPayload(
            "list_settlements",
            request,
            ListSettlementsRequest.serializer(),
            ListSerializer(Settlement.serializer()),
        )

    override suspend fun settleFriend(request: SettleFriendRequest): Result<List<Settlement>> =
        callPayload(
            "settle_friend",
            request,
            SettleFriendRequest.serializer(),
            ListSerializer(Settlement.serializer()),
        )

    override suspend fun buildQr(text: String): Result<QrCode> =
        callPayload("build_qr", BuildQrRequest(text), BuildQrRequest.serializer(), QrCode.serializer())

    // ── Accounts, and groups shared between people ──────────────────────────

    override suspend fun shareGroup(groupId: String, yourName: String?): Result<SharedGroupInfo> =
        callPayload(
            "share_group",
            ShareGroupRequest(groupId, yourName),
            ShareGroupRequest.serializer(),
            SharedGroupInfo.serializer(),
        )

    override suspend fun useAccount(request: UseAccountRequest): Result<Boolean> =
        callPayload("use_account", request, UseAccountRequest.serializer(), SharedRecordsResult.serializer()).map { it.changed }

    override suspend fun signOut(): Result<Unit> = callUnit("sign_out", SharedRecordsResult.serializer()).map { }

    override suspend fun newCode(): Result<String> = callUnit("new_code", GroupCode.serializer()).map { it.code }

    override suspend fun markGroupOnline(groupId: String): Result<Unit> =
        callPayload(
            "mark_group_online",
            SharedGroupRequest(groupId),
            SharedGroupRequest.serializer(),
            SharedRecordsResult.serializer(),
        ).map { }

    override suspend fun dropSharedGroup(groupId: String): Result<DeleteAck> =
        callPayload("drop_shared_group", SharedGroupRequest(groupId), SharedGroupRequest.serializer(), DeleteAck.serializer())

    override suspend fun listGroupsToLeave(): Result<List<String>> =
        callUnit("list_groups_to_leave", ListSerializer(String.serializer()))

    override suspend fun markGroupLeft(code: String): Result<Unit> =
        callPayload("mark_group_left", GroupCode(code), GroupCode.serializer(), SharedRecordsResult.serializer()).map { }

    override suspend fun listSharedGroups(): Result<List<SharedGroupInfo>> =
        callUnit("list_shared_groups", ListSerializer(SharedGroupInfo.serializer()))

    override suspend fun sharedChanges(groupId: String): Result<List<SharedRecord>> =
        callPayload(
            "shared_changes",
            SharedGroupRequest(groupId),
            SharedGroupRequest.serializer(),
            ListSerializer(SharedRecord.serializer()),
        )

    override suspend fun markSharedPushed(groupId: String, records: List<SharedRecord>): Result<Boolean> =
        sendRecords("mark_shared_pushed", SharedRecordsRequest(groupId, records))

    override suspend fun applySharedRecords(
        groupId: String,
        records: List<SharedRecord>,
        cursorMs: Long,
    ): Result<Boolean> = sendRecords("apply_shared_records", SharedRecordsRequest(groupId, records, cursorMs))

    private suspend fun sendRecords(cmd: String, request: SharedRecordsRequest): Result<Boolean> =
        callPayload(cmd, request, SharedRecordsRequest.serializer(), SharedRecordsResult.serializer())
            .map { it.changed }

    override suspend fun previewSharedGroup(records: List<SharedRecord>): Result<SharedGroupPreview> =
        callPayload(
            "preview_shared_group",
            SharedRecordsRequest(groupId = "", records = records),
            SharedRecordsRequest.serializer(),
            SharedGroupPreview.serializer(),
        )

    override suspend fun joinSharedGroup(request: JoinSharedGroupRequest): Result<Group> =
        callPayload("join_shared_group", request, JoinSharedGroupRequest.serializer(), Group.serializer())

    override suspend fun findShareCode(text: String): Result<String?> =
        callPayload(
            "find_share_code",
            FindShareCodeRequest(text),
            FindShareCodeRequest.serializer(),
            FindShareCodeResult.serializer(),
        ).map { it.code }

    // ── Quick add ─────────────────────────────────────────────────────────────

    override suspend fun parseQuickAdd(text: String, todayDate: String): Result<QuickAddDraft> =
        callPayload(
            "parse_quick_add",
            ParseQuickAddRequest(text, todayDate),
            ParseQuickAddRequest.serializer(),
            QuickAddDraft.serializer(),
        )

    override suspend fun suggestCategory(description: String): Result<CategorySuggestion> =
        callPayload(
            "suggest_category",
            SuggestCategoryRequest(description),
            SuggestCategoryRequest.serializer(),
            CategorySuggestion.serializer(),
        )

    // ── Budgets ───────────────────────────────────────────────────────────────

    override suspend fun listBudgets(month: String): Result<List<BudgetStatus>> =
        callPayload(
            "list_budgets",
            ListBudgetsRequest(month),
            ListBudgetsRequest.serializer(),
            ListSerializer(BudgetStatus.serializer()),
        )

    override suspend fun setBudget(request: SetBudgetRequest): Result<Budget> =
        callPayload("set_budget", request, SetBudgetRequest.serializer(), Budget.serializer())

    override suspend fun deleteBudget(id: String): Result<DeleteAck> =
        callPayload("delete_budget", IdRequest(id), IdRequest.serializer(), DeleteAck.serializer())

    // ── Activity & Insights ───────────────────────────────────────────────────

    override suspend fun listActivity(request: ListActivityRequest): Result<List<ActivityItem>> =
        callPayload(
            "list_activity",
            request,
            ListActivityRequest.serializer(),
            ListSerializer(ActivityItem.serializer()),
        )

    override suspend fun getInsights(request: GetInsightsRequest): Result<InsightsResponse> =
        callPayload("get_insights", request, GetInsightsRequest.serializer(), InsightsResponse.serializer())

    // ── Export / Import ───────────────────────────────────────────────────────

    override suspend fun exportCsv(request: ExportCsvRequest): Result<ExportFileResponse> =
        callPayload("export_csv", request, ExportCsvRequest.serializer(), ExportFileResponse.serializer())

    override suspend fun exportBackupJson(): Result<ExportFileResponse> =
        callUnit("export_backup_json", ExportFileResponse.serializer())

    override suspend fun importBackupJson(jsonContent: String): Result<BootstrapData> =
        callPayload(
            "import_backup_json",
            ImportBackupJsonRequest(jsonContent = jsonContent),
            ImportBackupJsonRequest.serializer(),
            BootstrapData.serializer(),
        )
}
