use crate::activity::{
    expense_user_net_impact, filter_activities, make_activity, settlement_user_net_impact,
};
use crate::analytics::compute_insights;
use crate::budgets::budget_statuses;
use crate::categorize::suggest_category;
use crate::currency::{
    convert_minor, format_minor_amount, supported_currencies, validate_supported_currency, BASE_CURRENCY,
};
use crate::debts::{
    build_upi_uri, compute_friend_balance_map, compute_member_balances, compute_raw_pairwise_debts,
    compute_simplified_debts_for_scope, convert_currency_amounts, map_to_currency_amounts,
};
use crate::export::{export_backup_json, export_csv, parse_and_validate_backup};
use crate::itemized::compute_itemized_breakdown;
use crate::models::*;
use crate::one_currency::OneCurrency;
use crate::quickadd::parse_quick_add;
use crate::recurrence::collect_due_dates;
use crate::sample_data::build_sample_state;
use crate::share;
use crate::splits::{compute_shares, validate_and_normalize_payers};
use crate::store::{empty_state, parse_state, JsonStore};
use chrono::Datelike;
use std::collections::{BTreeMap, BTreeSet};
use std::path::PathBuf;
use std::sync::{Mutex, PoisonError};
use uuid::Uuid;

pub(crate) const AVATAR_PALETTE: &[&str] = &[
    "#1CC29F", "#FF652F", "#5B6EF5", "#F5A623", "#8E44AD", "#2D9CDB", "#EB5757", "#27AE60",
];
const MAX_RECURRING_BATCH: usize = 366;

/// Folders used since the app started.
static OPENED: Mutex<BTreeSet<PathBuf>> = Mutex::new(BTreeSet::new());

pub struct SplitwiseService {
    /// Absent when the caller keeps the state itself, as the web app does.
    store: Option<JsonStore>,
    state: AppState,
    revision: u32,
}

impl SplitwiseService {
    pub fn open(data_dir: impl Into<PathBuf>) -> Result<Self, CoreError> {
        let store = JsonStore::open(data_dir)?;
        let state = store.load_or_init()?;
        let is_first = OPENED.lock().unwrap_or_else(PoisonError::into_inner).insert(store.data_dir().to_path_buf());
        let mut service = Self { store: Some(store), state, revision: 0 };
        if is_first {
            service.read_again();
        }
        Ok(service)
    }

    /// Keeps everything in memory. Save [`Self::state_json`] whenever [`Self::revision`] goes up.
    pub fn in_memory(state_json: Option<&str>) -> Result<Self, CoreError> {
        let state = state_json.map_or_else(|| Ok(empty_state()), |json| parse_state(json, "browser"))?;
        let mut service = Self { store: None, state, revision: 0 };
        service.read_again();
        Ok(service)
    }

    /// The app may have been updated since, and understand more now. If that cannot be saved, the next start tries again.
    fn read_again(&mut self) {
        let _ = self.change(share::read_again);
    }

    pub fn revision(&self) -> u32 {
        self.revision
    }

    pub fn state_json(&self) -> Result<String, CoreError> {
        serde_json::to_string(&self.state).map_err(|e| CoreError::Storage(e.to_string()))
    }

    pub fn state(&self) -> &AppState {
        &self.state
    }

    pub fn execute(&mut self, command: EngineCommand) -> Result<serde_json::Value, CoreError> {
        match command {
            EngineCommand::Ping => to_value(PingResponse {
                version: ENGINE_VERSION.to_string(),
                status: "ok".to_string(),
            }),
            EngineCommand::GetBootstrap => to_value(self.build_bootstrap()?),
            EngineCommand::LoadSampleData => {
                let prev = self.state.clone();
                self.state = build_sample_state()?;
                let boot = match self.build_bootstrap() {
                    Ok(b) => b,
                    Err(e) => {
                        self.state = prev;
                        return Err(e);
                    }
                };
                self.persist_or_rollback(prev, ())?;
                to_value(boot)
            }
            EngineCommand::ResetAllData => {
                let prev = self.state.clone();
                self.state = empty_state();
                let boot = match self.build_bootstrap() {
                    Ok(b) => b,
                    Err(e) => {
                        self.state = prev;
                        return Err(e);
                    }
                };
                self.persist_or_rollback(prev, ())?;
                to_value(boot)
            }

            EngineCommand::GetProfile => to_value(self.current_user()?.clone()),
            EngineCommand::UpdateProfile(req) => to_value(self.update_profile(req)?),
            EngineCommand::GetSettings => to_value(self.state.settings.clone()),
            EngineCommand::UpdateSettings(req) => to_value(self.update_settings(req)?),

            EngineCommand::ListCurrencies => to_value(supported_currencies()),
            EngineCommand::GetFxRates => to_value(self.state.fx_rates.clone()),
            EngineCommand::ListExchangeRates => to_value(self.list_exchange_rates()),
            EngineCommand::SetExchangeRate(req) => to_value(self.set_exchange_rate(&req)?),
            EngineCommand::SetLiveRates(req) => to_value(self.set_live_rates(&req)?),
            EngineCommand::ConvertAmount(req) => to_value(convert_minor(
                req.amount_minor,
                &req.from_currency,
                &req.to_currency,
                &self.state.fx_rates,
            )?),

            EngineCommand::ListFriends => to_value(self.list_friends()?),
            EngineCommand::GetFriendDetail(req) => to_value(self.get_friend_detail(&req.id)?),
            EngineCommand::AddFriend(req) => to_value(self.add_friend(req)?),
            EngineCommand::UpdateFriend(req) => to_value(self.update_friend(req)?),
            EngineCommand::RemoveFriend(req) => to_value(self.remove_friend(&req.id)?),

            EngineCommand::ListGroups(req) => to_value(self.list_groups(req.include_archived)?),
            EngineCommand::GetGroupDetail(req) => to_value(self.get_group_detail(&req.id)?),
            EngineCommand::GetGroupTotals(req) => to_value(self.get_group_totals(&req)?),
            EngineCommand::CreateGroup(req) => to_value(self.create_group(req)?),
            EngineCommand::UpdateGroup(req) => to_value(self.update_group(req)?),
            EngineCommand::ArchiveGroup(req) => to_value(self.archive_group(req)?),
            EngineCommand::DeleteGroup(req) => to_value(self.delete_group(&req.id)?),
            EngineCommand::AddGroupMember(req) => to_value(self.add_group_member(req)?),
            EngineCommand::RemoveGroupMember(req) => to_value(self.remove_group_member(req)?),
            EngineCommand::RegenerateInviteCode(req) => {
                to_value(self.regenerate_invite_code(&req.id)?)
            }
            EngineCommand::JoinGroupByInvite(req) => {
                to_value(self.join_group_by_invite(&req.invite_code)?)
            }

            EngineCommand::PreviewSplit(req) => to_value(self.preview_split(req)?),
            EngineCommand::PreviewItemized(receipt) => {
                to_value(compute_itemized_breakdown(&receipt)?)
            }
            EngineCommand::AddExpense(req) => to_value(self.add_expense(req)?),
            EngineCommand::UpdateExpense(req) => to_value(self.update_expense(req)?),
            EngineCommand::GetExpense(req) => to_value(self.get_expense(&req.id)?.clone()),
            EngineCommand::DeleteExpense(req) => to_value(self.delete_expense(&req.id)?),
            EngineCommand::RestoreExpense(req) => to_value(self.restore_expense(&req.id)?),
            EngineCommand::ListExpenses(req) | EngineCommand::SearchExpenses(req) => {
                to_value(self.search_expenses(&req)?)
            }
            EngineCommand::AddComment(req) => to_value(self.add_comment(req)?),
            EngineCommand::DeleteComment(req) => to_value(self.delete_comment(req)?),

            EngineCommand::ListRecurring => to_value(self.list_recurring()),
            EngineCommand::CreateRecurring(req) => to_value(self.create_recurring(req)?),
            EngineCommand::UpdateRecurring(req) => to_value(self.update_recurring(req)?),
            EngineCommand::DeleteRecurring(req) => to_value(self.delete_recurring(&req.id)?),
            EngineCommand::GenerateDueRecurring(req) => {
                to_value(self.generate_due_recurring(&req.today_date)?)
            }

            EngineCommand::GetBalancesSummary => to_value(self.build_balances_summary()?),
            EngineCommand::GetSimplifiedDebts(req) => to_value(self.get_simplified_debts(&req)?),
            EngineCommand::BuildUpiUri(req) => to_value(UpiUriResponse {
                uri: build_upi_uri(
                    &req.payee_upi_id,
                    &req.payee_name,
                    req.amount_minor,
                    req.currency.as_deref().unwrap_or("INR"),
                    req.note.as_deref(),
                )?,
            }),
            EngineCommand::RecordSettlement(req) => to_value(self.record_settlement(req)?),
            EngineCommand::UpdateSettlement(req) => to_value(self.update_settlement(req)?),
            EngineCommand::DeleteSettlement(req) => to_value(self.delete_settlement(&req.id)?),
            EngineCommand::ListSettlements(req) => to_value(self.list_settlements(&req)),
            EngineCommand::SettleFriend(req) => to_value(self.settle_friend(req)?),
            EngineCommand::BuildQr(req) => to_value(build_qr(&req.text)?),
            EngineCommand::ShareGroup(req) => {
                let shared = self.change(|state| share::start_sharing(state, &req))?;
                to_value(shared_group_info(&shared))
            }
            EngineCommand::UseAccount(req) => {
                let changed = self.change(|state| share::use_account(state, &req))?;
                to_value(ApplySharedResponse { changed })
            }
            EngineCommand::SignOut => to_value(self.change(|state| {
                *state = share::signed_out(state);
                Ok(ApplySharedResponse { changed: true })
            })?),
            EngineCommand::NewCode => to_value(NewCodeResponse { code: share::new_code() }),
            EngineCommand::MarkGroupOnline(req) => to_value(self.change(|state| {
                state.shared_groups.iter_mut().filter(|s| s.group_id == req.group_id).for_each(|s| s.online = true);
                Ok(ApplySharedResponse { changed: false })
            })?),
            EngineCommand::DropSharedGroup(req) => to_value(self.change(|state| {
                share::drop_group(state, &req.group_id);
                Ok(DeleteAck { deleted: true, id: req.group_id })
            })?),
            EngineCommand::ListGroupsToLeave => to_value(&self.state.leaving),
            EngineCommand::MarkGroupLeft(req) => to_value(self.change(|state| {
                state.leaving.remove(&req.code);
                Ok(ApplySharedResponse { changed: false })
            })?),
            EngineCommand::ListSharedGroups => {
                to_value(self.state.shared_groups.iter().map(shared_group_info).collect::<Vec<_>>())
            }
            EngineCommand::SharedChanges(req) => {
                to_value(self.change(|state| share::collect_changes(state, &req.group_id))?)
            }
            EngineCommand::MarkSharedPushed(req) => to_value(self.change(|state| {
                share::mark_pushed(state, &req)?;
                Ok(ApplySharedResponse { changed: false })
            })?),
            EngineCommand::ApplySharedRecords(req) => to_value(self.change(|state| {
                let changed = share::receive(state, &req.group_id, req.records, req.cursor_ms)?;
                Ok(ApplySharedResponse { changed })
            })?),
            EngineCommand::PreviewSharedGroup(req) => to_value(share::preview(&self.state, &req.records)?),
            EngineCommand::JoinSharedGroup(req) => to_value(self.change(|state| share::join(state, req))?),
            EngineCommand::FindShareCode(req) => {
                to_value(FindShareCodeResponse { code: share::find_code(&req.text) })
            }

            EngineCommand::ParseQuickAdd(req) => to_value(parse_quick_add(
                &self.state,
                &req.text,
                parse_date(&req.today_date)?,
            )?),
            EngineCommand::SuggestCategory(req) => to_value(CategorySuggestion {
                category: suggest_category(&self.state, &req.description),
            }),

            EngineCommand::ListBudgets(req) => to_value(budget_statuses(&self.state, &req.month)?),
            EngineCommand::SetBudget(req) => to_value(self.set_budget(req)?),
            EngineCommand::DeleteBudget(req) => to_value(self.delete_budget(&req.id)?),

            EngineCommand::ListActivity(req) => to_value(filter_activities(&self.state, &req)),
            EngineCommand::GetInsights(req) => to_value(compute_insights(&self.state, &req)?),

            EngineCommand::ExportCsv(req) => to_value(export_csv(
                &self.state,
                req.group_id.as_deref(),
                req.include_deleted,
            )?),
            EngineCommand::ExportBackupJson => to_value(export_backup_json(&self.state)?),
            EngineCommand::ImportBackupJson(req) => {
                to_value(self.import_backup_json(&req.json_content)?)
            }
        }
    }

    // ========================================================================
    // Helpers
    // ========================================================================

    /// Runs `edit` and saves the result, or leaves everything as it was. Skips the disk when nothing changed.
    fn change<T>(&mut self, edit: impl FnOnce(&mut AppState) -> Result<T, CoreError>) -> Result<T, CoreError> {
        let prev = self.state.clone();
        match edit(&mut self.state) {
            Ok(out) if self.state == prev => Ok(out),
            Ok(out) => self.persist_or_rollback(prev, out),
            Err(err) => {
                self.state = prev;
                Err(err)
            }
        }
    }

    fn persist_or_rollback<T>(&mut self, prev: AppState, out: T) -> Result<T, CoreError> {
        if let Some(store) = &self.store {
            if let Err(err) = store.save_atomic(&self.state) {
                self.state = prev;
                return Err(err);
            }
        }
        self.revision = self.revision.wrapping_add(1);
        Ok(out)
    }

    fn current_user(&self) -> Result<&User, CoreError> {
        self.state
            .users
            .iter()
            .find(|u| u.is_current_user)
            .ok_or_else(|| CoreError::Internal("current user record is missing".to_string()))
    }

    fn current_user_id(&self) -> Result<String, CoreError> {
        Ok(self.current_user()?.id.clone())
    }

    fn user_name(&self, user_id: &str) -> String {
        self.state
            .users
            .iter()
            .find(|u| u.id == user_id)
            .map(|u| u.name.clone())
            .unwrap_or_else(|| user_id.to_string())
    }

    fn ensure_user_exists(&self, user_id: &str) -> Result<(), CoreError> {
        if self.state.users.iter().any(|u| u.id == user_id) {
            Ok(())
        } else {
            Err(CoreError::NotFound(format!("user '{user_id}' not found")))
        }
    }

    fn ensure_group_exists(&self, group_id: &str) -> Result<&Group, CoreError> {
        self.state
            .groups
            .iter()
            .find(|g| g.id == group_id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{group_id}' not found")))
    }

    fn normalize_group_id(&self, raw: Option<&str>) -> Result<Option<String>, CoreError> {
        match raw.map(str::trim).filter(|s| !s.is_empty()) {
            Some(gid) => {
                self.ensure_group_exists(gid)?;
                Ok(Some(gid.to_string()))
            }
            None => Ok(None),
        }
    }

    fn ensure_users_in_scope(
        &self,
        group_id: Option<&str>,
        user_ids: impl IntoIterator<Item = String>,
    ) -> Result<(), CoreError> {
        let member_set: Option<BTreeSet<&str>> = match group_id {
            Some(gid) => {
                let g = self.ensure_group_exists(gid)?;
                Some(g.member_ids.iter().map(String::as_str).collect())
            }
            None => None,
        };
        for uid in user_ids {
            self.ensure_user_exists(&uid)?;
            if let Some(ref set) = member_set {
                if !set.contains(uid.as_str()) {
                    return Err(CoreError::InvalidInput(format!(
                        "user '{uid}' is not a member of the selected group"
                    )));
                }
            }
        }
        Ok(())
    }

    fn generate_invite_code(&self) -> String {
        loop {
            let raw = Uuid::new_v4().simple().to_string().to_ascii_uppercase();
            let code: String = raw.chars().take(8).collect();
            if !self.state.groups.iter().any(|g| g.invite_code == code) {
                return code;
            }
        }
    }

    fn build_bootstrap(&self) -> Result<BootstrapData, CoreError> {
        let balances = self.build_balances_summary()?;
        Ok(BootstrapData {
            current_user: self.current_user()?.clone(),
            settings: self.state.settings.clone(),
            currencies: supported_currencies(),
            fx_rates: self.state.fx_rates.clone(),
            friends: balances.friend_balances.clone(),
            groups: balances.group_balances.clone(),
            balances,
        })
    }

    // ========================================================================
    // Profile, Settings, FX
    // ========================================================================

    fn update_profile(&mut self, req: UpdateProfileRequest) -> Result<User, CoreError> {
        let idx = self
            .state
            .users
            .iter()
            .position(|u| u.is_current_user)
            .ok_or_else(|| CoreError::Internal("current user record is missing".to_string()))?;

        let mut candidate = self.state.users[idx].clone();
        if let Some(name) = req.name {
            let trimmed = name.trim();
            if trimmed.is_empty() {
                return Err(CoreError::InvalidInput("Enter a name".to_string()));
            }
            candidate.name = trimmed.to_string();
        }
        apply_optional_email(&mut candidate.email, req.email)?;
        apply_optional_text(&mut candidate.phone, req.phone);
        apply_optional_upi(&mut candidate.upi_id, req.upi_id)?;
        if let Some(color) = req.avatar_color {
            let trimmed = color.trim();
            if !trimmed.is_empty() {
                candidate.avatar_color = trimmed.to_string();
            }
        }

        let prev = self.state.clone();
        self.state.users[idx] = candidate.clone();
        self.persist_or_rollback(prev, candidate)
    }

    fn update_settings(&mut self, req: UpdateSettingsRequest) -> Result<AppSettings, CoreError> {
        let mut candidate = self.state.settings.clone();
        if let Some(currency) = req.default_currency {
            let info = validate_supported_currency(&currency)?;
            candidate.default_currency = info.code;
        }
        if let Some(theme) = req.theme_mode {
            candidate.theme_mode = theme;
        }
        if let Some(lock) = req.app_lock_enabled {
            candidate.app_lock_enabled = lock;
        }
        if let Some(rem) = req.reminders_enabled {
            candidate.reminders_enabled = rem;
        }
        if let Some(hours) = req.reminder_interval_hours {
            if hours == 0 || hours > 24 * 30 {
                return Err(CoreError::InvalidInput(
                    "reminder_interval_hours must be between 1 and 720".to_string(),
                ));
            }
            candidate.reminder_interval_hours = hours;
        }
        if let Some(single) = req.single_currency {
            candidate.single_currency = single;
        }
        let prev = self.state.clone();
        self.state.settings = candidate.clone();
        self.persist_or_rollback(prev, candidate)
    }

    fn list_exchange_rates(&self) -> Vec<ExchangeRate> {
        let main = &self.state.settings.default_currency;
        let rates = &self.state.fx_rates.rates;
        let of_main = rates.get(main).copied().unwrap_or(1.0);
        supported_currencies()
            .into_iter()
            .filter(|c| c.code != *main)
            .filter_map(|c| Some(ExchangeRate { worth: of_main / rates.get(&c.code)?, currency: c.code, name: c.name }))
            .collect()
    }

    /// Changes what one currency is worth in the main one, and leaves the worth of all others as it is.
    fn set_exchange_rate(&mut self, req: &SetExchangeRateRequest) -> Result<Vec<ExchangeRate>, CoreError> {
        let info = validate_supported_currency(&req.currency)?;
        let main = self.state.settings.default_currency.clone();
        if info.code == main {
            return Err(CoreError::InvalidInput(format!("{main} is your main currency, so it needs no rate")));
        }
        if !(1e-9..=1e9).contains(&req.worth) {
            return Err(CoreError::InvalidInput(format!("Enter what 1 {} is worth in {main}", info.code)));
        }
        self.change(|state| {
            let rates = &mut state.fx_rates.rates;
            // They are kept per dollar, so a new worth of the dollar moves all the others along with the main one.
            let of_main = rates.get(&main).copied().unwrap_or(1.0);
            if info.code == BASE_CURRENCY {
                let factor = req.worth / of_main;
                rates.iter_mut().filter(|(code, _)| *code != BASE_CURRENCY).for_each(|(_, rate)| *rate *= factor);
                rates.insert(main.clone(), req.worth);
            } else {
                rates.insert(info.code.clone(), of_main / req.worth);
            }
            state.fx_rates.updated_at = now_rfc3339();
            Ok(())
        })?;
        Ok(self.list_exchange_rates())
    }

    /// Takes over the rates of a rate service. All of them or none, so that they stay in proportion.
    fn set_live_rates(&mut self, req: &SetLiveRatesRequest) -> Result<Vec<ExchangeRate>, CoreError> {
        let mut rates = BTreeMap::new();
        for currency in supported_currencies() {
            let rate = req.rates.get(&currency.code).copied().filter(|rate| (1e-9..=1e9).contains(rate));
            rates.insert(currency.code, rate.ok_or_else(|| CoreError::InvalidInput("These rates are incomplete, so yours were kept".to_string()))?);
        }
        if rates.get(BASE_CURRENCY) != Some(&1.0) {
            return Err(CoreError::InvalidInput("These rates are not for the US dollar, so yours were kept".to_string()));
        }
        self.change(|state| {
            state.fx_rates.rates.extend(rates);
            state.fx_rates.updated_at = now_rfc3339();
            Ok(())
        })?;
        Ok(self.list_exchange_rates())
    }

    /// What to show for these amounts: each of them, or all as one.
    fn shown(&self, amounts: &[CurrencyAmount]) -> Vec<CurrencyAmount> {
        match OneCurrency::wanted(&self.state) {
            Some(one) => one.amounts(amounts.to_vec()),
            None => amounts.to_vec(),
        }
    }

    // ========================================================================
    // Friends
    // ========================================================================

    fn list_friends(&self) -> Result<Vec<FriendSummary>, CoreError> {
        let current_id = self.current_user_id()?;
        let display_currency = self.state.settings.default_currency.clone();
        let friend_map = compute_friend_balance_map(
            &current_id,
            &self.state.groups,
            &self.state.expenses,
            &self.state.settlements,
        )?;

        let mut list: Vec<FriendSummary> = self
            .state
            .users
            .iter()
            .filter(|u| !u.is_current_user)
            .map(|u| {
                let by_cur = friend_map
                    .get(&u.id)
                    .map(map_to_currency_amounts)
                    .unwrap_or_default();
                let converted =
                    convert_currency_amounts(&by_cur, &display_currency, &self.state.fx_rates);
                let shared_group_count = self
                    .state
                    .groups
                    .iter()
                    .filter(|g| !g.is_archived && g.member_ids.contains(&u.id))
                    .count();
                FriendSummary {
                    user: u.clone(),
                    shown_balances: self.shown(&by_cur),
                    balances_by_currency: by_cur,
                    converted_net_minor: converted,
                    display_currency: display_currency.clone(),
                    shared_group_count,
                }
            })
            .collect();

        list.sort_by(|a, b| a.user.name.to_lowercase().cmp(&b.user.name.to_lowercase()));
        Ok(list)
    }

    fn get_friend_detail(&self, friend_id: &str) -> Result<FriendDetail, CoreError> {
        let current_id = self.current_user_id()?;
        let friend = self
            .state
            .users
            .iter()
            .find(|u| u.id == friend_id && !u.is_current_user)
            .cloned()
            .ok_or_else(|| CoreError::NotFound(format!("friend '{friend_id}' not found")))?;

        let display_currency = self.state.settings.default_currency.clone();
        let friend_map = compute_friend_balance_map(
            &current_id,
            &self.state.groups,
            &self.state.expenses,
            &self.state.settlements,
        )?;
        let by_cur = friend_map
            .get(&friend.id)
            .map(map_to_currency_amounts)
            .unwrap_or_default();
        let converted = convert_currency_amounts(&by_cur, &display_currency, &self.state.fx_rates);

        let all_group_summaries = self.list_groups(true)?;
        let shared_groups = all_group_summaries
            .into_iter()
            .filter(|gs| gs.group.member_ids.contains(&friend.id))
            .collect();

        let mut direct_expenses: Vec<Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.is_none() && expense_involves(e, &friend.id))
            .cloned()
            .collect();
        sort_expenses_desc(&mut direct_expenses);

        let mut shared_expenses: Vec<Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| {
                !e.is_deleted
                    && expense_involves(e, &friend.id)
                    && expense_involves(e, &current_id)
            })
            .cloned()
            .collect();
        sort_expenses_desc(&mut shared_expenses);

        let mut settlements: Vec<Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| {
                !s.is_deleted
                    && (s.from_user_id == friend.id || s.to_user_id == friend.id)
            })
            .cloned()
            .collect();
        sort_settlements_desc(&mut settlements);

        Ok(FriendDetail {
            user: friend,
            shown_balances: self.shown(&by_cur),
            balances_by_currency: by_cur,
            converted_net_minor: converted,
            display_currency,
            shared_groups,
            direct_expenses,
            shared_expenses,
            settlements,
        })
    }

    fn add_friend(&mut self, req: AddFriendRequest) -> Result<User, CoreError> {
        let name = req.name.trim();
        if name.is_empty() {
            return Err(CoreError::InvalidInput(
                "Enter a name".to_string(),
            ));
        }
        let mut email = None;
        apply_optional_email(&mut email, req.email)?;
        let mut phone = None;
        apply_optional_text(&mut phone, req.phone);
        let mut upi_id = None;
        apply_optional_upi(&mut upi_id, req.upi_id)?;

        let avatar_color = req
            .avatar_color
            .map(|c| c.trim().to_string())
            .filter(|c| !c.is_empty())
            .unwrap_or_else(|| {
                let idx = self.state.users.len() % AVATAR_PALETTE.len();
                AVATAR_PALETTE[idx].to_string()
            });

        let user = User {
            id: format!("u_{}", Uuid::new_v4().simple()),
            name: name.to_string(),
            email,
            phone,
            upi_id,
            avatar_color,
            is_current_user: false,
            created_at: now_rfc3339(),
        };

        let current_id = self.current_user_id()?;
        let prev = self.state.clone();
        self.state.users.push(user.clone());
        self.state.activities.push(make_activity(
            ActivityType::FriendAdded,
            current_id,
            None,
            None,
            None,
            format!("You added friend \"{}\"", user.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, user)
    }

    fn update_friend(&mut self, req: UpdateFriendRequest) -> Result<User, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .users
            .iter()
            .position(|u| u.id == req.id && !u.is_current_user)
            .ok_or_else(|| CoreError::NotFound(format!("friend '{}' not found", req.id)))?;

        let mut candidate = self.state.users[idx].clone();
        if let Some(name) = req.name {
            let trimmed = name.trim();
            if trimmed.is_empty() {
                return Err(CoreError::InvalidInput(
                    "Enter a name".to_string(),
                ));
            }
            candidate.name = trimmed.to_string();
        }
        apply_optional_email(&mut candidate.email, req.email)?;
        apply_optional_text(&mut candidate.phone, req.phone);
        apply_optional_upi(&mut candidate.upi_id, req.upi_id)?;
        if let Some(color) = req.avatar_color {
            let trimmed = color.trim();
            if !trimmed.is_empty() {
                candidate.avatar_color = trimmed.to_string();
            }
        }

        let prev = self.state.clone();
        self.state.users[idx] = candidate.clone();
        self.state.activities.push(make_activity(
            ActivityType::FriendUpdated,
            current_id,
            None,
            None,
            None,
            format!("You updated friend \"{}\"", candidate.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, candidate)
    }

    fn remove_friend(&mut self, friend_id: &str) -> Result<DeleteAck, CoreError> {
        let current_id = self.current_user_id()?;
        if friend_id == current_id {
            return Err(CoreError::Conflict(
                "cannot remove the current user".to_string(),
            ));
        }
        let friend_name = self
            .state
            .users
            .iter()
            .find(|u| u.id == friend_id)
            .map(|u| u.name.clone())
            .ok_or_else(|| CoreError::NotFound(format!("friend '{friend_id}' not found")))?;

        let friend_map = compute_friend_balance_map(
            &current_id,
            &self.state.groups,
            &self.state.expenses,
            &self.state.settlements,
        )?;
        let unsettled = friend_map
            .get(friend_id)
            .map(|m| m.values().any(|&v| v != 0))
            .unwrap_or(false);
        if unsettled {
            return Err(CoreError::Conflict(format!(
                "Settle up with {friend_name} before removing them"
            )));
        }

        if self
            .state
            .groups
            .iter()
            .any(|g| g.member_ids.iter().any(|m| m == friend_id))
        {
            return Err(CoreError::Conflict(format!(
                "Take {friend_name} out of your groups first"
            )));
        }

        let referenced_exp = self
            .state
            .expenses
            .iter()
            .any(|e| expense_involves(e, friend_id));
        let referenced_st = self
            .state
            .settlements
            .iter()
            .any(|s| s.from_user_id == friend_id || s.to_user_id == friend_id);
        let referenced_rec = self.state.recurring_rules.iter().any(|r| {
            r.payers.iter().any(|p| p.user_id == friend_id)
                || split_input_involves(&r.split_input, friend_id)
        });
        if referenced_exp || referenced_st || referenced_rec {
            return Err(CoreError::Conflict(format!(
                "{friend_name} is part of expenses or payments you recorded, so they have to stay"
            )));
        }

        let prev = self.state.clone();
        self.state.users.retain(|u| u.id != friend_id);
        self.state.activities.push(make_activity(
            ActivityType::FriendRemoved,
            current_id,
            None,
            None,
            None,
            format!("You removed friend \"{friend_name}\""),
            None,
            None,
        ));
        self.persist_or_rollback(
            prev,
            DeleteAck {
                deleted: true,
                id: friend_id.to_string(),
            },
        )
    }

    // ========================================================================
    // Groups
    // ========================================================================

    fn list_groups(&self, include_archived: bool) -> Result<Vec<GroupSummary>, CoreError> {
        let current_id = self.current_user_id()?;
        let display_currency = self.state.settings.default_currency.clone();

        let mut summaries = Vec::new();
        for g in &self.state.groups {
            if !include_archived && g.is_archived {
                continue;
            }
            summaries.push(self.build_group_summary(g, &current_id, &display_currency));
        }
        summaries.sort_by(|a, b| a.group.name.to_lowercase().cmp(&b.group.name.to_lowercase()));
        Ok(summaries)
    }

    fn build_group_summary(
        &self,
        g: &Group,
        current_id: &str,
        display_currency: &str,
    ) -> GroupSummary {
        let g_exp: Vec<&Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(g.id.as_str()))
            .collect();
        let g_st: Vec<&Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(g.id.as_str()))
            .collect();

        let mut spent_map: BTreeMap<String, i128> = BTreeMap::new();
        for e in &g_exp {
            *spent_map.entry(e.currency.clone()).or_insert(0) += e.total_minor as i128;
        }
        let total_spent_by_currency = map_to_currency_amounts(&spent_map);

        let member_balances = compute_member_balances(&g_exp, &g_st, Some(&g.member_ids));
        let mut your_map: BTreeMap<String, i128> = BTreeMap::new();
        for mb in member_balances {
            if mb.user_id == current_id && mb.net_minor != 0 {
                your_map.insert(mb.currency, mb.net_minor as i128);
            }
        }
        let your_balances_by_currency = map_to_currency_amounts(&your_map);
        let your_converted_net_minor = convert_currency_amounts(
            &your_balances_by_currency,
            display_currency,
            &self.state.fx_rates,
        );

        let debts = if g.simplify_debts {
            compute_simplified_debts_for_scope(&g_exp, &g_st, Some(g.id.as_str()))
        } else {
            compute_raw_pairwise_debts(&g_exp, &g_st, Some(g.id.as_str()))
        };
        let mut your_debts = debts.unwrap_or_default();
        your_debts.retain(|d| d.from_user_id == current_id || d.to_user_id == current_id);
        your_debts.sort_by_key(|d| std::cmp::Reverse(d.amount_minor));
        if let Some(one) = OneCurrency::wanted(&self.state) {
            your_debts = one.debts(&your_debts);
        }

        GroupSummary {
            group: g.clone(),
            member_count: g.member_ids.len(),
            total_spent_by_currency: self.shown(&total_spent_by_currency),
            your_balances_by_currency: self.shown(&your_balances_by_currency),
            your_converted_net_minor,
            display_currency: display_currency.to_string(),
            expense_count: g_exp.len(),
            your_debts,
        }
    }

    fn get_group_totals(&self, req: &GroupTotalsRequest) -> Result<Vec<GroupTotals>, CoreError> {
        let id = self.ensure_group_exists(&req.id)?.id.as_str();
        let me = self.current_user_id()?;
        let counts = |group_id: &Option<String>, date: &str| {
            group_id.as_deref() == Some(id) && req.month.as_deref().is_none_or(|month| date.starts_with(month))
        };
        let mut by_currency: BTreeMap<&str, GroupTotals> = BTreeMap::new();
        fn of<'a, 'b>(all: &'b mut BTreeMap<&'a str, GroupTotals>, currency: &'a str) -> &'b mut GroupTotals {
            all.entry(currency).or_insert_with(|| GroupTotals { currency: currency.to_string(), ..GroupTotals::default() })
        }
        fn member<'a>(totals: &'a mut GroupTotals, user_id: &str) -> &'a mut MemberTotals {
            let at = totals.members.iter().position(|m| m.user_id == user_id).unwrap_or_else(|| {
                totals.members.push(MemberTotals { user_id: user_id.to_string(), paid_minor: 0, share_minor: 0 });
                totals.members.len() - 1
            });
            &mut totals.members[at]
        }
        for e in self.state.expenses.iter().filter(|e| !e.is_deleted && counts(&e.group_id, &e.date)) {
            let totals = of(&mut by_currency, &e.currency);
            totals.spent_minor += e.total_minor;
            for payer in &e.payers {
                member(totals, &payer.user_id).paid_minor += payer.paid_minor;
            }
            for share in &e.shares {
                member(totals, &share.user_id).share_minor += share.owed_minor;
            }
        }
        for s in self.state.settlements.iter().filter(|s| !s.is_deleted && counts(&s.group_id, &s.date)) {
            let totals = of(&mut by_currency, &s.currency);
            if s.from_user_id == me {
                totals.payments_made_minor += s.amount_minor;
            } else if s.to_user_id == me {
                totals.payments_received_minor += s.amount_minor;
            }
        }
        let mut all: Vec<GroupTotals> = by_currency.into_values().collect();
        for totals in &mut all {
            totals.members.retain(|m| m.paid_minor != 0 || m.share_minor != 0);
            totals.sort_members();
            if let Some(mine) = totals.members.iter().find(|m| m.user_id == me) {
                totals.you_paid_minor = mine.paid_minor;
                totals.your_share_minor = mine.share_minor;
            }
            totals.work_out_balance_change();
        }
        all.sort_by_key(|totals| std::cmp::Reverse(totals.spent_minor));
        Ok(match OneCurrency::wanted(&self.state) {
            Some(one) => one.totals(all),
            None => all,
        })
    }

    fn get_group_detail(&self, group_id: &str) -> Result<GroupDetail, CoreError> {
        let group = self.ensure_group_exists(group_id)?.clone();
        let display_currency = self.state.settings.default_currency.clone();

        let members: Vec<User> = group
            .member_ids
            .iter()
            .filter_map(|mid| self.state.users.iter().find(|u| u.id == *mid).cloned())
            .collect();

        let g_exp_refs: Vec<&Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(group.id.as_str()))
            .collect();
        let g_st_refs: Vec<&Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(group.id.as_str()))
            .collect();

        let member_balances =
            compute_member_balances(&g_exp_refs, &g_st_refs, Some(&group.member_ids));

        let mut spent_map: BTreeMap<String, i128> = BTreeMap::new();
        for e in &g_exp_refs {
            *spent_map.entry(e.currency.clone()).or_insert(0) += e.total_minor as i128;
        }
        let total_spent_by_currency = map_to_currency_amounts(&spent_map);
        let converted_total_minor = convert_currency_amounts(
            &total_spent_by_currency,
            &display_currency,
            &self.state.fx_rates,
        );

        let raw_debts =
            compute_raw_pairwise_debts(&g_exp_refs, &g_st_refs, Some(group.id.as_str()))?;
        let simplified_debts = compute_simplified_debts_for_scope(
            &g_exp_refs,
            &g_st_refs,
            Some(group.id.as_str()),
        )?;
        let active_debts = if group.simplify_debts {
            simplified_debts.clone()
        } else {
            raw_debts.clone()
        };
        let (member_balances, shown_debts) = match OneCurrency::wanted(&self.state) {
            Some(one) => (one.members(member_balances), one.debts(&active_debts)),
            None => (member_balances, active_debts.clone()),
        };

        let mut expenses: Vec<Expense> = g_exp_refs.into_iter().cloned().collect();
        sort_expenses_desc(&mut expenses);
        let mut settlements: Vec<Settlement> = g_st_refs.into_iter().cloned().collect();
        sort_settlements_desc(&mut settlements);

        Ok(GroupDetail {
            group,
            members,
            member_balances,
            total_spent_by_currency,
            converted_total_minor,
            display_currency,
            raw_debts,
            simplified_debts,
            active_debts,
            shown_debts,
            expenses,
            settlements,
        })
    }

    fn create_group(&mut self, req: CreateGroupRequest) -> Result<Group, CoreError> {
        let name = req.name.trim();
        if name.is_empty() {
            return Err(CoreError::InvalidInput(
                "Enter a name".to_string(),
            ));
        }
        let current_id = self.current_user_id()?;

        let mut members: Vec<String> = vec![current_id.clone()];
        let mut seen = BTreeSet::new();
        seen.insert(current_id.clone());
        for raw_mid in req.member_ids {
            let mid = raw_mid.trim();
            if mid.is_empty() {
                continue;
            }
            self.ensure_user_exists(mid)?;
            if seen.insert(mid.to_string()) {
                members.push(mid.to_string());
            }
        }

        let default_currency = match req.default_currency {
            Some(c) if !c.trim().is_empty() => validate_supported_currency(&c)?.code,
            _ => self.state.settings.default_currency.clone(),
        };
        let invite_code = self.generate_invite_code();
        let ts = now_rfc3339();
        let group = Group {
            id: format!("g_{}", Uuid::new_v4().simple()),
            name: name.to_string(),
            group_type: req.group_type,
            member_ids: members,
            simplify_debts: req.simplify_debts.unwrap_or(true),
            default_split_mode: req.default_split_mode.unwrap_or(SplitMode::Equal),
            default_currency,
            invite_link: format!("{INVITE_LINK_PREFIX}{invite_code}"),
            invite_code,
            is_archived: false,
            created_at: ts.clone(),
            updated_at: ts,
        };

        let prev = self.state.clone();
        self.state.groups.push(group.clone());
        self.state.activities.push(make_activity(
            ActivityType::GroupCreated,
            current_id,
            Some(group.id.clone()),
            None,
            None,
            format!("You created group \"{}\"", group.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, group)
    }

    fn update_group(&mut self, req: UpdateGroupRequest) -> Result<Group, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.id == req.id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{}' not found", req.id)))?;

        let mut candidate = self.state.groups[idx].clone();
        if let Some(name) = req.name {
            let trimmed = name.trim();
            if trimmed.is_empty() {
                return Err(CoreError::InvalidInput(
                    "Enter a name".to_string(),
                ));
            }
            candidate.name = trimmed.to_string();
        }
        if let Some(gt) = req.group_type {
            candidate.group_type = gt;
        }
        if let Some(simp) = req.simplify_debts {
            candidate.simplify_debts = simp;
        }
        if let Some(mode) = req.default_split_mode {
            candidate.default_split_mode = mode;
        }
        if let Some(cur) = req.default_currency {
            candidate.default_currency = validate_supported_currency(&cur)?.code;
        }
        candidate.updated_at = now_rfc3339();

        let prev = self.state.clone();
        self.state.groups[idx] = candidate.clone();
        self.state.activities.push(make_activity(
            ActivityType::GroupUpdated,
            current_id,
            Some(candidate.id.clone()),
            None,
            None,
            format!("You updated group \"{}\"", candidate.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, candidate)
    }

    fn archive_group(&mut self, req: ArchiveGroupRequest) -> Result<Group, CoreError> {
        let current_id = self.current_user_id()?;
        let prev = self.state.clone();
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.id == req.id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{}' not found", req.id)))?;

        self.state.groups[idx].is_archived = req.archived;
        self.state.groups[idx].updated_at = now_rfc3339();
        let updated = self.state.groups[idx].clone();
        let verb = if req.archived {
            "archived"
        } else {
            "unarchived"
        };
        self.state.activities.push(make_activity(
            ActivityType::GroupArchived,
            current_id,
            Some(updated.id.clone()),
            None,
            None,
            format!("You {verb} group \"{}\"", updated.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, updated)
    }

    fn delete_group(&mut self, group_id: &str) -> Result<DeleteAck, CoreError> {
        let current_id = self.current_user_id()?;
        let group_name = self.ensure_group_exists(group_id)?.name.clone();

        let g_exp: Vec<&Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(group_id))
            .collect();
        let g_st: Vec<&Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(group_id))
            .collect();
        let balances = compute_member_balances(&g_exp, &g_st, None);
        if balances.iter().any(|b| b.net_minor != 0) {
            return Err(CoreError::Conflict(format!(
                "People in {group_name} still owe each other. Settle up first, or archive the group instead."
            )));
        }

        let prev = self.state.clone();
        // Detach settled/historical records so there are zero dangling group_id references.
        for e in &mut self.state.expenses {
            if e.group_id.as_deref() == Some(group_id) {
                e.group_id = None;
            }
        }
        for s in &mut self.state.settlements {
            if s.group_id.as_deref() == Some(group_id) {
                s.group_id = None;
            }
        }
        for r in &mut self.state.recurring_rules {
            if r.group_id.as_deref() == Some(group_id) {
                r.group_id = None;
            }
        }
        self.state.groups.retain(|g| g.id != group_id);
        if let Some(at) = self.state.shared_groups.iter().position(|s| s.group_id == group_id) {
            let shared = self.state.shared_groups.remove(at);
            self.state.leaving.insert(shared.code);
        }
        self.state.activities.push(make_activity(
            ActivityType::GroupDeleted,
            current_id,
            None,
            None,
            None,
            format!("You deleted group \"{group_name}\""),
            None,
            None,
        ));
        self.persist_or_rollback(
            prev,
            DeleteAck {
                deleted: true,
                id: group_id.to_string(),
            },
        )
    }

    fn add_group_member(&mut self, req: GroupMemberRequest) -> Result<Group, CoreError> {
        let current_id = self.current_user_id()?;
        self.ensure_user_exists(&req.user_id)?;
        let member_name = self.user_name(&req.user_id);

        let prev = self.state.clone();
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.id == req.group_id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{}' not found", req.group_id)))?;

        if self.state.groups[idx].member_ids.contains(&req.user_id) {
            return Err(CoreError::Conflict(format!(
                "{member_name} is already in this group"
            )));
        }
        self.state.groups[idx].member_ids.push(req.user_id.clone());
        self.state.groups[idx].updated_at = now_rfc3339();
        let updated = self.state.groups[idx].clone();

        self.state.activities.push(make_activity(
            ActivityType::MemberAdded,
            current_id,
            Some(updated.id.clone()),
            None,
            None,
            format!("You added {member_name} to \"{}\"", updated.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, updated)
    }

    fn remove_group_member(&mut self, req: GroupMemberRequest) -> Result<Group, CoreError> {
        let current_id = self.current_user_id()?;
        if req.user_id == current_id {
            return Err(CoreError::Conflict(
                "cannot remove the current user from a group".to_string(),
            ));
        }
        let group = self.ensure_group_exists(&req.group_id)?;
        if !group.member_ids.contains(&req.user_id) {
            return Err(CoreError::NotFound(format!(
                "user '{}' is not a member of group '{}'",
                req.user_id, req.group_id
            )));
        }
        let group_name = group.name.clone();
        let member_name = self.user_name(&req.user_id);

        let g_exp: Vec<&Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(req.group_id.as_str()))
            .collect();
        let g_st: Vec<&Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(req.group_id.as_str()))
            .collect();
        let balances = compute_member_balances(&g_exp, &g_st, Some(&[req.user_id.clone()]));
        if balances
            .iter()
            .any(|b| b.user_id == req.user_id && b.net_minor != 0)
        {
            return Err(CoreError::Conflict(format!(
                "{member_name} is not settled up in {group_name} yet"
            )));
        }

        let in_active_recurring = self.state.recurring_rules.iter().any(|r| {
            r.active
                && r.group_id.as_deref() == Some(req.group_id.as_str())
                && (r.payers.iter().any(|p| p.user_id == req.user_id)
                    || split_input_involves(&r.split_input, &req.user_id))
        });
        if in_active_recurring {
            return Err(CoreError::Conflict(format!(
                "{member_name} is part of a recurring bill in {group_name}. Stop that bill first."
            )));
        }

        let prev = self.state.clone();
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.id == req.group_id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{}' not found", req.group_id)))?;
        self.state.groups[idx]
            .member_ids
            .retain(|m| m != &req.user_id);
        self.state.groups[idx].updated_at = now_rfc3339();
        let updated = self.state.groups[idx].clone();

        self.state.activities.push(make_activity(
            ActivityType::MemberRemoved,
            current_id,
            Some(updated.id.clone()),
            None,
            None,
            format!("You removed {member_name} from \"{}\"", updated.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, updated)
    }

    fn regenerate_invite_code(&mut self, group_id: &str) -> Result<Group, CoreError> {
        let current_id = self.current_user_id()?;
        let new_code = self.generate_invite_code();
        let prev = self.state.clone();
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.id == group_id)
            .ok_or_else(|| CoreError::NotFound(format!("group '{group_id}' not found")))?;
        self.state.groups[idx].invite_code = new_code.clone();
        self.state.groups[idx].invite_link = format!("{INVITE_LINK_PREFIX}{new_code}");
        self.state.groups[idx].updated_at = now_rfc3339();
        let updated = self.state.groups[idx].clone();

        self.state.activities.push(make_activity(
            ActivityType::GroupUpdated,
            current_id,
            Some(updated.id.clone()),
            None,
            None,
            format!("You regenerated invite link for \"{}\"", updated.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, updated)
    }

    fn join_group_by_invite(&mut self, invite_code: &str) -> Result<Group, CoreError> {
        let trimmed = invite_code.trim();
        let code = trimmed
            .strip_prefix(INVITE_LINK_PREFIX)
            .unwrap_or(trimmed)
            .to_ascii_uppercase();
        if code.is_empty() {
            return Err(CoreError::InvalidInput(
                "invite code cannot be blank".to_string(),
            ));
        }
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .groups
            .iter()
            .position(|g| g.invite_code.to_ascii_uppercase() == code)
            .ok_or_else(|| CoreError::NotFound(format!("no group found for invite code '{code}'")))?;

        if self.state.groups[idx].member_ids.contains(&current_id) {
            return Ok(self.state.groups[idx].clone());
        }

        let prev = self.state.clone();
        self.state.groups[idx].member_ids.push(current_id.clone());
        self.state.groups[idx].updated_at = now_rfc3339();
        let updated = self.state.groups[idx].clone();
        self.state.activities.push(make_activity(
            ActivityType::MemberAdded,
            current_id,
            Some(updated.id.clone()),
            None,
            None,
            format!("You joined group \"{}\"", updated.name),
            None,
            None,
        ));
        self.persist_or_rollback(prev, updated)
    }

    // ========================================================================
    // Expenses & Comments
    // ========================================================================

    fn preview_split(&self, req: PreviewSplitRequest) -> Result<SplitPreviewResponse, CoreError> {
        let info = validate_supported_currency(&req.currency)?;
        let payers = validate_and_normalize_payers(&req.payers, req.total_minor, &req.currency)?;
        let computed = compute_shares(req.total_minor, &req.split_input, &req.currency)?;
        Ok(SplitPreviewResponse {
            total_minor: req.total_minor,
            currency: info.code,
            split_mode: computed.split_mode,
            payers,
            shares: computed.shares,
            itemized_breakdown: computed.itemized_breakdown,
        })
    }

    fn add_expense(&mut self, req: CreateExpenseRequest) -> Result<Expense, CoreError> {
        let current_id = self.current_user_id()?;
        let group_id = self.normalize_group_id(req.group_id.as_deref())?;
        let description = req.description.trim();
        if description.is_empty() {
            return Err(CoreError::InvalidInput(
                "Say what this was for".to_string(),
            ));
        }
        let currency = validate_supported_currency(&req.currency)?.code;
        parse_date(&req.date)?;
        let payers = validate_and_normalize_payers(&req.payers, req.total_minor, &req.currency)?;
        let computed = compute_shares(req.total_minor, &req.split_input, &req.currency)?;

        let involved: Vec<String> = payers
            .iter()
            .map(|p| p.user_id.clone())
            .chain(computed.shares.iter().map(|s| s.user_id.clone()))
            .collect();
        self.ensure_users_in_scope(group_id.as_deref(), involved)?;

        let ts = now_rfc3339();
        let expense = Expense {
            id: format!("exp_{}", Uuid::new_v4().simple()),
            group_id,
            description: description.to_string(),
            total_minor: req.total_minor,
            currency,
            category: req.category,
            date: req.date.trim().to_string(),
            notes: req.notes.unwrap_or_default().trim().to_string(),
            receipt_uri: req
                .receipt_uri
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty()),
            payers,
            split_mode: computed.split_mode,
            shares: computed.shares,
            itemized: computed.itemized,
            comments: Vec::new(),
            recurring_rule_id: None,
            created_by: current_id.clone(),
            created_at: ts.clone(),
            updated_at: ts,
            is_deleted: false,
            deleted_at: None,
        };

        let impact = expense_user_net_impact(&expense, &current_id);
        let summary = format!(
            "You added \"{}\" ({})",
            expense.description,
            format_minor_amount(expense.total_minor, &expense.currency)
        );
        let prev = self.state.clone();
        self.state.expenses.push(expense.clone());
        self.state.activities.push(make_activity(
            ActivityType::ExpenseAdded,
            current_id,
            expense.group_id.clone(),
            Some(expense.id.clone()),
            None,
            summary,
            Some(expense.currency.clone()),
            Some(impact),
        ));
        self.persist_or_rollback(prev, expense)
    }

    fn update_expense(&mut self, req: UpdateExpenseRequest) -> Result<Expense, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .expenses
            .iter()
            .position(|e| e.id == req.id)
            .ok_or_else(|| CoreError::NotFound(format!("expense '{}' not found", req.id)))?;
        if self.state.expenses[idx].is_deleted {
            return Err(CoreError::Conflict(
                "restore a deleted expense before editing it".to_string(),
            ));
        }

        let group_id = self.normalize_group_id(req.group_id.as_deref())?;
        let description = req.description.trim();
        if description.is_empty() {
            return Err(CoreError::InvalidInput(
                "Say what this was for".to_string(),
            ));
        }
        let currency = validate_supported_currency(&req.currency)?.code;
        parse_date(&req.date)?;
        let payers = validate_and_normalize_payers(&req.payers, req.total_minor, &req.currency)?;
        let computed = compute_shares(req.total_minor, &req.split_input, &req.currency)?;

        let involved: Vec<String> = payers
            .iter()
            .map(|p| p.user_id.clone())
            .chain(computed.shares.iter().map(|s| s.user_id.clone()))
            .collect();
        self.ensure_users_in_scope(group_id.as_deref(), involved)?;

        let prev = self.state.clone();
        let is_shared = |id: &Option<String>| {
            self.state.shared_groups.iter().any(|s| s.group_id == id.as_deref().unwrap_or(share::PERSONAL))
        };
        let old_group = self.state.expenses[idx].group_id.clone();
        if old_group != group_id && (is_shared(&old_group) || is_shared(&group_id)) {
            // The others in the old group have to see it go, and those in the new one do not know its id.
            let mut gone = self.state.expenses[idx].clone();
            gone.is_deleted = true;
            gone.updated_at = now_rfc3339();
            gone.deleted_at = Some(gone.updated_at.clone());
            self.state.expenses.push(gone);
            self.state.expenses[idx].id = format!("exp_{}", Uuid::new_v4().simple());
        }
        let target = &mut self.state.expenses[idx];
        target.group_id = group_id;
        target.description = description.to_string();
        target.total_minor = req.total_minor;
        target.currency = currency;
        target.category = req.category;
        target.date = req.date.trim().to_string();
        target.notes = req.notes.unwrap_or_default().trim().to_string();
        target.receipt_uri = req
            .receipt_uri
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());
        target.payers = payers;
        target.split_mode = computed.split_mode;
        target.shares = computed.shares;
        target.itemized = computed.itemized;
        target.updated_at = now_rfc3339();
        let updated = target.clone();

        let impact = expense_user_net_impact(&updated, &current_id);
        let summary = format!(
            "You updated \"{}\" ({})",
            updated.description,
            format_minor_amount(updated.total_minor, &updated.currency)
        );
        self.state.activities.push(make_activity(
            ActivityType::ExpenseUpdated,
            current_id,
            updated.group_id.clone(),
            Some(updated.id.clone()),
            None,
            summary,
            Some(updated.currency.clone()),
            Some(impact),
        ));
        self.persist_or_rollback(prev, updated)
    }

    fn get_expense(&self, id: &str) -> Result<&Expense, CoreError> {
        self.state
            .expenses
            .iter()
            .find(|e| e.id == id)
            .ok_or_else(|| CoreError::NotFound(format!("expense '{id}' not found")))
    }

    fn delete_expense(&mut self, id: &str) -> Result<Expense, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .expenses
            .iter()
            .position(|e| e.id == id)
            .ok_or_else(|| CoreError::NotFound(format!("expense '{id}' not found")))?;
        if self.state.expenses[idx].is_deleted {
            return Ok(self.state.expenses[idx].clone());
        }

        let prev = self.state.clone();
        let ts = now_rfc3339();
        self.state.expenses[idx].is_deleted = true;
        self.state.expenses[idx].deleted_at = Some(ts.clone());
        self.state.expenses[idx].updated_at = ts;
        let deleted = self.state.expenses[idx].clone();

        let reversed_impact = -expense_user_net_impact(&deleted, &current_id);
        let summary = format!(
            "You deleted \"{}\" ({})",
            deleted.description,
            format_minor_amount(deleted.total_minor, &deleted.currency)
        );
        self.state.activities.push(make_activity(
            ActivityType::ExpenseDeleted,
            current_id,
            deleted.group_id.clone(),
            Some(deleted.id.clone()),
            None,
            summary,
            Some(deleted.currency.clone()),
            Some(reversed_impact),
        ));
        self.persist_or_rollback(prev, deleted)
    }

    fn restore_expense(&mut self, id: &str) -> Result<Expense, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .expenses
            .iter()
            .position(|e| e.id == id)
            .ok_or_else(|| CoreError::NotFound(format!("expense '{id}' not found")))?;
        if !self.state.expenses[idx].is_deleted {
            return Ok(self.state.expenses[idx].clone());
        }

        let prev = self.state.clone();
        self.state.expenses[idx].is_deleted = false;
        self.state.expenses[idx].deleted_at = None;
        self.state.expenses[idx].updated_at = now_rfc3339();
        let restored = self.state.expenses[idx].clone();

        let impact = expense_user_net_impact(&restored, &current_id);
        let summary = format!(
            "You restored \"{}\" ({})",
            restored.description,
            format_minor_amount(restored.total_minor, &restored.currency)
        );
        self.state.activities.push(make_activity(
            ActivityType::ExpenseRestored,
            current_id,
            restored.group_id.clone(),
            Some(restored.id.clone()),
            None,
            summary,
            Some(restored.currency.clone()),
            Some(impact),
        ));
        self.persist_or_rollback(prev, restored)
    }

    fn search_expenses(&self, req: &SearchExpensesRequest) -> Result<Vec<Expense>, CoreError> {
        let start = match req.start_date.as_deref() {
            Some(s) if !s.trim().is_empty() => Some(parse_date(s)?),
            _ => None,
        };
        let end = match req.end_date.as_deref() {
            Some(s) if !s.trim().is_empty() => Some(parse_date(s)?),
            _ => None,
        };
        let cur_filter = req
            .currency
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|s| s.to_ascii_uppercase());
        let gid_filter = req
            .group_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        let fid_filter = req
            .friend_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        let q_lower = req
            .query
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|s| s.to_lowercase());

        let user_names: BTreeMap<&str, String> = self
            .state
            .users
            .iter()
            .map(|u| (u.id.as_str(), u.name.to_lowercase()))
            .collect();

        let mut results: Vec<Expense> = self
            .state
            .expenses
            .iter()
            .filter(|e| {
                if !req.include_deleted && e.is_deleted {
                    return false;
                }
                if let Some(gid) = gid_filter {
                    if e.group_id.as_deref() != Some(gid) {
                        return false;
                    }
                }
                if let Some(fid) = fid_filter {
                    if !expense_involves(e, fid) {
                        return false;
                    }
                }
                if let Some(cat) = req.category {
                    if e.category != cat {
                        return false;
                    }
                }
                if let Some(ref cur) = cur_filter {
                    if e.currency != *cur {
                        return false;
                    }
                }
                if let Some(min_a) = req.min_amount_minor {
                    if e.total_minor < min_a {
                        return false;
                    }
                }
                if let Some(max_a) = req.max_amount_minor {
                    if e.total_minor > max_a {
                        return false;
                    }
                }
                if let Ok(d) = parse_date(&e.date) {
                    if let Some(s) = start {
                        if d < s {
                            return false;
                        }
                    }
                    if let Some(en) = end {
                        if d > en {
                            return false;
                        }
                    }
                }
                if let Some(ref q) = q_lower {
                    let hit_desc = e.description.to_lowercase().contains(q);
                    let hit_notes = e.notes.to_lowercase().contains(q);
                    let hit_cat = e.category.as_str().contains(q);
                    let hit_people = e
                        .payers
                        .iter()
                        .map(|p| p.user_id.as_str())
                        .chain(e.shares.iter().map(|s| s.user_id.as_str()))
                        .any(|uid| {
                            user_names
                                .get(uid)
                                .map(|n| n.contains(q))
                                .unwrap_or(false)
                        });
                    if !(hit_desc || hit_notes || hit_cat || hit_people) {
                        return false;
                    }
                }
                true
            })
            .cloned()
            .collect();

        sort_expenses_desc(&mut results);
        Ok(results)
    }

    fn add_comment(&mut self, req: AddCommentRequest) -> Result<ExpenseComment, CoreError> {
        let body = req.body.trim();
        if body.is_empty() {
            return Err(CoreError::InvalidInput(
                "Write a comment first".to_string(),
            ));
        }
        let current_id = self.current_user_id()?;
        let author_id = req
            .author_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or(current_id.as_str())
            .to_string();
        self.ensure_user_exists(&author_id)?;

        let idx = self
            .state
            .expenses
            .iter()
            .position(|e| e.id == req.expense_id)
            .ok_or_else(|| {
                CoreError::NotFound(format!("expense '{}' not found", req.expense_id))
            })?;

        let prev = self.state.clone();
        let ts = now_rfc3339();
        let comment = ExpenseComment {
            id: format!("cmt_{}", Uuid::new_v4().simple()),
            author_id: author_id.clone(),
            body: body.to_string(),
            created_at: ts.clone(),
        };
        let exp_desc = self.state.expenses[idx].description.clone();
        let exp_group = self.state.expenses[idx].group_id.clone();
        let exp_id = self.state.expenses[idx].id.clone();
        self.state.expenses[idx].comments.push(comment.clone());
        self.state.expenses[idx].updated_at = ts;

        let author_name = self.user_name(&author_id);
        self.state.activities.push(make_activity(
            ActivityType::CommentAdded,
            author_id,
            exp_group,
            Some(exp_id),
            None,
            format!("{author_name} commented on \"{exp_desc}\""),
            None,
            None,
        ));
        self.persist_or_rollback(prev, comment)
    }

    fn delete_comment(&mut self, req: DeleteCommentRequest) -> Result<DeleteCommentAck, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .expenses
            .iter()
            .position(|e| e.id == req.expense_id)
            .ok_or_else(|| {
                CoreError::NotFound(format!("expense '{}' not found", req.expense_id))
            })?;
        let exists = self.state.expenses[idx]
            .comments
            .iter()
            .any(|c| c.id == req.comment_id);
        if !exists {
            return Err(CoreError::NotFound(format!(
                "comment '{}' not found on expense '{}'",
                req.comment_id, req.expense_id
            )));
        }

        let prev = self.state.clone();
        let exp_desc = self.state.expenses[idx].description.clone();
        let exp_group = self.state.expenses[idx].group_id.clone();
        let exp_id = self.state.expenses[idx].id.clone();
        self.state.expenses[idx]
            .comments
            .retain(|c| c.id != req.comment_id);
        self.state.expenses[idx].updated_at = now_rfc3339();

        self.state.activities.push(make_activity(
            ActivityType::CommentDeleted,
            current_id,
            exp_group,
            Some(exp_id.clone()),
            None,
            format!("You deleted a comment on \"{exp_desc}\""),
            None,
            None,
        ));
        self.persist_or_rollback(
            prev,
            DeleteCommentAck {
                deleted: true,
                expense_id: exp_id,
                comment_id: req.comment_id,
            },
        )
    }

    // ========================================================================
    // Recurring Expenses
    // ========================================================================

    fn list_recurring(&self) -> Vec<RecurringRule> {
        let mut rules = self.state.recurring_rules.clone();
        rules.sort_by(|a, b| a.next_due_date.cmp(&b.next_due_date));
        rules
    }

    fn create_recurring(&mut self, req: CreateRecurringRequest) -> Result<RecurringRule, CoreError> {
        let current_id = self.current_user_id()?;
        let group_id = self.normalize_group_id(req.group_id.as_deref())?;
        let description = req.description.trim();
        if description.is_empty() {
            return Err(CoreError::InvalidInput(
                "Say what this is for".to_string(),
            ));
        }
        let currency = validate_supported_currency(&req.currency)?.code;
        let start = parse_date(&req.start_date)?;
        let end_date = match req.end_date {
            Some(ref raw) if !raw.trim().is_empty() => {
                let end = parse_date(raw)?;
                if end < start {
                    return Err(CoreError::InvalidInput(
                        "The last date cannot be before the first one".to_string(),
                    ));
                }
                Some(format_date(end))
            }
            _ => None,
        };
        let payers = validate_and_normalize_payers(&req.payers, req.total_minor, &req.currency)?;
        let computed = compute_shares(req.total_minor, &req.split_input, &req.currency)?;
        let involved: Vec<String> = payers
            .iter()
            .map(|p| p.user_id.clone())
            .chain(computed.shares.iter().map(|s| s.user_id.clone()))
            .collect();
        self.ensure_users_in_scope(group_id.as_deref(), involved)?;

        let ts = now_rfc3339();
        let start_str = format_date(start);
        let rule = RecurringRule {
            id: format!("rec_{}", Uuid::new_v4().simple()),
            group_id,
            description: description.to_string(),
            total_minor: req.total_minor,
            currency,
            category: req.category,
            notes: req.notes.unwrap_or_default().trim().to_string(),
            payers,
            split_input: req.split_input,
            frequency: req.frequency,
            start_date: start_str.clone(),
            anchor_day: start.day(),
            next_due_date: start_str,
            end_date,
            active: true,
            last_generated_date: None,
            created_by: current_id.clone(),
            created_at: ts.clone(),
            updated_at: ts,
        };

        let prev = self.state.clone();
        self.state.recurring_rules.push(rule.clone());
        self.state.activities.push(make_activity(
            ActivityType::RecurringCreated,
            current_id,
            rule.group_id.clone(),
            None,
            None,
            format!(
                "You scheduled recurring \"{}\" ({})",
                rule.description,
                format_minor_amount(rule.total_minor, &rule.currency)
            ),
            Some(rule.currency.clone()),
            None,
        ));
        self.persist_or_rollback(prev, rule)
    }

    fn update_recurring(&mut self, req: UpdateRecurringRequest) -> Result<RecurringRule, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .recurring_rules
            .iter()
            .position(|r| r.id == req.id)
            .ok_or_else(|| CoreError::NotFound(format!("recurring rule '{}' not found", req.id)))?;

        let prev = self.state.clone();
        let mut candidate = self.state.recurring_rules[idx].clone();

        if let Some(desc) = req.description {
            let trimmed = desc.trim();
            if trimmed.is_empty() {
                return Err(CoreError::InvalidInput(
                    "Say what this is for".to_string(),
                ));
            }
            candidate.description = trimmed.to_string();
        }
        if let Some(total) = req.total_minor {
            candidate.total_minor = total;
        }
        if let Some(cur) = req.currency {
            candidate.currency = validate_supported_currency(&cur)?.code;
        }
        if let Some(cat) = req.category {
            candidate.category = cat;
        }
        if let Some(notes) = req.notes {
            candidate.notes = notes.trim().to_string();
        }
        if let Some(payers) = req.payers {
            candidate.payers = payers;
        }
        if let Some(split_input) = req.split_input {
            candidate.split_input = split_input;
        }
        if let Some(freq) = req.frequency {
            candidate.frequency = freq;
        }
        if let Some(next_due) = req.next_due_date {
            let parsed = parse_date(&next_due)?;
            candidate.next_due_date = format_date(parsed);
            candidate.anchor_day = parsed.day();
        }
        if let Some(end_raw) = req.end_date {
            if end_raw.trim().is_empty() {
                candidate.end_date = None;
            } else {
                let end = parse_date(&end_raw)?;
                candidate.end_date = Some(format_date(end));
            }
        }
        if let Some(active) = req.active {
            candidate.active = active;
        }

        // Re-validate payers and split against effective total_minor.
        candidate.payers =
            validate_and_normalize_payers(&candidate.payers, candidate.total_minor, &candidate.currency)?;
        let computed = compute_shares(candidate.total_minor, &candidate.split_input, &candidate.currency)?;
        let involved: Vec<String> = candidate
            .payers
            .iter()
            .map(|p| p.user_id.clone())
            .chain(computed.shares.iter().map(|s| s.user_id.clone()))
            .collect();
        self.ensure_users_in_scope(candidate.group_id.as_deref(), involved)?;

        candidate.updated_at = now_rfc3339();
        self.state.recurring_rules[idx] = candidate.clone();
        self.state.activities.push(make_activity(
            ActivityType::RecurringUpdated,
            current_id,
            candidate.group_id.clone(),
            None,
            None,
            format!("You updated recurring \"{}\"", candidate.description),
            Some(candidate.currency.clone()),
            None,
        ));
        self.persist_or_rollback(prev, candidate)
    }

    fn delete_recurring(&mut self, id: &str) -> Result<DeleteAck, CoreError> {
        let current_id = self.current_user_id()?;
        let desc = self
            .state
            .recurring_rules
            .iter()
            .find(|r| r.id == id)
            .map(|r| r.description.clone())
            .ok_or_else(|| CoreError::NotFound(format!("recurring rule '{id}' not found")))?;

        let prev = self.state.clone();
        self.state.recurring_rules.retain(|r| r.id != id);
        self.state.activities.push(make_activity(
            ActivityType::RecurringDeleted,
            current_id,
            None,
            None,
            None,
            format!("You deleted recurring \"{desc}\""),
            None,
            None,
        ));
        self.persist_or_rollback(
            prev,
            DeleteAck {
                deleted: true,
                id: id.to_string(),
            },
        )
    }

    fn generate_due_recurring(
        &mut self,
        today_date: &str,
    ) -> Result<GenerateRecurringResponse, CoreError> {
        let today_norm = format_date(parse_date(today_date)?);
        let current_id = self.current_user_id()?;
        let prev = self.state.clone();

        let mut generated_expenses = Vec::new();
        let mut updated_rules = Vec::new();
        let ts = now_rfc3339();

        for idx in 0..self.state.recurring_rules.len() {
            if !self.state.recurring_rules[idx].active {
                continue;
            }
            let rule_snapshot = self.state.recurring_rules[idx].clone();
            let (due_dates, next_due, exhausted) = collect_due_dates(
                &rule_snapshot.next_due_date,
                &today_norm,
                rule_snapshot.end_date.as_deref(),
                rule_snapshot.frequency,
                rule_snapshot.anchor_day,
                MAX_RECURRING_BATCH,
            )?;

            if due_dates.is_empty() && !exhausted {
                continue;
            }

            let norm_payers =
                validate_and_normalize_payers(&rule_snapshot.payers, rule_snapshot.total_minor, &rule_snapshot.currency)?;
            let computed = compute_shares(rule_snapshot.total_minor, &rule_snapshot.split_input, &rule_snapshot.currency)?;

            let mut last_gen = rule_snapshot.last_generated_date.clone();
            for date_str in due_dates {
                // The same bill can come due on two of your devices, and has to be one expense all the same.
                let id = format!("exp_{}_{date_str}", rule_snapshot.id.trim_start_matches("rec_"));
                if self.state.expenses.iter().any(|e| e.id == id) {
                    last_gen = Some(date_str);
                    continue;
                }
                let exp = Expense {
                    id,
                    group_id: rule_snapshot.group_id.clone(),
                    description: rule_snapshot.description.clone(),
                    total_minor: rule_snapshot.total_minor,
                    currency: rule_snapshot.currency.clone(),
                    category: rule_snapshot.category,
                    date: date_str.clone(),
                    notes: rule_snapshot.notes.clone(),
                    receipt_uri: None,
                    payers: norm_payers.clone(),
                    split_mode: computed.split_mode,
                    shares: computed.shares.clone(),
                    itemized: computed.itemized.clone(),
                    comments: Vec::new(),
                    recurring_rule_id: Some(rule_snapshot.id.clone()),
                    created_by: rule_snapshot.created_by.clone(),
                    created_at: ts.clone(),
                    updated_at: ts.clone(),
                    is_deleted: false,
                    deleted_at: None,
                };
                let impact = expense_user_net_impact(&exp, &current_id);
                self.state.activities.push(make_activity(
                    ActivityType::RecurringGenerated,
                    current_id.clone(),
                    exp.group_id.clone(),
                    Some(exp.id.clone()),
                    None,
                    format!(
                        "\"{}\" came due ({})",
                        exp.description,
                        format_minor_amount(exp.total_minor, &exp.currency)
                    ),
                    Some(exp.currency.clone()),
                    Some(impact),
                ));
                self.state.expenses.push(exp.clone());
                generated_expenses.push(exp);
                last_gen = Some(date_str);
            }

            let rule_mut = &mut self.state.recurring_rules[idx];
            rule_mut.next_due_date = next_due;
            rule_mut.last_generated_date = last_gen;
            if exhausted {
                rule_mut.active = false;
            }
            rule_mut.updated_at = ts.clone();
            updated_rules.push(rule_mut.clone());
        }

        if generated_expenses.is_empty() && updated_rules.is_empty() {
            return Ok(GenerateRecurringResponse {
                generated_expenses,
                updated_rules,
            });
        }

        self.persist_or_rollback(
            prev,
            GenerateRecurringResponse {
                generated_expenses,
                updated_rules,
            },
        )
    }

    // ========================================================================
    // Balances, Simplified Debts & Settlements
    // ========================================================================

    fn build_balances_summary(&self) -> Result<BalancesSummary, CoreError> {
        let display_currency = self.state.settings.default_currency.clone();
        let friend_balances = self.list_friends()?;
        let group_balances = self.list_groups(false)?;

        let mut total_owed_to_you: i64 = 0;
        let mut total_you_owe: i64 = 0;
        let mut by_cur_map: BTreeMap<String, i128> = BTreeMap::new();

        for fb in &friend_balances {
            if fb.converted_net_minor > 0 {
                total_owed_to_you = total_owed_to_you.saturating_add(fb.converted_net_minor);
            } else if fb.converted_net_minor < 0 {
                total_you_owe = total_you_owe.saturating_add(fb.converted_net_minor.saturating_abs());
            }
            for ca in &fb.balances_by_currency {
                *by_cur_map.entry(ca.currency.clone()).or_insert(0) += ca.amount_minor as i128;
            }
        }

        let by_currency = map_to_currency_amounts(&by_cur_map);
        let active_exp: Vec<&Expense> = self.state.expenses.iter().filter(|e| !e.is_deleted).collect();
        let active_st: Vec<&Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| !s.is_deleted)
            .collect();
        let simplified_suggestions =
            compute_simplified_debts_for_scope(&active_exp, &active_st, None)?;

        Ok(BalancesSummary {
            display_currency,
            total_you_are_owed_minor: total_owed_to_you,
            total_you_owe_minor: total_you_owe,
            net_converted_minor: total_owed_to_you.saturating_sub(total_you_owe),
            by_currency,
            friend_balances,
            group_balances,
            simplified_suggestions,
        })
    }

    fn get_simplified_debts(
        &self,
        req: &SimplifiedDebtsRequest,
    ) -> Result<Vec<DebtEdge>, CoreError> {
        let gid = req
            .group_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());

        let (expenses, settlements, should_simplify) = match gid {
            Some(g_id) => {
                let g = self.ensure_group_exists(g_id)?;
                let exps: Vec<&Expense> = self
                    .state
                    .expenses
                    .iter()
                    .filter(|e| !e.is_deleted && e.group_id.as_deref() == Some(g_id))
                    .collect();
                let sts: Vec<&Settlement> = self
                    .state
                    .settlements
                    .iter()
                    .filter(|s| !s.is_deleted && s.group_id.as_deref() == Some(g_id))
                    .collect();
                (exps, sts, req.force_simplify.unwrap_or(g.simplify_debts))
            }
            None => {
                let exps: Vec<&Expense> =
                    self.state.expenses.iter().filter(|e| !e.is_deleted).collect();
                let sts: Vec<&Settlement> = self
                    .state
                    .settlements
                    .iter()
                    .filter(|s| !s.is_deleted)
                    .collect();
                (exps, sts, req.force_simplify.unwrap_or(true))
            }
        };

        if should_simplify {
            compute_simplified_debts_for_scope(&expenses, &settlements, gid)
        } else {
            compute_raw_pairwise_debts(&expenses, &settlements, gid)
        }
    }

    fn record_settlement(&mut self, req: CreateSettlementRequest) -> Result<Settlement, CoreError> {
        let current_id = self.current_user_id()?;
        let group_id = self.normalize_group_id(req.group_id.as_deref())?;
        if req.from_user_id == req.to_user_id {
            return Err(CoreError::InvalidInput(
                "Choose two different people".to_string(),
            ));
        }
        if req.amount_minor <= 0 {
            return Err(CoreError::InvalidInput(
                "Enter an amount above 0".to_string(),
            ));
        }
        let currency = validate_supported_currency(&req.currency)?.code;
        parse_date(&req.date)?;
        self.ensure_users_in_scope(
            group_id.as_deref(),
            [req.from_user_id.clone(), req.to_user_id.clone()],
        )?;

        let ts = now_rfc3339();
        let settlement = Settlement {
            id: format!("st_{}", Uuid::new_v4().simple()),
            group_id,
            from_user_id: req.from_user_id,
            to_user_id: req.to_user_id,
            amount_minor: req.amount_minor,
            currency,
            payment_method: req.payment_method,
            date: req.date.trim().to_string(),
            note: req.note.unwrap_or_default().trim().to_string(),
            created_at: ts.clone(),
            updated_at: ts,
            is_deleted: false,
            deleted_at: None,
        };

        let from_name = self.user_name(&settlement.from_user_id);
        let to_name = self.user_name(&settlement.to_user_id);
        let impact = settlement_user_net_impact(&settlement, &current_id);
        let prev = self.state.clone();
        self.state.settlements.push(settlement.clone());
        self.state.activities.push(make_activity(
            ActivityType::SettlementAdded,
            current_id,
            settlement.group_id.clone(),
            None,
            Some(settlement.id.clone()),
            format!(
                "{from_name} paid {to_name} {} ({})",
                format_minor_amount(settlement.amount_minor, &settlement.currency),
                settlement.payment_method.label()
            ),
            Some(settlement.currency.clone()),
            Some(impact),
        ));
        self.persist_or_rollback(prev, settlement)
    }

    /// Settles everything between you and a friend, recording each payment in the group the
    /// debt belongs to so that group balances clear too.
    fn settle_friend(&mut self, req: SettleFriendRequest) -> Result<Vec<Settlement>, CoreError> {
        let current_id = self.current_user_id()?;
        self.ensure_user_exists(&req.friend_id)?;
        if req.friend_id == current_id {
            return Err(CoreError::InvalidInput("Choose a friend to settle with".to_string()));
        }
        let date = format_date(parse_date(&req.date)?);
        let note = req.note.unwrap_or_default().trim().to_string();
        let friend_name = self.user_name(&req.friend_id);
        let my_name = self.user_name(&current_id);

        let prev = self.state.clone();
        let mut recorded = Vec::new();
        // In a group that simplifies debts, clearing one payment can re-pair the rest, so repeat
        // until nothing is left between the two. Every pass shrinks the total, so this ends.
        loop {
            let edges = match self.debts_with(&current_id, &req.friend_id) {
                Ok(edges) => edges,
                Err(err) => {
                    self.state = prev;
                    return Err(err);
                }
            };
            if edges.is_empty() {
                break;
            }
            for edge in edges {
                let ts = now_rfc3339();
                let settlement = Settlement {
                    id: format!("st_{}", Uuid::new_v4().simple()),
                    group_id: edge.group_id,
                    from_user_id: edge.from_user_id,
                    to_user_id: edge.to_user_id,
                    amount_minor: edge.amount_minor,
                    currency: edge.currency,
                    payment_method: req.payment_method,
                    date: date.clone(),
                    note: note.clone(),
                    created_at: ts.clone(),
                    updated_at: ts,
                    is_deleted: false,
                    deleted_at: None,
                };
                let (from, to) = if settlement.from_user_id == current_id {
                    (&my_name, &friend_name)
                } else {
                    (&friend_name, &my_name)
                };
                self.state.activities.push(make_activity(
                    ActivityType::SettlementAdded,
                    current_id.clone(),
                    settlement.group_id.clone(),
                    None,
                    Some(settlement.id.clone()),
                    format!(
                        "{from} paid {to} {} ({})",
                        format_minor_amount(settlement.amount_minor, &settlement.currency),
                        settlement.payment_method.label()
                    ),
                    Some(settlement.currency.clone()),
                    Some(settlement_user_net_impact(&settlement, &current_id)),
                ));
                self.state.settlements.push(settlement.clone());
                recorded.push(settlement);
            }
        }
        if recorded.is_empty() {
            return Err(CoreError::InvalidInput(format!(
                "You and {friend_name} are already settled up"
            )));
        }
        self.persist_or_rollback(prev, recorded)
    }

    /// Open debts between two people, one per currency for each group plus the non-group ledger.
    fn debts_with(&self, a: &str, b: &str) -> Result<Vec<DebtEdge>, CoreError> {
        let scopes = std::iter::once(None).chain(self.state.groups.iter().map(Some));
        let mut found = Vec::new();
        for group in scopes {
            let gid = group.map(|g| g.id.as_str());
            let expenses: Vec<&Expense> = self
                .state
                .expenses
                .iter()
                .filter(|e| !e.is_deleted && e.group_id.as_deref() == gid)
                .collect();
            let settlements: Vec<&Settlement> = self
                .state
                .settlements
                .iter()
                .filter(|s| !s.is_deleted && s.group_id.as_deref() == gid)
                .collect();
            let edges = if group.is_some_and(|g| g.simplify_debts) {
                compute_simplified_debts_for_scope(&expenses, &settlements, gid)?
            } else {
                compute_raw_pairwise_debts(&expenses, &settlements, gid)?
            };
            found.extend(edges.into_iter().filter(|e| {
                (e.from_user_id == a && e.to_user_id == b)
                    || (e.from_user_id == b && e.to_user_id == a)
            }));
        }
        Ok(found)
    }

    // ========================================================================
    // Budgets
    // ========================================================================

    /// Creates the budget for a category, or replaces the one it already has.
    fn set_budget(&mut self, req: SetBudgetRequest) -> Result<Budget, CoreError> {
        if req.amount_minor <= 0 {
            return Err(CoreError::InvalidInput("Enter an amount above 0".to_string()));
        }
        let currency = validate_supported_currency(&req.currency)?.code;
        let ts = now_rfc3339();
        let prev = self.state.clone();
        let existing = self.state.budgets.iter().position(|b| b.category == req.category);
        let budget = match existing {
            Some(idx) => {
                let budget = &mut self.state.budgets[idx];
                budget.amount_minor = req.amount_minor;
                budget.currency = currency;
                budget.updated_at = ts;
                budget.clone()
            }
            None => {
                let budget = Budget {
                    id: format!("bud_{}", Uuid::new_v4().simple()),
                    category: req.category,
                    amount_minor: req.amount_minor,
                    currency,
                    created_at: ts.clone(),
                    updated_at: ts,
                };
                self.state.budgets.push(budget.clone());
                budget
            }
        };
        self.persist_or_rollback(prev, budget)
    }

    fn delete_budget(&mut self, id: &str) -> Result<DeleteAck, CoreError> {
        let idx = self
            .state
            .budgets
            .iter()
            .position(|b| b.id == id)
            .ok_or_else(|| CoreError::NotFound(format!("budget '{id}' not found")))?;
        let prev = self.state.clone();
        self.state.budgets.remove(idx);
        self.persist_or_rollback(prev, DeleteAck { deleted: true, id: id.to_string() })
    }

    fn update_settlement(&mut self, req: UpdateSettlementRequest) -> Result<Settlement, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .settlements
            .iter()
            .position(|s| s.id == req.id)
            .ok_or_else(|| CoreError::NotFound(format!("settlement '{}' not found", req.id)))?;
        if self.state.settlements[idx].is_deleted {
            return Err(CoreError::Conflict(
                "cannot edit a deleted settlement".to_string(),
            ));
        }

        let mut candidate = self.state.settlements[idx].clone();
        if let Some(raw_gid) = req.group_id {
            candidate.group_id = self.normalize_group_id(Some(&raw_gid))?;
        }
        if let Some(from) = req.from_user_id {
            candidate.from_user_id = from;
        }
        if let Some(to) = req.to_user_id {
            candidate.to_user_id = to;
        }
        if candidate.from_user_id == candidate.to_user_id {
            return Err(CoreError::InvalidInput(
                "Choose two different people".to_string(),
            ));
        }
        if let Some(amt) = req.amount_minor {
            if amt <= 0 {
                return Err(CoreError::InvalidInput(
                    "Enter an amount above 0".to_string(),
                ));
            }
            candidate.amount_minor = amt;
        }
        if let Some(cur) = req.currency {
            candidate.currency = validate_supported_currency(&cur)?.code;
        }
        if let Some(method) = req.payment_method {
            candidate.payment_method = method;
        }
        if let Some(date) = req.date {
            candidate.date = format_date(parse_date(&date)?);
        }
        if let Some(note) = req.note {
            candidate.note = note.trim().to_string();
        }
        self.ensure_users_in_scope(
            candidate.group_id.as_deref(),
            [candidate.from_user_id.clone(), candidate.to_user_id.clone()],
        )?;
        candidate.updated_at = now_rfc3339();

        let from_name = self.user_name(&candidate.from_user_id);
        let to_name = self.user_name(&candidate.to_user_id);
        let impact = settlement_user_net_impact(&candidate, &current_id);
        let prev = self.state.clone();
        self.state.settlements[idx] = candidate.clone();
        self.state.activities.push(make_activity(
            ActivityType::SettlementUpdated,
            current_id,
            candidate.group_id.clone(),
            None,
            Some(candidate.id.clone()),
            format!(
                "Updated settlement: {from_name} paid {to_name} {}",
                format_minor_amount(candidate.amount_minor, &candidate.currency)
            ),
            Some(candidate.currency.clone()),
            Some(impact),
        ));
        self.persist_or_rollback(prev, candidate)
    }

    fn delete_settlement(&mut self, id: &str) -> Result<DeleteAck, CoreError> {
        let current_id = self.current_user_id()?;
        let idx = self
            .state
            .settlements
            .iter()
            .position(|s| s.id == id)
            .ok_or_else(|| CoreError::NotFound(format!("settlement '{id}' not found")))?;
        if self.state.settlements[idx].is_deleted {
            return Ok(DeleteAck {
                deleted: true,
                id: id.to_string(),
            });
        }

        let prev = self.state.clone();
        let ts = now_rfc3339();
        self.state.settlements[idx].is_deleted = true;
        self.state.settlements[idx].deleted_at = Some(ts.clone());
        self.state.settlements[idx].updated_at = ts;
        let deleted = self.state.settlements[idx].clone();

        let reversed_impact = -settlement_user_net_impact(&deleted, &current_id);
        let from_name = self.user_name(&deleted.from_user_id);
        let to_name = self.user_name(&deleted.to_user_id);
        self.state.activities.push(make_activity(
            ActivityType::SettlementDeleted,
            current_id,
            deleted.group_id.clone(),
            None,
            Some(deleted.id.clone()),
            format!(
                "Deleted settlement: {from_name} paid {to_name} {}",
                format_minor_amount(deleted.amount_minor, &deleted.currency)
            ),
            Some(deleted.currency.clone()),
            Some(reversed_impact),
        ));
        self.persist_or_rollback(
            prev,
            DeleteAck {
                deleted: true,
                id: id.to_string(),
            },
        )
    }

    fn list_settlements(&self, req: &ListSettlementsRequest) -> Vec<Settlement> {
        let gid = req
            .group_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        let fid = req
            .friend_id
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());

        let mut list: Vec<Settlement> = self
            .state
            .settlements
            .iter()
            .filter(|s| {
                if !req.include_deleted && s.is_deleted {
                    return false;
                }
                if let Some(g) = gid {
                    if s.group_id.as_deref() != Some(g) {
                        return false;
                    }
                }
                if let Some(f) = fid {
                    if s.from_user_id != f && s.to_user_id != f {
                        return false;
                    }
                }
                true
            })
            .cloned()
            .collect();
        sort_settlements_desc(&mut list);
        list
    }

    // ========================================================================
    // Backup Import
    // ========================================================================

    fn import_backup_json(&mut self, json_content: &str) -> Result<BootstrapData, CoreError> {
        let mut imported = parse_and_validate_backup(json_content)
            .map_err(|_| CoreError::Import("This is not a Splitwiser backup, or the file is damaged".to_string()))?;
        let actor_id = imported
            .users
            .iter()
            .find(|u| u.is_current_user)
            .map(|u| u.id.clone())
            .unwrap_or_else(|| CURRENT_USER_ID.to_string());
        imported.activities.push(make_activity(
            ActivityType::DataImported,
            actor_id,
            None,
            None,
            None,
            format!(
                "Imported backup ({} groups, {} expenses, {} settlements)",
                imported.groups.len(),
                imported.expenses.len(),
                imported.settlements.len()
            ),
            None,
            None,
        ));

        // It may come from another account. Whoever signs in next gets it, as with anything added signed out.
        imported.account_id = None;
        imported.shared_groups.retain(|s| s.group_id != share::PERSONAL);

        let prev = self.state.clone();
        self.state = imported;
        let boot = match self.build_bootstrap() {
            Ok(b) => b,
            Err(e) => {
                self.state = prev;
                return Err(e);
            }
        };
        self.persist_or_rollback(prev, boot)
    }
}

// ============================================================================
// Pure Helpers
// ============================================================================

fn build_qr(text: &str) -> Result<QrCodeResponse, CoreError> {
    if text.trim().is_empty() {
        return Err(CoreError::InvalidInput("nothing to encode".to_string()));
    }
    let code = qrcode::QrCode::new(text.as_bytes())
        .map_err(|e| CoreError::InvalidInput(format!("cannot make a QR code: {e}")))?;
    Ok(QrCodeResponse {
        size: code.width(),
        modules: code
            .to_colors()
            .into_iter()
            .map(|c| c.select('1', '0'))
            .collect(),
    })
}

fn to_value<T: serde::Serialize>(val: T) -> Result<serde_json::Value, CoreError> {
    serde_json::to_value(val)
        .map_err(|e| CoreError::Internal(format!("failed to serialize output: {e}")))
}

fn apply_optional_text(slot: &mut Option<String>, input: Option<String>) {
    if let Some(val) = input {
        let trimmed = val.trim();
        *slot = if trimmed.is_empty() {
            None
        } else {
            Some(trimmed.to_string())
        };
    }
}

fn apply_optional_email(slot: &mut Option<String>, input: Option<String>) -> Result<(), CoreError> {
    if let Some(val) = input {
        let trimmed = val.trim();
        if trimmed.is_empty() {
            *slot = None;
        } else if !trimmed.contains('@') || trimmed.chars().any(|c| c.is_whitespace()) {
            return Err(CoreError::InvalidInput("Check the email address".to_string()));
        } else {
            *slot = Some(trimmed.to_string());
        }
    }
    Ok(())
}

fn apply_optional_upi(slot: &mut Option<String>, input: Option<String>) -> Result<(), CoreError> {
    if let Some(val) = input {
        let trimmed = val.trim();
        if trimmed.is_empty() {
            *slot = None;
        } else if !trimmed.contains('@') || trimmed.chars().any(|c| c.is_whitespace()) {
            return Err(CoreError::InvalidInput("Check the UPI ID. It looks like name@bank.".to_string()));
        } else {
            *slot = Some(trimmed.to_string());
        }
    }
    Ok(())
}

fn expense_involves(exp: &Expense, user_id: &str) -> bool {
    exp.payers.iter().any(|p| p.user_id == user_id)
        || exp.shares.iter().any(|s| s.user_id == user_id)
}

fn split_input_involves(split: &SplitInput, user_id: &str) -> bool {
    match split {
        SplitInput::Equal { participant_ids } => participant_ids.iter().any(|u| u == user_id),
        SplitInput::Exact { items } => items.iter().any(|i| i.user_id == user_id),
        SplitInput::Percent { items } => items.iter().any(|i| i.user_id == user_id),
        SplitInput::Shares { items } => items.iter().any(|i| i.user_id == user_id),
        SplitInput::Adjustment { items } => items.iter().any(|i| i.user_id == user_id),
        SplitInput::Itemized { receipt } => receipt
            .items
            .iter()
            .any(|item| item.assigned_user_ids.iter().any(|u| u == user_id)),
    }
}

fn sort_expenses_desc(list: &mut [Expense]) {
    list.sort_by(|a, b| {
        b.date
            .cmp(&a.date)
            .then_with(|| b.created_at.cmp(&a.created_at))
            .then_with(|| b.id.cmp(&a.id))
    });
}

fn sort_settlements_desc(list: &mut [Settlement]) {
    list.sort_by(|a, b| {
        b.date
            .cmp(&a.date)
            .then_with(|| b.created_at.cmp(&a.created_at))
            .then_with(|| b.id.cmp(&a.id))
    });
}

fn shared_group_info(shared: &SharedGroup) -> SharedGroupInfo {
    SharedGroupInfo {
        group_id: shared.group_id.clone(),
        code: shared.code.clone(),
        self_member_id: shared.self_member_id.clone(),
        cursor_ms: shared.cursor_ms,
        // You count too, whether or not the server has told us so yet.
        joined_count: shared.joined.iter().filter(|id| **id != shared.self_member_id).count() + 1,
        online: shared.online,
        unread_count: shared.unread.len(),
    }
}
