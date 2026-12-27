use chrono::{DateTime, NaiveDate, SecondsFormat, Utc};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};
use thiserror::Error;

pub const CURRENT_SCHEMA_VERSION: u32 = 1;
pub const ENGINE_VERSION: &str = "1.2.0";
pub const CURRENT_USER_ID: &str = "u_self";
pub const INVITE_LINK_PREFIX: &str = "splitwiseclone://join/";

// ============================================================================
// Errors & Envelopes
// ============================================================================

#[derive(Debug, Error)]
pub enum CoreError {
    #[error("{0}")]
    InvalidJson(String),
    #[error("{0}")]
    InvalidInput(String),
    #[error("{0}")]
    InvalidSplit(String),
    #[error("{0}")]
    NotFound(String),
    #[error("{0}")]
    Conflict(String),
    #[error("{0}")]
    Storage(String),
    #[error("{0}")]
    Import(String),
    #[error("{0}")]
    Internal(String),
}

impl CoreError {
    pub fn code(&self) -> &'static str {
        match self {
            CoreError::InvalidJson(_) => "invalid_json",
            CoreError::InvalidInput(_) => "invalid_input",
            CoreError::InvalidSplit(_) => "invalid_split",
            CoreError::NotFound(_) => "not_found",
            CoreError::Conflict(_) => "conflict",
            CoreError::Storage(_) => "storage_error",
            CoreError::Import(_) => "import_error",
            CoreError::Internal(_) => "internal_error",
        }
    }

    pub fn to_engine_error(&self) -> EngineError {
        EngineError {
            code: self.code().to_string(),
            message: self.to_string(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EngineError {
    pub code: String,
    pub message: String,
}

impl From<CoreError> for EngineError {
    fn from(value: CoreError) -> Self {
        value.to_engine_error()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EngineResponse {
    pub ok: bool,
    pub data: Option<serde_json::Value>,
    pub error: Option<EngineError>,
}

impl EngineResponse {
    pub fn ok<T: Serialize>(value: &T) -> Self {
        match serde_json::to_value(value) {
            Ok(data) => Self {
                ok: true,
                data: Some(data),
                error: None,
            },
            Err(err) => Self::err(&CoreError::Internal(format!(
                "failed to serialize response: {err}"
            ))),
        }
    }

    pub fn ok_value(data: serde_json::Value) -> Self {
        Self {
            ok: true,
            data: Some(data),
            error: None,
        }
    }

    pub fn err(error: &CoreError) -> Self {
        Self {
            ok: false,
            data: None,
            error: Some(error.to_engine_error()),
        }
    }

    pub fn err_raw(code: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            ok: false,
            data: None,
            error: Some(EngineError {
                code: code.into(),
                message: message.into(),
            }),
        }
    }
}

// ============================================================================
// Helpers
// ============================================================================

pub fn now_rfc3339() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Secs, true)
}

pub fn format_timestamp(dt: DateTime<Utc>) -> String {
    dt.to_rfc3339_opts(SecondsFormat::Secs, true)
}

pub fn parse_date(s: &str) -> Result<NaiveDate, CoreError> {
    let trimmed = s.trim();
    if trimmed.len() != 10 {
        return Err(CoreError::InvalidInput(format!(
            "invalid date '{s}': expected YYYY-MM-DD"
        )));
    }
    NaiveDate::parse_from_str(trimmed, "%Y-%m-%d").map_err(|_| {
        CoreError::InvalidInput(format!("invalid date '{s}': expected YYYY-MM-DD"))
    })
}

pub fn format_date(d: NaiveDate) -> String {
    d.format("%Y-%m-%d").to_string()
}

pub fn today_utc_date() -> String {
    format_date(Utc::now().date_naive())
}

pub fn default_quantity() -> i64 {
    1
}

// ============================================================================
// Enums
// ============================================================================

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GroupType {
    Trip,
    Home,
    Couple,
    Other,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SplitMode {
    Equal,
    Exact,
    Percent,
    Shares,
    Adjustment,
    Itemized,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ExpenseCategory {
    General,
    Groceries,
    Dining,
    Rent,
    Utilities,
    Internet,
    Transportation,
    Fuel,
    Flight,
    Hotel,
    Entertainment,
    Movies,
    Shopping,
    Healthcare,
    Insurance,
    Gifts,
    Subscriptions,
    Education,
}

impl ExpenseCategory {
    pub fn as_str(&self) -> &'static str {
        match self {
            ExpenseCategory::General => "general",
            ExpenseCategory::Groceries => "groceries",
            ExpenseCategory::Dining => "dining",
            ExpenseCategory::Rent => "rent",
            ExpenseCategory::Utilities => "utilities",
            ExpenseCategory::Internet => "internet",
            ExpenseCategory::Transportation => "transportation",
            ExpenseCategory::Fuel => "fuel",
            ExpenseCategory::Flight => "flight",
            ExpenseCategory::Hotel => "hotel",
            ExpenseCategory::Entertainment => "entertainment",
            ExpenseCategory::Movies => "movies",
            ExpenseCategory::Shopping => "shopping",
            ExpenseCategory::Healthcare => "healthcare",
            ExpenseCategory::Insurance => "insurance",
            ExpenseCategory::Gifts => "gifts",
            ExpenseCategory::Subscriptions => "subscriptions",
            ExpenseCategory::Education => "education",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PaymentMethod {
    Cash,
    Upi,
    Venmo,
    Paypal,
    BankTransfer,
    Card,
    Other,
}

impl PaymentMethod {
    /// How the method reads inside a sentence.
    pub fn label(&self) -> &'static str {
        match self {
            PaymentMethod::Cash => "cash",
            PaymentMethod::Upi => "UPI",
            PaymentMethod::Venmo => "Venmo",
            PaymentMethod::Paypal => "PayPal",
            PaymentMethod::BankTransfer => "bank transfer",
            PaymentMethod::Card => "card",
            PaymentMethod::Other => "other",
        }
    }

    pub fn as_str(&self) -> &'static str {
        match self {
            PaymentMethod::Cash => "cash",
            PaymentMethod::Upi => "upi",
            PaymentMethod::Venmo => "venmo",
            PaymentMethod::Paypal => "paypal",
            PaymentMethod::BankTransfer => "bank_transfer",
            PaymentMethod::Card => "card",
            PaymentMethod::Other => "other",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RecurrenceFrequency {
    Daily,
    Weekly,
    Biweekly,
    Monthly,
    Yearly,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ThemeMode {
    System,
    Light,
    Dark,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ActivityType {
    ExpenseAdded,
    ExpenseUpdated,
    ExpenseDeleted,
    ExpenseRestored,
    SettlementAdded,
    SettlementUpdated,
    SettlementDeleted,
    CommentAdded,
    CommentDeleted,
    GroupCreated,
    GroupUpdated,
    GroupArchived,
    GroupDeleted,
    MemberAdded,
    MemberRemoved,
    FriendAdded,
    FriendUpdated,
    FriendRemoved,
    RecurringCreated,
    RecurringUpdated,
    RecurringDeleted,
    RecurringGenerated,
    DataImported,
}

// ============================================================================
// Core Domain DTOs
// ============================================================================

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct User {
    pub id: String,
    pub name: String,
    pub email: Option<String>,
    pub phone: Option<String>,
    pub upi_id: Option<String>,
    pub avatar_color: String,
    pub is_current_user: bool,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppSettings {
    pub default_currency: String,
    pub theme_mode: ThemeMode,
    pub app_lock_enabled: bool,
    pub reminders_enabled: bool,
    pub reminder_interval_hours: u32,
    /// Show balances in several currencies as one amount in the main one.
    #[serde(default)]
    pub single_currency: bool,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            default_currency: "INR".to_string(),
            theme_mode: ThemeMode::System,
            app_lock_enabled: false,
            reminders_enabled: true,
            reminder_interval_hours: 24,
            single_currency: false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CurrencyInfo {
    pub code: String,
    pub name: String,
    pub symbol: String,
    pub minor_units: u8,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct FxRatesSnapshot {
    pub base_currency: String,
    pub rates: BTreeMap<String, f64>,
    pub updated_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CurrencyAmount {
    pub currency: String,
    pub amount_minor: i64,
    /// Worked out with exchange rates.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub approximate: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Group {
    pub id: String,
    pub name: String,
    pub group_type: GroupType,
    pub member_ids: Vec<String>,
    pub simplify_debts: bool,
    pub default_split_mode: SplitMode,
    pub default_currency: String,
    pub invite_code: String,
    pub invite_link: String,
    pub is_archived: bool,
    pub created_at: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExpensePayer {
    pub user_id: String,
    pub paid_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExpenseShare {
    pub user_id: String,
    pub owed_minor: i64,
    pub percent_bp: Option<i64>,
    pub weight: Option<i64>,
    pub adjustment_minor: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExactSplitItem {
    pub user_id: String,
    pub amount_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PercentSplitItem {
    pub user_id: String,
    pub percent_bp: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SharesSplitItem {
    pub user_id: String,
    pub weight: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AdjustmentSplitItem {
    pub user_id: String,
    pub adjustment_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ItemizedLineItemInput {
    pub name: String,
    pub amount_minor: i64,
    #[serde(default = "default_quantity")]
    pub quantity: i64,
    pub assigned_user_ids: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ItemizedReceiptInput {
    pub items: Vec<ItemizedLineItemInput>,
    #[serde(default)]
    pub tax_minor: i64,
    #[serde(default)]
    pub tip_minor: i64,
    #[serde(default)]
    pub discount_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ItemizedUserBreakdown {
    pub user_id: String,
    pub items_minor: i64,
    pub tax_minor: i64,
    pub tip_minor: i64,
    pub discount_minor: i64,
    pub total_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ItemizedBreakdown {
    pub subtotal_minor: i64,
    pub tax_minor: i64,
    pub tip_minor: i64,
    pub discount_minor: i64,
    pub total_minor: i64,
    pub per_user: Vec<ItemizedUserBreakdown>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "mode", rename_all = "snake_case")]
pub enum SplitInput {
    Equal { participant_ids: Vec<String> },
    Exact { items: Vec<ExactSplitItem> },
    Percent { items: Vec<PercentSplitItem> },
    Shares { items: Vec<SharesSplitItem> },
    Adjustment { items: Vec<AdjustmentSplitItem> },
    Itemized { receipt: ItemizedReceiptInput },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExpenseComment {
    pub id: String,
    pub author_id: String,
    pub body: String,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Expense {
    pub id: String,
    pub group_id: Option<String>,
    pub description: String,
    pub total_minor: i64,
    pub currency: String,
    pub category: ExpenseCategory,
    pub date: String,
    pub notes: String,
    pub receipt_uri: Option<String>,
    pub payers: Vec<ExpensePayer>,
    pub split_mode: SplitMode,
    pub shares: Vec<ExpenseShare>,
    pub itemized: Option<ItemizedReceiptInput>,
    pub comments: Vec<ExpenseComment>,
    pub recurring_rule_id: Option<String>,
    pub created_by: String,
    pub created_at: String,
    pub updated_at: String,
    pub is_deleted: bool,
    pub deleted_at: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Settlement {
    pub id: String,
    pub group_id: Option<String>,
    pub from_user_id: String,
    pub to_user_id: String,
    pub amount_minor: i64,
    pub currency: String,
    pub payment_method: PaymentMethod,
    pub date: String,
    pub note: String,
    pub created_at: String,
    pub updated_at: String,
    pub is_deleted: bool,
    pub deleted_at: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RecurringRule {
    pub id: String,
    pub group_id: Option<String>,
    pub description: String,
    pub total_minor: i64,
    pub currency: String,
    pub category: ExpenseCategory,
    pub notes: String,
    pub payers: Vec<ExpensePayer>,
    pub split_input: SplitInput,
    pub frequency: RecurrenceFrequency,
    pub start_date: String,
    pub anchor_day: u32,
    pub next_due_date: String,
    pub end_date: Option<String>,
    pub active: bool,
    pub last_generated_date: Option<String>,
    pub created_by: String,
    pub created_at: String,
    pub updated_at: String,
}

/// Monthly limit on your own share of spending. `category: None` covers everything.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Budget {
    pub id: String,
    pub category: Option<ExpenseCategory>,
    pub amount_minor: i64,
    pub currency: String,
    pub created_at: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BudgetStatus {
    pub budget: Budget,
    pub month: String,
    pub spent_minor: i64,
    pub remaining_minor: i64,
    pub used_bp: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickAddDraft {
    pub description: String,
    pub amount_minor: Option<i64>,
    pub currency: String,
    pub category: ExpenseCategory,
    pub date: String,
    pub group_id: Option<String>,
    pub participant_ids: Vec<String>,
    pub payer_id: String,
    /// Names in the text that are not friends, are ambiguous, or are outside the group.
    pub unmatched_names: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CategorySuggestion {
    pub category: Option<ExpenseCategory>,
}

/// Square QR matrix, row by row, `1` for dark modules. Has no quiet zone.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QrCodeResponse {
    pub size: usize,
    pub modules: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DebtEdge {
    pub from_user_id: String,
    pub to_user_id: String,
    pub currency: String,
    pub amount_minor: i64,
    pub group_id: Option<String>,
    /// Worked out with exchange rates.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub approximate: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MemberBalance {
    pub user_id: String,
    pub currency: String,
    pub net_minor: i64,
    pub paid_minor: i64,
    pub owed_minor: i64,
    /// Worked out with exchange rates.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub approximate: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FriendSummary {
    pub user: User,
    /// The real amounts, for settling.
    pub balances_by_currency: Vec<CurrencyAmount>,
    /// The same, or one amount in the main currency if that is what the person wants to see.
    pub shown_balances: Vec<CurrencyAmount>,
    pub converted_net_minor: i64,
    pub display_currency: String,
    pub shared_group_count: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GroupSummary {
    pub group: Group,
    pub member_count: usize,
    pub total_spent_by_currency: Vec<CurrencyAmount>,
    pub your_balances_by_currency: Vec<CurrencyAmount>,
    pub your_converted_net_minor: i64,
    pub display_currency: String,
    pub expense_count: usize,
    /// Who owes you and whom you owe in this group, largest first.
    pub your_debts: Vec<DebtEdge>,
}

/// What happened in a group in one currency, over one month or since the start.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct GroupTotals {
    pub currency: String,
    /// Several currencies added up at the exchange rates.
    pub approximate: bool,
    pub spent_minor: i64,
    pub you_paid_minor: i64,
    pub your_share_minor: i64,
    pub payments_made_minor: i64,
    pub payments_received_minor: i64,
    /// How much this moved your balance: above zero is in your favour.
    pub balance_change_minor: i64,
    /// Everyone who paid or shared something, largest payer first.
    pub members: Vec<MemberTotals>,
}

impl GroupTotals {
    pub fn sort_members(&mut self) {
        self.members.sort_by(|a, b| b.paid_minor.cmp(&a.paid_minor).then(b.share_minor.cmp(&a.share_minor)));
    }

    pub fn work_out_balance_change(&mut self) {
        self.balance_change_minor =
            self.you_paid_minor - self.your_share_minor + self.payments_made_minor - self.payments_received_minor;
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct MemberTotals {
    pub user_id: String,
    pub paid_minor: i64,
    pub share_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FriendDetail {
    pub user: User,
    pub balances_by_currency: Vec<CurrencyAmount>,
    /// See [`FriendSummary::shown_balances`].
    pub shown_balances: Vec<CurrencyAmount>,
    pub converted_net_minor: i64,
    pub display_currency: String,
    pub shared_groups: Vec<GroupSummary>,
    pub direct_expenses: Vec<Expense>,
    pub shared_expenses: Vec<Expense>,
    pub settlements: Vec<Settlement>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GroupDetail {
    pub group: Group,
    pub members: Vec<User>,
    pub member_balances: Vec<MemberBalance>,
    pub total_spent_by_currency: Vec<CurrencyAmount>,
    pub converted_total_minor: i64,
    pub display_currency: String,
    pub raw_debts: Vec<DebtEdge>,
    pub simplified_debts: Vec<DebtEdge>,
    /// The real payments to make.
    pub active_debts: Vec<DebtEdge>,
    /// The same, or in the main currency if that is what the person wants to see.
    pub shown_debts: Vec<DebtEdge>,
    pub expenses: Vec<Expense>,
    pub settlements: Vec<Settlement>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BalancesSummary {
    pub display_currency: String,
    pub total_you_are_owed_minor: i64,
    pub total_you_owe_minor: i64,
    pub net_converted_minor: i64,
    pub by_currency: Vec<CurrencyAmount>,
    pub friend_balances: Vec<FriendSummary>,
    pub group_balances: Vec<GroupSummary>,
    pub simplified_suggestions: Vec<DebtEdge>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ActivityItem {
    pub id: String,
    pub activity_type: ActivityType,
    pub timestamp: String,
    pub actor_id: String,
    pub group_id: Option<String>,
    pub expense_id: Option<String>,
    pub settlement_id: Option<String>,
    pub summary: String,
    pub currency: Option<String>,
    pub user_net_impact_minor: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MonthlyTrendPoint {
    pub month: String,
    pub total_spent_minor: i64,
    pub your_share_minor: i64,
    pub you_paid_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CategoryBreakdownItem {
    pub category: ExpenseCategory,
    pub total_minor: i64,
    pub your_share_minor: i64,
    pub percentage_bp: i64,
    pub expense_count: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MemberSpendingTotal {
    pub user_id: String,
    pub name: String,
    pub paid_minor: i64,
    pub owed_minor: i64,
    pub net_minor: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GroupSpendingTotal {
    pub group_id: Option<String>,
    pub name: String,
    pub total_minor: i64,
    pub your_share_minor: i64,
    pub expense_count: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InsightsResponse {
    pub currency: String,
    pub monthly_trend: Vec<MonthlyTrendPoint>,
    pub category_breakdown: Vec<CategoryBreakdownItem>,
    pub member_totals: Vec<MemberSpendingTotal>,
    pub group_totals: Vec<GroupSpendingTotal>,
    pub total_spent_minor: i64,
    pub your_total_share_minor: i64,
    pub your_total_paid_minor: i64,
    pub expense_count: usize,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct BootstrapData {
    pub current_user: User,
    pub settings: AppSettings,
    pub currencies: Vec<CurrencyInfo>,
    pub fx_rates: FxRatesSnapshot,
    pub friends: Vec<FriendSummary>,
    pub groups: Vec<GroupSummary>,
    pub balances: BalancesSummary,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ExportFileResponse {
    pub filename: String,
    pub mime_type: String,
    pub content: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SplitPreviewResponse {
    pub total_minor: i64,
    pub currency: String,
    pub split_mode: SplitMode,
    pub payers: Vec<ExpensePayer>,
    pub shares: Vec<ExpenseShare>,
    pub itemized_breakdown: Option<ItemizedBreakdown>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GenerateRecurringResponse {
    pub generated_expenses: Vec<Expense>,
    pub updated_rules: Vec<RecurringRule>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ConvertAmountResponse {
    pub from_currency: String,
    pub to_currency: String,
    pub from_amount_minor: i64,
    pub to_amount_minor: i64,
    pub rate_used: f64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UpiUriResponse {
    pub uri: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DeleteAck {
    pub deleted: bool,
    pub id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DeleteCommentAck {
    pub deleted: bool,
    pub expense_id: String,
    pub comment_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PingResponse {
    pub version: String,
    pub status: String,
}

// ============================================================================
// Persisted State
// ============================================================================

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AppState {
    pub schema_version: u32,
    pub users: Vec<User>,
    pub groups: Vec<Group>,
    pub expenses: Vec<Expense>,
    pub settlements: Vec<Settlement>,
    pub recurring_rules: Vec<RecurringRule>,
    pub activities: Vec<ActivityItem>,
    pub settings: AppSettings,
    pub fx_rates: FxRatesSnapshot,
    /// Absent in files and backups written before 1.1.0.
    #[serde(default)]
    pub budgets: Vec<Budget>,
    /// Absent in files and backups written before 1.2.0.
    #[serde(default)]
    pub shared_groups: Vec<SharedGroup>,
    /// The account all of this belongs to. Absent while nobody is signed in.
    #[serde(default)]
    pub account_id: Option<String>,
    /// Codes of groups deleted here that the account has not left yet.
    #[serde(default)]
    pub leaving: BTreeSet<String>,
}

/// A group kept in step with other phones, or what is yours alone kept in step with your other devices.
/// See `share.rs`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SharedGroup {
    pub group_id: String,
    /// The group's address on the server. Only people who are in the group can use it.
    pub code: String,
    /// Which member the owner of this phone is, by the id everyone in the group uses.
    pub self_member_id: String,
    /// Server time of the newest change already merged.
    pub cursor_ms: i64,
    /// Members whose own phone has joined.
    pub joined: BTreeSet<String>,
    /// The version of each record the server and this phone agree on.
    pub synced: BTreeMap<String, RecordVersion>,
    /// Edits made here that the server does not have yet.
    pub pending: BTreeMap<String, RecordVersion>,
    /// What this version of the app could not read. It gets another try whenever the app starts.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub unread: Vec<SharedRecord>,
    /// The server knows this group, and that you are in it.
    #[serde(default)]
    pub online: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RecordVersion {
    pub version: i64,
    pub hash: String,
}

/// Declared in the order records have to be merged: people before the expenses that mention them.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SharedRecordKind {
    Group,
    Member,
    /// The kinds that follow are only in your own account, except for expenses and payments.
    Person,
    Expense,
    Settlement,
    Rule,
    Budget,
    Profile,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SharedRecord {
    pub id: String,
    pub kind: SharedRecordKind,
    /// Higher wins.
    pub version: i64,
    /// Member who made this version.
    pub by: String,
    /// The record itself, as JSON. The server does not look inside.
    pub body: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct SharedMember {
    pub id: String,
    pub name: String,
    pub avatar_color: String,
    pub joined: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct SharedGroupPreview {
    pub group_id: String,
    pub name: String,
    pub members: Vec<SharedMember>,
    pub already_joined: bool,
    /// The member you already are in another shared group, if they are in this one too.
    pub suggested_member_id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct SharedGroupInfo {
    pub group_id: String,
    pub code: String,
    pub self_member_id: String,
    pub cursor_ms: i64,
    pub joined_count: usize,
    pub online: bool,
    /// How much of the group this version of the app cannot read, so that its balances may be off.
    pub unread_count: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct ApplySharedResponse {
    pub changed: bool,
}

// ============================================================================
// Command Payloads
// ============================================================================

#[derive(Debug, Clone, Deserialize)]
pub struct IdRequest {
    pub id: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct UpdateProfileRequest {
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub email: Option<String>,
    #[serde(default)]
    pub phone: Option<String>,
    #[serde(default)]
    pub upi_id: Option<String>,
    #[serde(default)]
    pub avatar_color: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct UpdateSettingsRequest {
    #[serde(default)]
    pub default_currency: Option<String>,
    #[serde(default)]
    pub theme_mode: Option<ThemeMode>,
    #[serde(default)]
    pub app_lock_enabled: Option<bool>,
    #[serde(default)]
    pub reminders_enabled: Option<bool>,
    #[serde(default)]
    pub reminder_interval_hours: Option<u32>,
    #[serde(default)]
    pub single_currency: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SetExchangeRateRequest {
    pub currency: String,
    /// What one unit is worth in the main currency.
    pub worth: f64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SetLiveRatesRequest {
    /// Units of each currency for one US dollar, as rate services give them.
    pub rates: BTreeMap<String, f64>,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct ExchangeRate {
    pub currency: String,
    pub name: String,
    pub worth: f64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ConvertAmountRequest {
    pub amount_minor: i64,
    pub from_currency: String,
    pub to_currency: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct AddFriendRequest {
    pub name: String,
    #[serde(default)]
    pub email: Option<String>,
    #[serde(default)]
    pub phone: Option<String>,
    #[serde(default)]
    pub upi_id: Option<String>,
    #[serde(default)]
    pub avatar_color: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UpdateFriendRequest {
    pub id: String,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub email: Option<String>,
    #[serde(default)]
    pub phone: Option<String>,
    #[serde(default)]
    pub upi_id: Option<String>,
    #[serde(default)]
    pub avatar_color: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct ListGroupsRequest {
    #[serde(default)]
    pub include_archived: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct CreateGroupRequest {
    pub name: String,
    pub group_type: GroupType,
    #[serde(default)]
    pub member_ids: Vec<String>,
    #[serde(default)]
    pub simplify_debts: Option<bool>,
    #[serde(default)]
    pub default_split_mode: Option<SplitMode>,
    #[serde(default)]
    pub default_currency: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UpdateGroupRequest {
    pub id: String,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub group_type: Option<GroupType>,
    #[serde(default)]
    pub simplify_debts: Option<bool>,
    #[serde(default)]
    pub default_split_mode: Option<SplitMode>,
    #[serde(default)]
    pub default_currency: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ArchiveGroupRequest {
    pub id: String,
    pub archived: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct GroupMemberRequest {
    pub group_id: String,
    pub user_id: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct JoinByInviteRequest {
    pub invite_code: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PreviewSplitRequest {
    pub total_minor: i64,
    pub currency: String,
    pub payers: Vec<ExpensePayer>,
    pub split_input: SplitInput,
}

#[derive(Debug, Clone, Deserialize)]
pub struct CreateExpenseRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    pub description: String,
    pub total_minor: i64,
    pub currency: String,
    pub category: ExpenseCategory,
    pub date: String,
    #[serde(default)]
    pub notes: Option<String>,
    #[serde(default)]
    pub receipt_uri: Option<String>,
    pub payers: Vec<ExpensePayer>,
    pub split_input: SplitInput,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UpdateExpenseRequest {
    pub id: String,
    #[serde(default)]
    pub group_id: Option<String>,
    pub description: String,
    pub total_minor: i64,
    pub currency: String,
    pub category: ExpenseCategory,
    pub date: String,
    #[serde(default)]
    pub notes: Option<String>,
    #[serde(default)]
    pub receipt_uri: Option<String>,
    pub payers: Vec<ExpensePayer>,
    pub split_input: SplitInput,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct SearchExpensesRequest {
    #[serde(default)]
    pub query: Option<String>,
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub friend_id: Option<String>,
    #[serde(default)]
    pub category: Option<ExpenseCategory>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub start_date: Option<String>,
    #[serde(default)]
    pub end_date: Option<String>,
    #[serde(default)]
    pub min_amount_minor: Option<i64>,
    #[serde(default)]
    pub max_amount_minor: Option<i64>,
    #[serde(default)]
    pub include_deleted: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct AddCommentRequest {
    pub expense_id: String,
    pub body: String,
    #[serde(default)]
    pub author_id: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DeleteCommentRequest {
    pub expense_id: String,
    pub comment_id: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct CreateRecurringRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    pub description: String,
    pub total_minor: i64,
    pub currency: String,
    pub category: ExpenseCategory,
    #[serde(default)]
    pub notes: Option<String>,
    pub payers: Vec<ExpensePayer>,
    pub split_input: SplitInput,
    pub frequency: RecurrenceFrequency,
    pub start_date: String,
    #[serde(default)]
    pub end_date: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UpdateRecurringRequest {
    pub id: String,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub total_minor: Option<i64>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub category: Option<ExpenseCategory>,
    #[serde(default)]
    pub notes: Option<String>,
    #[serde(default)]
    pub payers: Option<Vec<ExpensePayer>>,
    #[serde(default)]
    pub split_input: Option<SplitInput>,
    #[serde(default)]
    pub frequency: Option<RecurrenceFrequency>,
    #[serde(default)]
    pub next_due_date: Option<String>,
    #[serde(default)]
    pub end_date: Option<String>,
    #[serde(default)]
    pub active: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct GenerateRecurringRequest {
    pub today_date: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct SimplifiedDebtsRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub force_simplify: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BuildUpiUriRequest {
    pub payee_upi_id: String,
    pub payee_name: String,
    pub amount_minor: i64,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct CreateSettlementRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    pub from_user_id: String,
    pub to_user_id: String,
    pub amount_minor: i64,
    pub currency: String,
    pub payment_method: PaymentMethod,
    pub date: String,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UpdateSettlementRequest {
    pub id: String,
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub from_user_id: Option<String>,
    #[serde(default)]
    pub to_user_id: Option<String>,
    #[serde(default)]
    pub amount_minor: Option<i64>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub payment_method: Option<PaymentMethod>,
    #[serde(default)]
    pub date: Option<String>,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SettleFriendRequest {
    pub friend_id: String,
    pub payment_method: PaymentMethod,
    pub date: String,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ListBudgetsRequest {
    pub month: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SetBudgetRequest {
    #[serde(default)]
    pub category: Option<ExpenseCategory>,
    pub amount_minor: i64,
    pub currency: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SuggestCategoryRequest {
    pub description: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ParseQuickAddRequest {
    pub text: String,
    pub today_date: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ShareGroupRequest {
    pub group_id: String,
    /// Needed once, when the profile still has no name.
    #[serde(default)]
    pub your_name: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct SharedGroupRequest {
    pub group_id: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PreviewSharedGroupRequest {
    pub records: Vec<SharedRecord>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct JoinSharedGroupRequest {
    pub code: String,
    pub records: Vec<SharedRecord>,
    /// The member you are; leave out to join as someone new.
    #[serde(default)]
    pub member_id: Option<String>,
    #[serde(default)]
    pub your_name: Option<String>,
    pub cursor_ms: i64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ApplySharedRecordsRequest {
    pub group_id: String,
    pub records: Vec<SharedRecord>,
    pub cursor_ms: i64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct PushedRecord {
    pub id: String,
    pub version: i64,
}

#[derive(Debug, Clone, Deserialize)]
pub struct MarkSharedPushedRequest {
    pub group_id: String,
    pub records: Vec<PushedRecord>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct UseAccountRequest {
    pub account_id: String,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub email: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct GroupCodeRequest {
    pub code: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct NewCodeResponse {
    pub code: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct FindShareCodeRequest {
    pub text: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct FindShareCodeResponse {
    pub code: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BuildQrRequest {
    pub text: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct ListSettlementsRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub friend_id: Option<String>,
    #[serde(default)]
    pub include_deleted: bool,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct ListActivityRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub friend_id: Option<String>,
    #[serde(default)]
    pub activity_type: Option<ActivityType>,
    #[serde(default)]
    pub query: Option<String>,
    #[serde(default)]
    pub limit: Option<usize>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct GroupTotalsRequest {
    pub id: String,
    /// `YYYY-MM`. Everything since the start when absent.
    #[serde(default)]
    pub month: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct InsightsRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub start_date: Option<String>,
    #[serde(default)]
    pub end_date: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct ExportCsvRequest {
    #[serde(default)]
    pub group_id: Option<String>,
    #[serde(default)]
    pub include_deleted: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ImportBackupRequest {
    pub json_content: String,
}

// ============================================================================
// Command Enum
// ============================================================================

#[derive(Debug, Clone, Deserialize)]
#[serde(tag = "cmd", content = "payload", rename_all = "snake_case")]
pub enum EngineCommand {
    Ping,
    GetBootstrap,
    LoadSampleData,
    ResetAllData,

    GetProfile,
    UpdateProfile(UpdateProfileRequest),
    GetSettings,
    UpdateSettings(UpdateSettingsRequest),

    ListCurrencies,
    GetFxRates,
    /// What every other currency is worth in the main one.
    ListExchangeRates,
    SetExchangeRate(SetExchangeRateRequest),
    SetLiveRates(SetLiveRatesRequest),
    ConvertAmount(ConvertAmountRequest),

    ListFriends,
    GetFriendDetail(IdRequest),
    AddFriend(AddFriendRequest),
    UpdateFriend(UpdateFriendRequest),
    RemoveFriend(IdRequest),

    ListGroups(ListGroupsRequest),
    GetGroupDetail(IdRequest),
    GetGroupTotals(GroupTotalsRequest),
    CreateGroup(CreateGroupRequest),
    UpdateGroup(UpdateGroupRequest),
    ArchiveGroup(ArchiveGroupRequest),
    DeleteGroup(IdRequest),
    AddGroupMember(GroupMemberRequest),
    RemoveGroupMember(GroupMemberRequest),
    RegenerateInviteCode(IdRequest),
    JoinGroupByInvite(JoinByInviteRequest),

    PreviewSplit(PreviewSplitRequest),
    PreviewItemized(ItemizedReceiptInput),
    AddExpense(CreateExpenseRequest),
    UpdateExpense(UpdateExpenseRequest),
    GetExpense(IdRequest),
    DeleteExpense(IdRequest),
    RestoreExpense(IdRequest),
    ListExpenses(SearchExpensesRequest),
    SearchExpenses(SearchExpensesRequest),
    AddComment(AddCommentRequest),
    DeleteComment(DeleteCommentRequest),

    ListRecurring,
    CreateRecurring(CreateRecurringRequest),
    UpdateRecurring(UpdateRecurringRequest),
    DeleteRecurring(IdRequest),
    GenerateDueRecurring(GenerateRecurringRequest),

    GetBalancesSummary,
    GetSimplifiedDebts(SimplifiedDebtsRequest),
    BuildUpiUri(BuildUpiUriRequest),
    RecordSettlement(CreateSettlementRequest),
    UpdateSettlement(UpdateSettlementRequest),
    DeleteSettlement(IdRequest),
    ListSettlements(ListSettlementsRequest),
    SettleFriend(SettleFriendRequest),
    BuildQr(BuildQrRequest),
    ShareGroup(ShareGroupRequest),
    /// Everything from now on belongs to this account.
    UseAccount(UseAccountRequest),
    /// Empties the device. What was saved online stays there.
    SignOut,
    NewCode,
    MarkGroupOnline(SharedGroupRequest),
    /// Takes a group off this device without touching it anywhere else.
    DropSharedGroup(SharedGroupRequest),
    /// Codes of groups deleted here that the account still has to leave.
    ListGroupsToLeave,
    MarkGroupLeft(GroupCodeRequest),
    ListSharedGroups,
    SharedChanges(SharedGroupRequest),
    MarkSharedPushed(MarkSharedPushedRequest),
    ApplySharedRecords(ApplySharedRecordsRequest),
    PreviewSharedGroup(PreviewSharedGroupRequest),
    JoinSharedGroup(JoinSharedGroupRequest),
    FindShareCode(FindShareCodeRequest),

    ParseQuickAdd(ParseQuickAddRequest),
    SuggestCategory(SuggestCategoryRequest),

    ListBudgets(ListBudgetsRequest),
    SetBudget(SetBudgetRequest),
    DeleteBudget(IdRequest),

    ListActivity(ListActivityRequest),
    GetInsights(InsightsRequest),

    ExportCsv(ExportCsvRequest),
    ExportBackupJson,
    ImportBackupJson(ImportBackupRequest),
}
