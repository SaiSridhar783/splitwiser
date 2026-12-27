package com.splitwiseclone.bridge

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement

/** Shared JSON serializer configured to match `splitwise-core` CONTRACT.md v1.1.0. */
@OptIn(ExperimentalSerializationApi::class)
val SplitwiseJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

/** Structured error returned in `EngineResponse.error` and wrapped in [SplitwiseEngineException]. */
@Serializable
data class EngineError(
    val code: String,
    val message: String,
)

class SplitwiseEngineException(
    val code: String,
    override val message: String,
) : Exception(message)

@Serializable
data class EngineResponse(
    val ok: Boolean,
    val data: JsonElement? = null,
    val error: EngineError? = null,
)

// ── Enums (all snake_case) ────────────────────────────────────────────────────

@Serializable
enum class GroupType {
    @SerialName("trip") TRIP,
    @SerialName("home") HOME,
    @SerialName("couple") COUPLE,
    @SerialName("other") OTHER,
}

@Serializable
enum class SplitMode {
    @SerialName("equal") EQUAL,
    @SerialName("exact") EXACT,
    @SerialName("percent") PERCENT,
    @SerialName("shares") SHARES,
    @SerialName("adjustment") ADJUSTMENT,
    @SerialName("itemized") ITEMIZED,
}

@Serializable
enum class ExpenseCategory {
    @SerialName("general") GENERAL,
    @SerialName("groceries") GROCERIES,
    @SerialName("dining") DINING,
    @SerialName("rent") RENT,
    @SerialName("utilities") UTILITIES,
    @SerialName("internet") INTERNET,
    @SerialName("transportation") TRANSPORTATION,
    @SerialName("fuel") FUEL,
    @SerialName("flight") FLIGHT,
    @SerialName("hotel") HOTEL,
    @SerialName("entertainment") ENTERTAINMENT,
    @SerialName("movies") MOVIES,
    @SerialName("shopping") SHOPPING,
    @SerialName("healthcare") HEALTHCARE,
    @SerialName("insurance") INSURANCE,
    @SerialName("gifts") GIFTS,
    @SerialName("subscriptions") SUBSCRIPTIONS,
    @SerialName("education") EDUCATION,
}

@Serializable
enum class PaymentMethod {
    @SerialName("cash") CASH,
    @SerialName("upi") UPI,
    @SerialName("venmo") VENMO,
    @SerialName("paypal") PAYPAL,
    @SerialName("bank_transfer") BANK_TRANSFER,
    @SerialName("card") CARD,
    @SerialName("other") OTHER,
}

@Serializable
enum class RecurrenceFrequency {
    @SerialName("daily") DAILY,
    @SerialName("weekly") WEEKLY,
    @SerialName("biweekly") BIWEEKLY,
    @SerialName("monthly") MONTHLY,
    @SerialName("yearly") YEARLY,
}

@Serializable
enum class EngineThemeMode {
    @SerialName("system") SYSTEM,
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

@Serializable
enum class ActivityType {
    @SerialName("expense_added") EXPENSE_ADDED,
    @SerialName("expense_updated") EXPENSE_UPDATED,
    @SerialName("expense_deleted") EXPENSE_DELETED,
    @SerialName("expense_restored") EXPENSE_RESTORED,
    @SerialName("settlement_added") SETTLEMENT_ADDED,
    @SerialName("settlement_updated") SETTLEMENT_UPDATED,
    @SerialName("settlement_deleted") SETTLEMENT_DELETED,
    @SerialName("comment_added") COMMENT_ADDED,
    @SerialName("comment_deleted") COMMENT_DELETED,
    @SerialName("group_created") GROUP_CREATED,
    @SerialName("group_updated") GROUP_UPDATED,
    @SerialName("group_archived") GROUP_ARCHIVED,
    @SerialName("group_deleted") GROUP_DELETED,
    @SerialName("member_added") MEMBER_ADDED,
    @SerialName("member_removed") MEMBER_REMOVED,
    @SerialName("friend_added") FRIEND_ADDED,
    @SerialName("friend_updated") FRIEND_UPDATED,
    @SerialName("friend_removed") FRIEND_REMOVED,
    @SerialName("recurring_created") RECURRING_CREATED,
    @SerialName("recurring_updated") RECURRING_UPDATED,
    @SerialName("recurring_deleted") RECURRING_DELETED,
    @SerialName("recurring_generated") RECURRING_GENERATED,
    @SerialName("data_imported") DATA_IMPORTED,
}

// ── Core DTOs ─────────────────────────────────────────────────────────────────

@Serializable
data class PingResponse(
    val version: String,
    val status: String,
)

@Serializable
data class User(
    val id: String,
    val name: String,
    val email: String? = null,
    val phone: String? = null,
    @SerialName("upi_id") val upiId: String? = null,
    @SerialName("avatar_color") val avatarColor: String = "#1CC29F",
    @SerialName("is_current_user") val isCurrentUser: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class AppSettings(
    @SerialName("default_currency") val defaultCurrency: String = "INR",
    @SerialName("theme_mode") val themeMode: EngineThemeMode = EngineThemeMode.SYSTEM,
    @SerialName("app_lock_enabled") val appLockEnabled: Boolean = false,
    @SerialName("reminders_enabled") val remindersEnabled: Boolean = true,
    @SerialName("reminder_interval_hours") val reminderIntervalHours: Int = 24,
    /** Show balances in several currencies as one amount in the main one. */
    @SerialName("single_currency") val singleCurrency: Boolean = false,
)

@Serializable
data class CurrencyInfo(
    val code: String,
    val name: String,
    val symbol: String,
    @SerialName("minor_units") val minorUnits: Int,
)

@Serializable
data class FxRatesSnapshot(
    @SerialName("base_currency") val baseCurrency: String = "USD",
    val rates: Map<String, Double> = emptyMap(),
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class CurrencyAmount(
    val currency: String,
    @SerialName("amount_minor") val amountMinor: Long,
    /** Worked out with exchange rates. */
    val approximate: Boolean = false,
)

@Serializable
data class Group(
    val id: String,
    val name: String,
    @SerialName("group_type") val groupType: GroupType = GroupType.OTHER,
    @SerialName("member_ids") val memberIds: List<String> = emptyList(),
    @SerialName("simplify_debts") val simplifyDebts: Boolean = true,
    @SerialName("default_split_mode") val defaultSplitMode: SplitMode = SplitMode.EQUAL,
    @SerialName("default_currency") val defaultCurrency: String = "USD",
    @SerialName("invite_code") val inviteCode: String = "",
    @SerialName("invite_link") val inviteLink: String = "",
    @SerialName("is_archived") val isArchived: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ExpensePayer(
    @SerialName("user_id") val userId: String,
    @SerialName("paid_minor") val paidMinor: Long,
)

@Serializable
data class ExpenseShare(
    @SerialName("user_id") val userId: String,
    @SerialName("owed_minor") val owedMinor: Long,
    @SerialName("percent_bp") val percentBp: Long? = null,
    val weight: Long? = null,
    @SerialName("adjustment_minor") val adjustmentMinor: Long? = null,
)

@Serializable
data class ExactSplitItem(
    @SerialName("user_id") val userId: String,
    @SerialName("amount_minor") val amountMinor: Long,
)

@Serializable
data class PercentSplitItem(
    @SerialName("user_id") val userId: String,
    @SerialName("percent_bp") val percentBp: Long,
)

@Serializable
data class SharesSplitItem(
    @SerialName("user_id") val userId: String,
    val weight: Long,
)

@Serializable
data class AdjustmentSplitItem(
    @SerialName("user_id") val userId: String,
    @SerialName("adjustment_minor") val adjustmentMinor: Long,
)

@Serializable
data class ItemizedLineItemInput(
    val name: String,
    @SerialName("amount_minor") val amountMinor: Long,
    val quantity: Long = 1,
    @SerialName("assigned_user_ids") val assignedUserIds: List<String>,
)

@Serializable
data class ItemizedReceiptInput(
    val items: List<ItemizedLineItemInput>,
    @SerialName("tax_minor") val taxMinor: Long = 0,
    @SerialName("tip_minor") val tipMinor: Long = 0,
    @SerialName("discount_minor") val discountMinor: Long = 0,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("mode")
sealed interface SplitInput {
    @Serializable
    @SerialName("equal")
    data class Equal(
        @SerialName("participant_ids") val participantIds: List<String>,
    ) : SplitInput

    @Serializable
    @SerialName("exact")
    data class Exact(
        val items: List<ExactSplitItem>,
    ) : SplitInput

    @Serializable
    @SerialName("percent")
    data class Percent(
        val items: List<PercentSplitItem>,
    ) : SplitInput

    @Serializable
    @SerialName("shares")
    data class Shares(
        val items: List<SharesSplitItem>,
    ) : SplitInput

    @Serializable
    @SerialName("adjustment")
    data class Adjustment(
        val items: List<AdjustmentSplitItem>,
    ) : SplitInput

    @Serializable
    @SerialName("itemized")
    data class Itemized(
        val receipt: ItemizedReceiptInput,
    ) : SplitInput
}

@Serializable
data class ItemizedUserBreakdown(
    @SerialName("user_id") val userId: String,
    @SerialName("items_minor") val itemsMinor: Long,
    @SerialName("tax_minor") val taxMinor: Long,
    @SerialName("tip_minor") val tipMinor: Long,
    @SerialName("discount_minor") val discountMinor: Long,
    @SerialName("total_minor") val totalMinor: Long,
)

@Serializable
data class ItemizedBreakdown(
    @SerialName("subtotal_minor") val subtotalMinor: Long,
    @SerialName("tax_minor") val taxMinor: Long,
    @SerialName("tip_minor") val tipMinor: Long,
    @SerialName("discount_minor") val discountMinor: Long,
    @SerialName("total_minor") val totalMinor: Long,
    @SerialName("per_user") val perUser: List<ItemizedUserBreakdown> = emptyList(),
)

@Serializable
data class ExpenseComment(
    val id: String,
    @SerialName("author_id") val authorId: String,
    val body: String,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class Expense(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    val description: String,
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val category: ExpenseCategory = ExpenseCategory.GENERAL,
    val date: String,
    val notes: String = "",
    @SerialName("receipt_uri") val receiptUri: String? = null,
    val payers: List<ExpensePayer> = emptyList(),
    @SerialName("split_mode") val splitMode: SplitMode = SplitMode.EQUAL,
    val shares: List<ExpenseShare> = emptyList(),
    val itemized: ItemizedReceiptInput? = null,
    val comments: List<ExpenseComment> = emptyList(),
    @SerialName("recurring_rule_id") val recurringRuleId: String? = null,
    @SerialName("created_by") val createdBy: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class Settlement(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("from_user_id") val fromUserId: String,
    @SerialName("to_user_id") val toUserId: String,
    @SerialName("amount_minor") val amountMinor: Long,
    val currency: String,
    @SerialName("payment_method") val paymentMethod: PaymentMethod = PaymentMethod.OTHER,
    val date: String,
    val note: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class RecurringRule(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    val description: String,
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val category: ExpenseCategory = ExpenseCategory.GENERAL,
    val notes: String = "",
    val payers: List<ExpensePayer> = emptyList(),
    @SerialName("split_input") val splitInput: SplitInput,
    val frequency: RecurrenceFrequency,
    @SerialName("start_date") val startDate: String,
    @SerialName("anchor_day") val anchorDay: Int,
    @SerialName("next_due_date") val nextDueDate: String,
    @SerialName("end_date") val endDate: String? = null,
    val active: Boolean = true,
    @SerialName("last_generated_date") val lastGeneratedDate: String? = null,
    @SerialName("created_by") val createdBy: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

/** Monthly limit on your own share of spending. A null [category] covers everything. */
@Serializable
data class Budget(
    val id: String,
    val category: ExpenseCategory? = null,
    @SerialName("amount_minor") val amountMinor: Long,
    val currency: String,
)

@Serializable
data class BudgetStatus(
    val budget: Budget,
    val month: String,
    @SerialName("spent_minor") val spentMinor: Long = 0,
    @SerialName("remaining_minor") val remainingMinor: Long = 0,
    @SerialName("used_bp") val usedBp: Long = 0,
)

@Serializable
data class QuickAddDraft(
    val description: String = "",
    @SerialName("amount_minor") val amountMinor: Long? = null,
    val currency: String,
    val category: ExpenseCategory = ExpenseCategory.GENERAL,
    val date: String,
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("participant_ids") val participantIds: List<String> = emptyList(),
    @SerialName("payer_id") val payerId: String,
    @SerialName("unmatched_names") val unmatchedNames: List<String> = emptyList(),
)

@Serializable
data class CategorySuggestion(
    val category: ExpenseCategory? = null,
)

/** Square QR matrix, row by row, `1` for dark modules. Has no quiet zone. */
@Serializable
data class QrCode(
    val size: Int,
    val modules: String,
)

@Serializable
data class DebtEdge(
    @SerialName("from_user_id") val fromUserId: String,
    @SerialName("to_user_id") val toUserId: String,
    val currency: String,
    @SerialName("amount_minor") val amountMinor: Long,
    @SerialName("group_id") val groupId: String? = null,
    /** Worked out with exchange rates. */
    val approximate: Boolean = false,
)

@Serializable
data class MemberBalance(
    @SerialName("user_id") val userId: String,
    val currency: String,
    @SerialName("net_minor") val netMinor: Long,
    @SerialName("paid_minor") val paidMinor: Long,
    @SerialName("owed_minor") val owedMinor: Long,
    /** Worked out with exchange rates. */
    val approximate: Boolean = false,
) {
    val net: CurrencyAmount get() = CurrencyAmount(currency, netMinor, approximate)
}

@Serializable
data class FriendSummary(
    val user: User,
    /** The real amounts, for settling. */
    @SerialName("balances_by_currency") val balancesByCurrency: List<CurrencyAmount> = emptyList(),
    /** The same, or one amount in the main currency if that is what the person wants to see. */
    @SerialName("shown_balances") val shownBalances: List<CurrencyAmount> = emptyList(),
    @SerialName("converted_net_minor") val convertedNetMinor: Long = 0,
    @SerialName("display_currency") val displayCurrency: String = "USD",
    @SerialName("shared_group_count") val sharedGroupCount: Int = 0,
)

@Serializable
data class GroupSummary(
    val group: Group,
    @SerialName("member_count") val memberCount: Int = 0,
    @SerialName("total_spent_by_currency") val totalSpentByCurrency: List<CurrencyAmount> = emptyList(),
    @SerialName("your_balances_by_currency") val yourBalancesByCurrency: List<CurrencyAmount> = emptyList(),
    @SerialName("your_converted_net_minor") val yourConvertedNetMinor: Long = 0,
    @SerialName("display_currency") val displayCurrency: String = "USD",
    @SerialName("expense_count") val expenseCount: Int = 0,
    /** Who owes you and whom you owe here, largest first. */
    @SerialName("your_debts") val yourDebts: List<DebtEdge> = emptyList(),
)

/** One currency of a group, over a month or since the start. */
@Serializable
data class GroupTotals(
    val currency: String,
    val approximate: Boolean = false,
    @SerialName("spent_minor") val spentMinor: Long,
    @SerialName("you_paid_minor") val youPaidMinor: Long,
    @SerialName("your_share_minor") val yourShareMinor: Long,
    @SerialName("payments_made_minor") val paymentsMadeMinor: Long,
    @SerialName("payments_received_minor") val paymentsReceivedMinor: Long,
    @SerialName("balance_change_minor") val balanceChangeMinor: Long,
    val members: List<MemberTotals>,
)

@Serializable
data class MemberTotals(
    @SerialName("user_id") val userId: String,
    @SerialName("paid_minor") val paidMinor: Long,
    @SerialName("share_minor") val shareMinor: Long,
)

@Serializable
data class GroupTotalsRequest(val id: String, val month: String? = null)

@Serializable
data class FriendDetail(
    val user: User,
    @SerialName("balances_by_currency") val balancesByCurrency: List<CurrencyAmount> = emptyList(),
    @SerialName("shown_balances") val shownBalances: List<CurrencyAmount> = emptyList(),
    @SerialName("converted_net_minor") val convertedNetMinor: Long = 0,
    @SerialName("display_currency") val displayCurrency: String = "USD",
    @SerialName("shared_groups") val sharedGroups: List<GroupSummary> = emptyList(),
    @SerialName("direct_expenses") val directExpenses: List<Expense> = emptyList(),
    @SerialName("shared_expenses") val sharedExpenses: List<Expense> = emptyList(),
    val settlements: List<Settlement> = emptyList(),
)

@Serializable
data class GroupDetail(
    val group: Group,
    val members: List<User> = emptyList(),
    @SerialName("member_balances") val memberBalances: List<MemberBalance> = emptyList(),
    @SerialName("total_spent_by_currency") val totalSpentByCurrency: List<CurrencyAmount> = emptyList(),
    @SerialName("converted_total_minor") val convertedTotalMinor: Long = 0,
    @SerialName("display_currency") val displayCurrency: String = "USD",
    @SerialName("raw_debts") val rawDebts: List<DebtEdge> = emptyList(),
    @SerialName("simplified_debts") val simplifiedDebts: List<DebtEdge> = emptyList(),
    /** The real payments to make. */
    @SerialName("active_debts") val activeDebts: List<DebtEdge> = emptyList(),
    /** The same, or in the main currency if that is what the person wants to see. */
    @SerialName("shown_debts") val shownDebts: List<DebtEdge> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val settlements: List<Settlement> = emptyList(),
)

@Serializable
data class BalancesSummary(
    @SerialName("display_currency") val displayCurrency: String = "USD",
    @SerialName("total_you_are_owed_minor") val totalYouAreOwedMinor: Long = 0,
    @SerialName("total_you_owe_minor") val totalYouOweMinor: Long = 0,
    @SerialName("net_converted_minor") val netConvertedMinor: Long = 0,
    @SerialName("by_currency") val byCurrency: List<CurrencyAmount> = emptyList(),
    @SerialName("friend_balances") val friendBalances: List<FriendSummary> = emptyList(),
    @SerialName("group_balances") val groupBalances: List<GroupSummary> = emptyList(),
    @SerialName("simplified_suggestions") val simplifiedSuggestions: List<DebtEdge> = emptyList(),
)

@Serializable
data class ActivityItem(
    val id: String,
    @SerialName("activity_type") val activityType: ActivityType,
    val timestamp: String,
    @SerialName("actor_id") val actorId: String = "",
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("expense_id") val expenseId: String? = null,
    @SerialName("settlement_id") val settlementId: String? = null,
    val summary: String,
    val currency: String? = null,
    @SerialName("user_net_impact_minor") val userNetImpactMinor: Long? = null,
)

@Serializable
data class MonthlyTrendPoint(
    val month: String,
    @SerialName("total_spent_minor") val totalSpentMinor: Long = 0,
    @SerialName("your_share_minor") val yourShareMinor: Long = 0,
    @SerialName("you_paid_minor") val youPaidMinor: Long = 0,
)

@Serializable
data class CategoryBreakdownItem(
    val category: ExpenseCategory,
    @SerialName("total_minor") val totalMinor: Long = 0,
    @SerialName("your_share_minor") val yourShareMinor: Long = 0,
    @SerialName("percentage_bp") val percentageBp: Long = 0,
    @SerialName("expense_count") val expenseCount: Int = 0,
)

@Serializable
data class MemberInsightTotal(
    @SerialName("user_id") val userId: String,
    val name: String,
    @SerialName("paid_minor") val paidMinor: Long = 0,
    @SerialName("owed_minor") val owedMinor: Long = 0,
    @SerialName("net_minor") val netMinor: Long = 0,
)

@Serializable
data class GroupInsightTotal(
    @SerialName("group_id") val groupId: String? = null,
    val name: String,
    @SerialName("total_minor") val totalMinor: Long = 0,
    @SerialName("your_share_minor") val yourShareMinor: Long = 0,
    @SerialName("expense_count") val expenseCount: Int = 0,
)

@Serializable
data class InsightsResponse(
    val currency: String = "USD",
    @SerialName("monthly_trend") val monthlyTrend: List<MonthlyTrendPoint> = emptyList(),
    @SerialName("category_breakdown") val categoryBreakdown: List<CategoryBreakdownItem> = emptyList(),
    @SerialName("member_totals") val memberTotals: List<MemberInsightTotal> = emptyList(),
    @SerialName("group_totals") val groupTotals: List<GroupInsightTotal> = emptyList(),
    @SerialName("total_spent_minor") val totalSpentMinor: Long = 0,
    @SerialName("your_total_share_minor") val yourTotalShareMinor: Long = 0,
    @SerialName("your_total_paid_minor") val yourTotalPaidMinor: Long = 0,
    @SerialName("expense_count") val expenseCount: Int = 0,
)

@Serializable
data class BootstrapData(
    @SerialName("current_user") val currentUser: User,
    val settings: AppSettings,
    val currencies: List<CurrencyInfo> = emptyList(),
    @SerialName("fx_rates") val fxRates: FxRatesSnapshot,
    val friends: List<FriendSummary> = emptyList(),
    val groups: List<GroupSummary> = emptyList(),
    val balances: BalancesSummary,
)

@Serializable
data class ExportFileResponse(
    val filename: String,
    @SerialName("mime_type") val mimeType: String,
    val content: String,
)

@Serializable
data class SplitPreviewResponse(
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    @SerialName("split_mode") val splitMode: SplitMode,
    val payers: List<ExpensePayer> = emptyList(),
    val shares: List<ExpenseShare> = emptyList(),
    @SerialName("itemized_breakdown") val itemizedBreakdown: ItemizedBreakdown? = null,
)

@Serializable
data class GenerateRecurringResponse(
    @SerialName("generated_expenses") val generatedExpenses: List<Expense> = emptyList(),
    @SerialName("updated_rules") val updatedRules: List<RecurringRule> = emptyList(),
)

@Serializable
data class ConvertAmountResponse(
    @SerialName("from_currency") val fromCurrency: String,
    @SerialName("to_currency") val toCurrency: String,
    @SerialName("from_amount_minor") val fromAmountMinor: Long,
    @SerialName("to_amount_minor") val toAmountMinor: Long,
    @SerialName("rate_used") val rateUsed: Double,
)

@Serializable
data class UpiUriResponse(
    val uri: String,
)

@Serializable
data class DeleteAck(
    val deleted: Boolean,
    val id: String,
)

@Serializable
data class DeleteCommentAck(
    val deleted: Boolean,
    @SerialName("expense_id") val expenseId: String,
    @SerialName("comment_id") val commentId: String,
)

// ── Request DTOs ──────────────────────────────────────────────────────────────

@Serializable
data class UpdateProfileRequest(
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    @SerialName("upi_id") val upiId: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
)

@Serializable
data class UpdateSettingsRequest(
    @SerialName("default_currency") val defaultCurrency: String? = null,
    @SerialName("theme_mode") val themeMode: EngineThemeMode? = null,
    @SerialName("app_lock_enabled") val appLockEnabled: Boolean? = null,
    @SerialName("reminders_enabled") val remindersEnabled: Boolean? = null,
    @SerialName("reminder_interval_hours") val reminderIntervalHours: Int? = null,
    @SerialName("single_currency") val singleCurrency: Boolean? = null,
)

@Serializable
data class SetExchangeRateRequest(
    val currency: String,
    /** What one unit is worth in the main currency. */
    val worth: Double,
)

/** [rates] are units of each currency for one US dollar, as rate services give them. */
@Serializable
data class SetLiveRatesRequest(val rates: Map<String, Double>)

@Serializable
data class ExchangeRate(val currency: String, val name: String, val worth: Double)

@Serializable
data class ConvertAmountRequest(
    @SerialName("amount_minor") val amountMinor: Long,
    @SerialName("from_currency") val fromCurrency: String,
    @SerialName("to_currency") val toCurrency: String,
)

@Serializable
data class IdRequest(
    val id: String,
)

@Serializable
data class AddFriendRequest(
    val name: String,
    val email: String? = null,
    val phone: String? = null,
    @SerialName("upi_id") val upiId: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
)

@Serializable
data class UpdateFriendRequest(
    val id: String,
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    @SerialName("upi_id") val upiId: String? = null,
    @SerialName("avatar_color") val avatarColor: String? = null,
)

@Serializable
data class ListGroupsRequest(
    @SerialName("include_archived") val includeArchived: Boolean = false,
)

@Serializable
data class CreateGroupRequest(
    val name: String,
    @SerialName("group_type") val groupType: GroupType,
    @SerialName("member_ids") val memberIds: List<String>,
    @SerialName("simplify_debts") val simplifyDebts: Boolean? = true,
    @SerialName("default_split_mode") val defaultSplitMode: SplitMode? = SplitMode.EQUAL,
    @SerialName("default_currency") val defaultCurrency: String? = null,
)

@Serializable
data class UpdateGroupRequest(
    val id: String,
    val name: String? = null,
    @SerialName("group_type") val groupType: GroupType? = null,
    @SerialName("simplify_debts") val simplifyDebts: Boolean? = null,
    @SerialName("default_split_mode") val defaultSplitMode: SplitMode? = null,
    @SerialName("default_currency") val defaultCurrency: String? = null,
)

@Serializable
data class ArchiveGroupRequest(
    val id: String,
    val archived: Boolean,
)

@Serializable
data class GroupMemberRequest(
    @SerialName("group_id") val groupId: String,
    @SerialName("user_id") val userId: String,
)

@Serializable
data class JoinGroupByInviteRequest(
    @SerialName("invite_code") val inviteCode: String,
)

@Serializable
data class PreviewSplitRequest(
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val payers: List<ExpensePayer>,
    @SerialName("split_input") val splitInput: SplitInput,
)

@Serializable
data class CreateExpenseRequest(
    @SerialName("group_id") val groupId: String? = null,
    val description: String,
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val category: ExpenseCategory,
    val date: String,
    val notes: String? = null,
    @SerialName("receipt_uri") val receiptUri: String? = null,
    val payers: List<ExpensePayer>,
    @SerialName("split_input") val splitInput: SplitInput,
)

@Serializable
data class UpdateExpenseRequest(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    val description: String,
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val category: ExpenseCategory,
    val date: String,
    val notes: String? = null,
    @SerialName("receipt_uri") val receiptUri: String? = null,
    val payers: List<ExpensePayer>,
    @SerialName("split_input") val splitInput: SplitInput,
)

@Serializable
data class SearchExpensesRequest(
    val query: String? = null,
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("friend_id") val friendId: String? = null,
    val category: ExpenseCategory? = null,
    val currency: String? = null,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    @SerialName("min_amount_minor") val minAmountMinor: Long? = null,
    @SerialName("max_amount_minor") val maxAmountMinor: Long? = null,
    @SerialName("include_deleted") val includeDeleted: Boolean = false,
)

@Serializable
data class AddCommentRequest(
    @SerialName("expense_id") val expenseId: String,
    val body: String,
    @SerialName("author_id") val authorId: String? = null,
)

@Serializable
data class DeleteCommentRequest(
    @SerialName("expense_id") val expenseId: String,
    @SerialName("comment_id") val commentId: String,
)

@Serializable
data class CreateRecurringRequest(
    @SerialName("group_id") val groupId: String? = null,
    val description: String,
    @SerialName("total_minor") val totalMinor: Long,
    val currency: String,
    val category: ExpenseCategory,
    val notes: String? = null,
    val payers: List<ExpensePayer>,
    @SerialName("split_input") val splitInput: SplitInput,
    val frequency: RecurrenceFrequency,
    @SerialName("start_date") val startDate: String,
    @SerialName("end_date") val endDate: String? = null,
)

@Serializable
data class UpdateRecurringRequest(
    val id: String,
    val description: String? = null,
    @SerialName("total_minor") val totalMinor: Long? = null,
    val currency: String? = null,
    val category: ExpenseCategory? = null,
    val notes: String? = null,
    val payers: List<ExpensePayer>? = null,
    @SerialName("split_input") val splitInput: SplitInput? = null,
    val frequency: RecurrenceFrequency? = null,
    @SerialName("next_due_date") val nextDueDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    val active: Boolean? = null,
)

@Serializable
data class GenerateDueRecurringRequest(
    @SerialName("today_date") val todayDate: String,
)

@Serializable
data class GetSimplifiedDebtsRequest(
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("force_simplify") val forceSimplify: Boolean? = null,
)

@Serializable
data class BuildUpiUriRequest(
    @SerialName("payee_upi_id") val payeeUpiId: String,
    @SerialName("payee_name") val payeeName: String,
    @SerialName("amount_minor") val amountMinor: Long,
    val currency: String? = null,
    val note: String? = null,
)

@Serializable
data class RecordSettlementRequest(
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("from_user_id") val fromUserId: String,
    @SerialName("to_user_id") val toUserId: String,
    @SerialName("amount_minor") val amountMinor: Long,
    val currency: String,
    @SerialName("payment_method") val paymentMethod: PaymentMethod,
    val date: String,
    val note: String? = null,
)

@Serializable
data class UpdateSettlementRequest(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("from_user_id") val fromUserId: String? = null,
    @SerialName("to_user_id") val toUserId: String? = null,
    @SerialName("amount_minor") val amountMinor: Long? = null,
    val currency: String? = null,
    @SerialName("payment_method") val paymentMethod: PaymentMethod? = null,
    val date: String? = null,
    val note: String? = null,
)

@Serializable
data class SettleFriendRequest(
    @SerialName("friend_id") val friendId: String,
    @SerialName("payment_method") val paymentMethod: PaymentMethod,
    val date: String,
    val note: String? = null,
)

@Serializable
data class ListBudgetsRequest(
    val month: String,
)

@Serializable
data class SetBudgetRequest(
    val category: ExpenseCategory? = null,
    @SerialName("amount_minor") val amountMinor: Long,
    val currency: String,
)

@Serializable
data class SuggestCategoryRequest(
    val description: String,
)

@Serializable
data class ParseQuickAddRequest(
    val text: String,
    @SerialName("today_date") val todayDate: String,
)

@Serializable
data class BuildQrRequest(
    val text: String,
)

@Serializable
data class ListSettlementsRequest(
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("friend_id") val friendId: String? = null,
    @SerialName("include_deleted") val includeDeleted: Boolean = false,
)

@Serializable
data class ListActivityRequest(
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("friend_id") val friendId: String? = null,
    @SerialName("activity_type") val activityType: ActivityType? = null,
    val query: String? = null,
    val limit: Int? = null,
)

@Serializable
data class GetInsightsRequest(
    @SerialName("group_id") val groupId: String? = null,
    val currency: String? = null,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
)

@Serializable
data class ExportCsvRequest(
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("include_deleted") val includeDeleted: Boolean = false,
)

@Serializable
data class ImportBackupJsonRequest(
    @SerialName("json_content") val jsonContent: String,
)

// ── Groups shared between phones ─────────────────────────────────────────────

@Serializable
enum class SharedRecordKind(val wire: String) {
    @SerialName("group") GROUP("group"),
    @SerialName("member") MEMBER("member"),
    @SerialName("expense") EXPENSE("expense"),
    @SerialName("settlement") SETTLEMENT("settlement"),
    @SerialName("person") PERSON("person"),
    @SerialName("rule") RULE("rule"),
    @SerialName("budget") BUDGET("budget"),
    @SerialName("profile") PROFILE("profile"),
}

/** One piece of a shared group, or of what is yours alone. [body] is the engine's own JSON. */
@Serializable
data class SharedRecord(
    val id: String,
    val kind: SharedRecordKind,
    val version: Long,
    val by: String,
    val body: String,
)

@Serializable
data class SharedGroupInfo(
    @SerialName("group_id") val groupId: String,
    val code: String,
    @SerialName("self_member_id") val selfMemberId: String,
    @SerialName("cursor_ms") val cursorMs: Long = 0L,
    @SerialName("joined_count") val joinedCount: Int = 0,
    /** The server knows this group, and that you are in it. */
    val online: Boolean = false,
    /** How much of the group this version of the app cannot read, so that its balances may be off. */
    @SerialName("unread_count") val unreadCount: Int = 0,
)

@Serializable
data class UseAccountRequest(
    @SerialName("account_id") val accountId: String,
    val name: String? = null,
    val email: String? = null,
)

@Serializable
data class GroupCode(val code: String)

@Serializable
data class SharedMember(
    val id: String,
    val name: String,
    @SerialName("avatar_color") val avatarColor: String,
    val joined: Boolean,
)

@Serializable
data class SharedGroupPreview(
    @SerialName("group_id") val groupId: String,
    val name: String,
    val members: List<SharedMember>,
    @SerialName("already_joined") val alreadyJoined: Boolean,
    @SerialName("suggested_member_id") val suggestedMemberId: String? = null,
)

@Serializable
data class ShareGroupRequest(
    @SerialName("group_id") val groupId: String,
    @SerialName("your_name") val yourName: String? = null,
)

@Serializable
data class SharedGroupRequest(@SerialName("group_id") val groupId: String)

@Serializable
data class SharedRecordsRequest(
    @SerialName("group_id") val groupId: String,
    val records: List<SharedRecord>,
    @SerialName("cursor_ms") val cursorMs: Long = 0L,
)

@Serializable
data class JoinSharedGroupRequest(
    val code: String,
    val records: List<SharedRecord>,
    @SerialName("member_id") val memberId: String? = null,
    @SerialName("your_name") val yourName: String? = null,
    @SerialName("cursor_ms") val cursorMs: Long,
)

@Serializable
data class SharedRecordsResult(val changed: Boolean)

@Serializable
data class FindShareCodeRequest(val text: String)

@Serializable
data class FindShareCodeResult(val code: String? = null)
