//! Keeps an account's data the same on every device, and groups the same for everyone in them.
//!
//! A group is a set of small records (the group, its members, each expense, each payment) kept on a
//! server. What is yours alone (friends, costs outside groups, recurring bills, budgets, your profile)
//! is another such set, called [`PERSONAL`]. Every device keeps a full copy and works offline; this
//! module works out which records changed here and merges the ones that changed elsewhere. It does no
//! networking.
//!
//! On every phone the owner is `u_self`, so ids are translated on the way out and in: in a shared
//! group each person has one id everybody agrees on, and [`SharedGroup::self_member_id`] says which
//! of them is you.

use crate::activity::{expense_user_net_impact, make_activity, settlement_user_net_impact};
use crate::currency::{find_currency, format_minor_amount};
use crate::export::validate_state_integrity;
use crate::models::*;
use crate::sample_data::build_sample_state;
use crate::service::AVATAR_PALETTE;
use crate::splits::compute_shares;
use crate::store::empty_state;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};
use uuid::Uuid;

/// No vowels, and no letters that look like digits, so codes are easy to read out and spell nothing.
const CODE_ALPHABET: &[u8] = b"23456789BCDFGHJKLMNPQRSTVWXYZ";
const CODE_LENGTH: usize = 24;
const MAX_BODY_BYTES: usize = 100_000;
const GROUP_RECORD: &str = "group";
const PROFILE_RECORD: &str = "profile";

/// Stands in for the group id and code of what is yours alone. In there you are `u_self` everywhere.
pub const PERSONAL: &str = "personal";

#[derive(Debug, Clone, Serialize, Deserialize)]
struct GroupBody {
    id: String,
    name: String,
    group_type: GroupType,
    simplify_debts: bool,
    default_split_mode: SplitMode,
    default_currency: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct MemberBody {
    id: String,
    name: String,
    upi_id: Option<String>,
    avatar_color: String,
    /// Someone's phone has joined as this person.
    #[serde(default)]
    joined: bool,
    #[serde(default)]
    removed: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct ProfileBody {
    name: String,
    email: Option<String>,
    phone: Option<String>,
    upi_id: Option<String>,
    avatar_color: String,
    default_currency: String,
    #[serde(default)]
    single_currency: bool,
    fx_rates: BTreeMap<String, f64>,
    archived: BTreeSet<String>,
}

pub fn new_code() -> String {
    // Each letter comes from fresh random bytes; values past the last letter are drawn again.
    let mut code = String::with_capacity(CODE_LENGTH);
    while code.len() < CODE_LENGTH {
        for byte in &Uuid::new_v4().as_bytes()[..6] {
            if let Some(letter) = CODE_ALPHABET.get((byte & 31) as usize).filter(|_| code.len() < CODE_LENGTH) {
                code.push(*letter as char);
            }
        }
    }
    code
}

/// Finds a code in whatever was pasted: the bare code, with or without dashes, or a whole message.
pub fn find_code(text: &str) -> Option<String> {
    let upper = text.to_uppercase();
    let is_code_char = |c: char| c.is_ascii() && CODE_ALPHABET.contains(&(c as u8));
    upper
        .split(|c: char| !(is_code_char(c) || c == '-'))
        .map(|word| word.chars().filter(|c| *c != '-').collect::<String>())
        .find(|word| word.len() == CODE_LENGTH)
}

fn now_ms() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

/// FNV-1a. Only used to notice that a record changed, and must stay the same across versions.
fn fingerprint(body: &str) -> String {
    let hash = body.bytes().fold(0xcbf2_9ce4_8422_2325_u64, |h, b| {
        (h ^ u64::from(b)).wrapping_mul(0x0000_0100_0000_01b3)
    });
    format!("{hash:016x}")
}

fn to_shared(id: &str, me: &str) -> String {
    if id == CURRENT_USER_ID { me.to_string() } else { id.to_string() }
}

fn to_local(id: &str, me: &str) -> String {
    if id == me { CURRENT_USER_ID.to_string() } else { id.to_string() }
}

fn map_expense(mut e: Expense, map: impl Fn(&str) -> String) -> Expense {
    e.payers.iter_mut().for_each(|p| p.user_id = map(&p.user_id));
    e.shares.iter_mut().for_each(|s| s.user_id = map(&s.user_id));
    e.comments.iter_mut().for_each(|c| c.author_id = map(&c.author_id));
    e.created_by = map(&e.created_by);
    if let Some(receipt) = &mut e.itemized {
        for item in &mut receipt.items {
            item.assigned_user_ids.iter_mut().for_each(|id| *id = map(id));
        }
    }
    e
}

fn expense_people(e: &Expense) -> BTreeSet<String> {
    let items = e.itemized.iter().flat_map(|r| &r.items).flat_map(|i| &i.assigned_user_ids);
    e.payers.iter().map(|p| &p.user_id)
        .chain(e.shares.iter().map(|s| &s.user_id))
        .chain(e.comments.iter().map(|c| &c.author_id))
        .chain(items)
        .chain(std::iter::once(&e.created_by))
        .cloned()
        .collect()
}

fn member_record_id(member_id: &str) -> String {
    format!("member:{member_id}")
}

fn json<T: Serialize>(value: &T) -> Result<String, CoreError> {
    serde_json::to_string(value).map_err(|e| CoreError::Internal(e.to_string()))
}

/// A record as it should look on the server, and what tells whether it was edited here.
struct Outgoing {
    id: String,
    kind: SharedRecordKind,
    body: String,
    hash: String,
    /// The hash it had before it became [`Outgoing::owned_elsewhere`]. Finding that one is no edit either.
    before: Option<String>,
}

impl Outgoing {
    fn new(id: String, kind: SharedRecordKind, body: String) -> Self {
        Outgoing { hash: fingerprint(&body), before: None, id, kind, body }
    }

    /// For something with fields that are not ours to change: only `ours` counts as an edit. Two devices
    /// that both had a say would otherwise keep overwriting each other.
    fn owned_elsewhere(self, ours: &str) -> Self {
        Outgoing { hash: fingerprint(ours), before: Some(self.hash), ..self }
    }
}

/// Everything of yours alone as it should look on the server. A body of `null` means it was removed.
fn personal_records(state: &AppState, shared: &SharedGroup) -> Result<Vec<Outgoing>, CoreError> {
    let me = state.users.iter().find(|u| u.is_current_user).ok_or_else(|| CoreError::Internal("no current user".to_string()))?;
    let mut out = vec![Outgoing::new(PROFILE_RECORD.to_string(), SharedRecordKind::Profile, json(&ProfileBody {
        name: me.name.clone(),
        email: me.email.clone(),
        phone: me.phone.clone(),
        upi_id: me.upi_id.clone(),
        avatar_color: me.avatar_color.clone(),
        default_currency: state.settings.default_currency.clone(),
        single_currency: state.settings.single_currency,
        fx_rates: state.fx_rates.rates.clone(),
        archived: state.groups.iter().filter(|g| g.is_archived).map(|g| g.id.clone()).collect(),
    })?)];
    for user in state.users.iter().filter(|u| !u.is_current_user) {
        let record = Outgoing::new(format!("person:{}", user.id), SharedRecordKind::Person, json(user)?);
        out.push(if in_a_group(state, &user.id) { record.owned_elsewhere(&json(&(&user.email, &user.phone))?) } else { record });
    }
    for e in state.expenses.iter().filter(|e| e.group_id.is_none()) {
        out.push(Outgoing::new(e.id.clone(), SharedRecordKind::Expense, json(&Expense { receipt_uri: None, ..e.clone() })?));
    }
    for s in state.settlements.iter().filter(|s| s.group_id.is_none()) {
        out.push(Outgoing::new(s.id.clone(), SharedRecordKind::Settlement, json(s)?));
    }
    for rule in &state.recurring_rules {
        out.push(Outgoing::new(format!("rule:{}", rule.id), SharedRecordKind::Rule, json(rule)?));
    }
    for budget in &state.budgets {
        out.push(Outgoing::new(format!("budget:{}", budget.id), SharedRecordKind::Budget, json(budget)?));
    }
    let here: BTreeSet<String> = out.iter().map(|record| record.id.clone()).collect();
    for id in shared.synced.keys().filter(|id| !here.contains(*id)) {
        let kind = match id.split_once(':') {
            Some(("person", _)) => SharedRecordKind::Person,
            Some(("rule", _)) => SharedRecordKind::Rule,
            Some(("budget", _)) => SharedRecordKind::Budget,
            // An expense or a payment, which went back to the group it once came from.
            _ => SharedRecordKind::Expense,
        };
        out.push(Outgoing::new(id.clone(), kind, "null".to_string()));
    }
    Ok(out)
}

fn in_a_group(state: &AppState, user_id: &str) -> bool {
    state.groups.iter().any(|g| g.member_ids.iter().any(|m| m == user_id))
}

/// Everything in the group as it should look on the server.
fn current_records(state: &AppState, shared: &SharedGroup) -> Result<Vec<Outgoing>, CoreError> {
    if shared.group_id == PERSONAL {
        return personal_records(state, shared);
    }
    let gid = shared.group_id.as_str();
    let me = shared.self_member_id.as_str();
    let group = state.groups.iter().find(|g| g.id == gid)
        .ok_or_else(|| CoreError::NotFound(format!("group '{gid}' not found")))?;
    let mut out = vec![Outgoing::new(
        GROUP_RECORD.to_string(),
        SharedRecordKind::Group,
        json(&GroupBody {
            id: group.id.clone(),
            name: group.name.clone(),
            group_type: group.group_type,
            simplify_debts: group.simplify_debts,
            default_split_mode: group.default_split_mode,
            default_currency: group.default_currency.clone(),
        })?,
    )];

    let mut people: Vec<(String, bool)> = group.member_ids.iter().map(|id| (to_shared(id, me), false)).collect();
    // Anyone the server knows about who is no longer in the group was removed here.
    for id in shared.synced.keys().filter_map(|k| k.strip_prefix("member:")) {
        if !people.iter().any(|(known, _)| known == id) {
            people.push((id.to_string(), true));
        }
    }
    for (id, removed) in people {
        let Some(user) = state.users.iter().find(|u| u.id == to_local(&id, me)) else { continue };
        let body = MemberBody {
            joined: id == me || shared.joined.contains(&id),
            name: user.name.clone(),
            upi_id: user.upi_id.clone(),
            avatar_color: user.avatar_color.clone(),
            removed,
            id: id.clone(),
        };
        let record = Outgoing::new(member_record_id(&id), SharedRecordKind::Member, json(&body)?);
        // Whoever has joined decides on their own name and details.
        out.push(if body.joined && id != me { record.owned_elsewhere(if removed { "removed" } else { "joined" }) } else { record });
    }

    for e in state.expenses.iter().filter(|e| e.group_id.as_deref() == Some(gid)) {
        let mut e = map_expense(e.clone(), |id| to_shared(id, me));
        // Photos stay on the phone that took them, and only the phone with the rule repeats it.
        e.receipt_uri = None;
        e.recurring_rule_id = None;
        out.push(Outgoing::new(e.id.clone(), SharedRecordKind::Expense, json(&e)?));
    }
    for s in state.settlements.iter().filter(|s| s.group_id.as_deref() == Some(gid)) {
        let mut s = s.clone();
        s.from_user_id = to_shared(&s.from_user_id, me);
        s.to_user_id = to_shared(&s.to_user_id, me);
        out.push(Outgoing::new(s.id.clone(), SharedRecordKind::Settlement, json(&s)?));
    }
    Ok(out)
}

fn shared_index(state: &AppState, group_id: &str) -> Result<usize, CoreError> {
    state.shared_groups.iter().position(|s| s.group_id == group_id)
        .ok_or_else(|| CoreError::NotFound(format!("group '{group_id}' is not shared")))
}

/// Records edited here since the server last had them. Each edit gets its version the first time it
/// is noticed, so an edit made offline does not beat a newer one made elsewhere in the meantime.
pub fn collect_changes(state: &mut AppState, group_id: &str) -> Result<Vec<SharedRecord>, CoreError> {
    let index = shared_index(state, group_id)?;
    let records = current_records(state, &state.shared_groups[index])?;
    let shared = &mut state.shared_groups[index];
    let now = now_ms();
    let mut out = Vec::new();
    for Outgoing { id, kind, body, hash, before } in records {
        if let Some(synced) = shared.synced.get_mut(&id).filter(|s| Some(&s.hash) == before.as_ref()) {
            synced.hash.clone_from(&hash);
        }
        let synced = shared.synced.get(&id);
        if synced.is_some_and(|v| v.hash == hash) {
            shared.pending.remove(&id);
            continue;
        }
        let version = match shared.pending.get(&id) {
            Some(p) if p.hash == hash => p.version,
            // Always later than what it replaces, even if this phone's clock runs behind.
            p => now
                .max(p.map_or(0, |p| p.version + 1))
                .max(synced.map_or(0, |s| s.version + 1)),
        };
        shared.pending.insert(id.clone(), RecordVersion { version, hash });
        out.push(SharedRecord { id, kind, version, by: shared.self_member_id.clone(), body });
    }
    Ok(out)
}

pub fn mark_pushed(state: &mut AppState, req: &MarkSharedPushedRequest) -> Result<(), CoreError> {
    let index = shared_index(state, &req.group_id)?;
    let shared = &mut state.shared_groups[index];
    for pushed in &req.records {
        shared.unread.retain(|r| r.id != pushed.id);
        if shared.pending.get(&pushed.id).is_some_and(|p| p.version == pushed.version) {
            if let Some(version) = shared.pending.remove(&pushed.id) {
                shared.synced.insert(pushed.id.clone(), version);
            }
        }
    }
    Ok(())
}

/// Merges what the server sent and remembers how far this device has got. Returns whether anything visible changed.
pub fn receive(state: &mut AppState, group_id: &str, records: Vec<SharedRecord>, cursor_ms: i64) -> Result<bool, CoreError> {
    let index = shared_index(state, group_id)?;
    let first_time = group_id == PERSONAL && state.shared_groups[index].cursor_ms == 0;
    let merged = apply_records(state, group_id, records, !first_time)?;
    if first_time {
        add_history(state, None);
    }
    // Something of yours can arrive before the group it belongs to. It is asked for again until it fits.
    if merged.complete || first_time || group_id != PERSONAL {
        let shared = &mut state.shared_groups[index];
        // Never 0 again, even if the account was empty: that is how a device knows it has looked.
        shared.cursor_ms = shared.cursor_ms.max(if merged.complete || group_id != PERSONAL { cursor_ms } else { 1 }).max(1);
    }
    Ok(merged.changed)
}

struct Merged { changed: bool, complete: bool }

/// The newest version of each record wins; anything malformed is skipped so one bad record cannot
/// block the rest.
fn apply_records(state: &mut AppState, group_id: &str, mut records: Vec<SharedRecord>, announce: bool) -> Result<Merged, CoreError> {
    let index = shared_index(state, group_id)?;
    let shared = &state.shared_groups[index];
    let listed = |id: &str| state.groups.iter().any(|g| g.id == group_id && g.member_ids.iter().any(|m| m == id));
    let mut only_details = Vec::new();
    records.retain(|r| {
        if shared.synced.get(&r.id).is_some_and(|s| r.version <= s.version) {
            return false;
        }
        if shared.pending.get(&r.id).is_none_or(|p| r.version >= p.version) {
            return true;
        }
        // Whoever has joined decides on their own details, and the server takes them from nobody else. Taking
        // them out of the group stands, but has to be sent with the details they have now.
        let Some(owner) = parse_joined(r).filter(|m| m.id != shared.self_member_id) else { return false };
        if listed(&owner.id) {
            return true;
        }
        only_details.push(owner);
        false
    });
    for owner in only_details {
        if let Some(user) = state.users.iter_mut().find(|u| u.id == owner.id) {
            set_details(user, &owner);
        }
    }
    records.sort_by_key(|r| (r.kind, r.version));
    merge(state, index, records, announce)
}

/// Another try at everything that could not be read when it arrived.
pub fn read_again(state: &mut AppState) -> Result<bool, CoreError> {
    let mut changed = false;
    for index in 0..state.shared_groups.len() {
        let shared = &mut state.shared_groups[index];
        let mut records = std::mem::take(&mut shared.unread);
        // Unless something newer took its place.
        records.retain(|r| !shared.pending.contains_key(&r.id) && shared.synced.get(&r.id).is_some_and(|s| s.version == r.version));
        if !records.is_empty() {
            changed |= merge(state, index, records, true)?.changed;
        }
    }
    Ok(changed)
}

fn merge(state: &mut AppState, index: usize, records: Vec<SharedRecord>, announce: bool) -> Result<Merged, CoreError> {
    let mut skipped = BTreeSet::new();
    let changed = apply_what_fits(state, index, &records, announce, &mut skipped);

    let mut merged = BTreeSet::new();
    let shared = &mut state.shared_groups[index];
    for record in records {
        shared.unread.retain(|r| r.id != record.id);
        if skipped.contains(&record.id) {
            // What is yours alone is asked for again until it fits.
            if shared.group_id == PERSONAL {
                continue;
            }
            // In a group it is not sent twice, so what an update may make sense of has to be kept.
            if may_be_newer(&record) {
                shared.unread.push(record.clone());
            }
        }
        shared.pending.remove(&record.id);
        shared.synced.insert(record.id.clone(), RecordVersion { version: record.version, hash: String::new() });
        merged.insert(record.id);
    }
    // Remember each one in the form this phone would send, so that it does not look like an edit made here.
    for Outgoing { id, hash, .. } in current_records(state, &state.shared_groups[index])? {
        if merged.contains(&id) {
            if let Some(synced) = state.shared_groups[index].synced.get_mut(&id) {
                synced.hash = hash;
            }
        }
    }
    Ok(Merged { changed, complete: skipped.is_empty() })
}

/// Applies the records in order and returns whether anything visible changed. If something in there is wrong, each
/// half gets its own try, down to the single records to skip. Trying means copying and checking everything there
/// is, so going through a large group one record at a time would take far too long.
fn apply_what_fits(state: &mut AppState, index: usize, records: &[SharedRecord], announce: bool, skipped: &mut BTreeSet<String>) -> bool {
    if records.is_empty() {
        return false;
    }
    let before = state.clone();
    let all: Result<Vec<bool>, CoreError> = records.iter().map(|r| apply_one(state, index, r, announce)).collect();
    if let Ok(changes) = all.and_then(|changes| validate_state_integrity(state).map(|()| changes)) {
        return changes.contains(&true);
    }
    *state = before;
    if let [record] = records {
        skipped.insert(record.id.clone());
        return false;
    }
    let (first, second) = records.split_at(records.len() / 2);
    let first_changed = apply_what_fits(state, index, first, announce, skipped);
    apply_what_fits(state, index, second, announce, skipped) || first_changed
}

/// Fills the activity list of a device that has just been given a group, or your own things.
fn add_history(state: &mut AppState, group_id: Option<&str>) {
    let name = |id: &str| state.users.iter().find(|u| u.id == id)
        .map_or_else(|| "Someone".to_string(), |u| if u.is_current_user { "You".to_string() } else { u.name.clone() });
    let mut past: Vec<ActivityItem> = Vec::new();
    for e in state.expenses.iter().filter(|e| !e.is_deleted && e.group_id.as_deref() == group_id) {
        past.push(ActivityItem {
            timestamp: e.created_at.clone(),
            ..make_activity(
                ActivityType::ExpenseAdded, e.created_by.clone(), e.group_id.clone(), Some(e.id.clone()), None,
                format!("{} added \"{}\" ({})", name(&e.created_by), e.description, format_minor_amount(e.total_minor, &e.currency)),
                Some(e.currency.clone()), Some(expense_user_net_impact(e, CURRENT_USER_ID)),
            )
        });
    }
    for s in state.settlements.iter().filter(|s| !s.is_deleted && s.group_id.as_deref() == group_id) {
        let to = name(&s.to_user_id);
        past.push(ActivityItem {
            timestamp: s.created_at.clone(),
            ..make_activity(
                ActivityType::SettlementAdded, s.from_user_id.clone(), s.group_id.clone(), None, Some(s.id.clone()),
                format!("{} paid {} {}", name(&s.from_user_id), if to == "You" { "you" } else { &to }, format_minor_amount(s.amount_minor, &s.currency)),
                Some(s.currency.clone()), Some(settlement_user_net_impact(s, CURRENT_USER_ID)),
            )
        });
    }
    past.retain(|item| !state.activities.iter().any(|old| old.expense_id == item.expense_id && old.settlement_id == item.settlement_id));
    state.activities.append(&mut past);
}

fn bad(what: &str) -> CoreError {
    CoreError::Import(format!("shared record has {what}"))
}

fn parse<'a, T: Deserialize<'a>>(record: &'a SharedRecord) -> Result<T, CoreError> {
    if record.body.len() > MAX_BODY_BYTES {
        return Err(bad("too much data"));
    }
    serde_json::from_str(&record.body).map_err(|e| bad(&format!("invalid content: {e}")))
}

/// Whether a record that was skipped looks like one from a newer version of the app, and not like a broken one.
fn may_be_newer(record: &SharedRecord) -> bool {
    let is_known = |currency: &str| find_currency(currency).is_some();
    let makes_sense = match record.kind {
        SharedRecordKind::Group => parse::<GroupBody>(record).is_ok_and(|g| is_known(&g.default_currency)),
        SharedRecordKind::Member => parse::<MemberBody>(record).is_ok(),
        SharedRecordKind::Expense => parse::<Expense>(record).is_ok_and(|e| is_known(&e.currency)),
        SharedRecordKind::Settlement => parse::<Settlement>(record).is_ok_and(|s| is_known(&s.currency)),
        _ => true,
    };
    let is_about_itself = parse::<serde_json::Value>(record).is_ok_and(|body| {
        body["id"].as_str().is_some_and(|id| match record.kind {
            SharedRecordKind::Group => record.id == GROUP_RECORD,
            SharedRecordKind::Member => record.id == member_record_id(id),
            _ => record.id == id,
        })
    });
    is_about_itself && !makes_sense
}

/// The member a record is about, if their own device has joined.
fn parse_joined(record: &SharedRecord) -> Option<MemberBody> {
    if record.kind != SharedRecordKind::Member {
        return None;
    }
    parse::<MemberBody>(record).ok().filter(|m| m.joined && member_record_id(&m.id) == record.id && !m.name.trim().is_empty())
}

fn set_details(user: &mut User, body: &MemberBody) {
    user.name = body.name.trim().to_string();
    user.upi_id = body.upi_id.clone();
    user.avatar_color = body.avatar_color.clone();
}

fn apply_one(state: &mut AppState, index: usize, record: &SharedRecord, announce: bool) -> Result<bool, CoreError> {
    let me = state.shared_groups[index].self_member_id.clone();
    let personal = state.shared_groups[index].group_id == PERSONAL;
    // What is yours alone is in no group.
    let group_id = Some(state.shared_groups[index].group_id.clone()).filter(|_| !personal);
    let belongs = matches!(record.kind, SharedRecordKind::Expense | SharedRecordKind::Settlement)
        || personal != matches!(record.kind, SharedRecordKind::Group | SharedRecordKind::Member);
    if !belongs {
        return Err(bad("something that does not belong here"));
    }
    let actor = to_local(&record.by, &me);
    let actor_name = |state: &AppState| {
        state.users.iter().find(|u| u.id == actor)
            .map_or_else(|| "Someone".to_string(), |u| if u.is_current_user { "You".to_string() } else { u.name.clone() })
    };
    if personal && record.body == "null" && matches!(record.kind, SharedRecordKind::Expense | SharedRecordKind::Settlement) {
        let before = state.expenses.len() + state.settlements.len();
        state.expenses.retain(|e| e.group_id.is_some() || e.id != record.id);
        state.settlements.retain(|s| s.group_id.is_some() || s.id != record.id);
        return Ok(before != state.expenses.len() + state.settlements.len());
    }
    match record.kind {
        SharedRecordKind::Group => {
            let gid = group_id.unwrap_or_default();
            let body: GroupBody = parse(record)?;
            if body.id != gid {
                return Err(bad("another group's id"));
            }
            let group = state.groups.iter_mut().find(|g| g.id == gid).ok_or_else(|| bad("no group"))?;
            let before = group.clone();
            group.name = body.name.trim().to_string();
            group.group_type = body.group_type;
            group.simplify_debts = body.simplify_debts;
            group.default_split_mode = body.default_split_mode;
            group.default_currency = body.default_currency;
            Ok(*group != before)
        }
        SharedRecordKind::Member => {
            let body: MemberBody = parse(record)?;
            if member_record_id(&body.id) != record.id || body.id == CURRENT_USER_ID || body.name.trim().is_empty() {
                return Err(bad("an invalid member"));
            }
            apply_member(state, index, &body)
        }
        SharedRecordKind::Expense => {
            let body: Expense = parse(record)?;
            if body.id != record.id || (!personal && expense_people(&body).contains(CURRENT_USER_ID)) {
                return Err(bad("invalid ids"));
            }
            let mut e = map_expense(body, |id| to_local(id, &me));
            e.group_id = group_id.clone();
            e.receipt_uri = None;
            if !personal {
                e.recurring_rule_id = None;
            }
            ensure_people(state, group_id.as_deref(), expense_people(&e));
            let old = state.expenses.iter().position(|x| x.id == e.id);
            let verb = match old.map(|i| &state.expenses[i]) {
                Some(x) if !personal && x.group_id != group_id => return Err(bad("an id from outside the group")),
                Some(x) => {
                    e.receipt_uri = x.receipt_uri.clone();
                    if !personal {
                        e.recurring_rule_id = x.recurring_rule_id.clone();
                    }
                    if *x == e {
                        return Ok(false);
                    }
                    match (x.is_deleted, e.is_deleted) {
                        (false, true) => (ActivityType::ExpenseDeleted, "deleted"),
                        (true, false) => (ActivityType::ExpenseRestored, "restored"),
                        _ => (ActivityType::ExpenseUpdated, "changed"),
                    }
                }
                None => (ActivityType::ExpenseAdded, "added"),
            };
            if announce && !(old.is_none() && e.is_deleted) {
                state.activities.push(make_activity(
                    verb.0, actor.clone(), group_id, Some(e.id.clone()), None,
                    format!("{} {} \"{}\" ({})", actor_name(state), verb.1, e.description, format_minor_amount(e.total_minor, &e.currency)),
                    Some(e.currency.clone()),
                    Some(expense_user_net_impact(&e, CURRENT_USER_ID)),
                ));
            }
            match old {
                Some(i) => state.expenses[i] = e,
                None => state.expenses.push(e),
            }
            Ok(true)
        }
        SharedRecordKind::Settlement => {
            let mut s: Settlement = parse(record)?;
            if s.id != record.id || (!personal && [&s.from_user_id, &s.to_user_id].contains(&&CURRENT_USER_ID.to_string())) {
                return Err(bad("invalid ids"));
            }
            s.from_user_id = to_local(&s.from_user_id, &me);
            s.to_user_id = to_local(&s.to_user_id, &me);
            s.group_id = group_id.clone();
            ensure_people(state, group_id.as_deref(), BTreeSet::from([s.from_user_id.clone(), s.to_user_id.clone()]));
            let old = state.settlements.iter().position(|x| x.id == s.id);
            let kind = match old.map(|i| &state.settlements[i]) {
                Some(x) if !personal && x.group_id != group_id => return Err(bad("an id from outside the group")),
                Some(x) if *x == s => return Ok(false),
                Some(x) if !x.is_deleted && s.is_deleted => ActivityType::SettlementDeleted,
                Some(_) => ActivityType::SettlementUpdated,
                None => ActivityType::SettlementAdded,
            };
            if announce && !(old.is_none() && s.is_deleted) {
                let name = |id: &str| state.users.iter().find(|u| u.id == id).map_or("Someone", |u| if u.is_current_user { "you" } else { u.name.as_str() }).to_string();
                let amount = format_minor_amount(s.amount_minor, &s.currency);
                let (from, to) = (name(&s.from_user_id), name(&s.to_user_id));
                let summary = match kind {
                    ActivityType::SettlementAdded => format!("{} recorded that {from} paid {to} {amount}", actor_name(state)),
                    ActivityType::SettlementDeleted => format!("{} removed the {amount} payment from {from} to {to}", actor_name(state)),
                    _ => format!("{} changed the {amount} payment from {from} to {to}", actor_name(state)),
                };
                state.activities.push(make_activity(
                    kind, actor.clone(), group_id, None, Some(s.id.clone()), summary,
                    Some(s.currency.clone()), Some(settlement_user_net_impact(&s, CURRENT_USER_ID)),
                ));
            }
            match old {
                Some(i) => state.settlements[i] = s,
                None => state.settlements.push(s),
            }
            Ok(true)
        }
        SharedRecordKind::Person => {
            let person = parse::<Option<User>>(record)?;
            if person.as_ref().is_some_and(|p| p.is_current_user || p.id == CURRENT_USER_ID) {
                return Err(bad("an invalid person"));
            }
            // Their name and colour come from the group they are in.
            let grouped = person.as_ref().is_some_and(|p| in_a_group(state, &p.id));
            if let (true, Some(person)) = (grouped, &person) {
                if let Some(known) = state.users.iter_mut().find(|u| u.id == person.id) {
                    let changed = known.email != person.email || known.phone != person.phone;
                    known.email = person.email.clone();
                    known.phone = person.phone.clone();
                    return Ok(changed);
                }
            }
            replace(&mut state.users, record, person, |u| &u.id)
        }
        SharedRecordKind::Rule => replace(&mut state.recurring_rules, record, parse(record)?, |r| &r.id),
        SharedRecordKind::Budget => replace(&mut state.budgets, record, parse(record)?, |b| &b.id),
        SharedRecordKind::Profile => {
            let body: ProfileBody = parse(record)?;
            let before = state.clone();
            if let Some(me) = state.users.iter_mut().find(|u| u.is_current_user) {
                me.name = body.name;
                me.email = body.email;
                me.phone = body.phone;
                me.upi_id = body.upi_id;
                me.avatar_color = body.avatar_color;
            }
            state.settings.default_currency = body.default_currency;
            state.settings.single_currency = body.single_currency;
            state.fx_rates.rates = body.fx_rates;
            state.groups.iter_mut().for_each(|g| g.is_archived = body.archived.contains(&g.id));
            Ok(*state != before)
        }
    }
}

/// Puts `next` in the place of the one the record is about, or takes that one out.
fn replace<T: PartialEq>(list: &mut Vec<T>, record: &SharedRecord, next: Option<T>, id_of: impl Fn(&T) -> &String) -> Result<bool, CoreError> {
    let id = record.id.split_once(':').map(|(_, id)| id).ok_or_else(|| bad("an invalid id"))?;
    if next.as_ref().is_some_and(|n| id_of(n) != id) {
        return Err(bad("an invalid id"));
    }
    let at = list.iter().position(|entry| id_of(entry) == id);
    match (at, next) {
        (Some(at), Some(next)) if list[at] == next => return Ok(false),
        (Some(at), Some(next)) => list[at] = next,
        (Some(at), None) => drop(list.remove(at)),
        (None, Some(next)) => list.push(next),
        (None, None) => return Ok(false),
    }
    Ok(true)
}

fn apply_member(state: &mut AppState, index: usize, body: &MemberBody) -> Result<bool, CoreError> {
    let shared = &mut state.shared_groups[index];
    let gid = shared.group_id.clone();
    let is_me = body.id == shared.self_member_id;
    let local = to_local(&body.id, &shared.self_member_id);
    let mut changed = if body.joined { shared.joined.insert(body.id.clone()) } else { shared.joined.remove(&body.id) };

    if !is_me {
        match state.users.iter_mut().find(|u| u.id == local) {
            Some(u) => {
                let before = u.clone();
                set_details(u, body);
                changed |= *u != before;
            }
            None => {
                state.users.push(new_person(&local, body.name.trim(), body.upi_id.clone(), &body.avatar_color));
                changed = true;
            }
        }
    }
    let group = state.groups.iter_mut().find(|g| g.id == gid).ok_or_else(|| bad("no group"))?;
    let listed = group.member_ids.contains(&local);
    if body.removed && listed && !is_me {
        group.member_ids.retain(|m| *m != local);
        changed = true;
    } else if !body.removed && !listed {
        group.member_ids.push(local);
        changed = true;
    }
    Ok(changed)
}

fn new_person(id: &str, name: &str, upi_id: Option<String>, avatar_color: &str) -> User {
    User {
        id: id.to_string(),
        name: name.to_string(),
        email: None,
        phone: None,
        upi_id,
        avatar_color: avatar_color.to_string(),
        is_current_user: false,
        created_at: now_rfc3339(),
    }
}

/// An expense can arrive just before the person in it; they get a stand-in until their record does.
fn ensure_people(state: &mut AppState, group_id: Option<&str>, ids: BTreeSet<String>) {
    for id in ids {
        if !state.users.iter().any(|u| u.id == id) {
            state.users.push(new_person(&id, "Someone", None, "#8E44AD"));
            if let Some(group) = state.groups.iter_mut().find(|g| Some(g.id.as_str()) == group_id) {
                group.member_ids.push(id);
            }
        }
    }
}

/// The id you already go by in another group, so friends see one of you and not two. The first one comes
/// from the account, so that it is the same on all your devices.
fn my_shared_id(state: &AppState) -> String {
    state.shared_groups.iter().find(|s| s.group_id != PERSONAL).map_or_else(
        || state.account_id.as_ref().map_or_else(
            || format!("u_{}", Uuid::new_v4().simple()),
            |account| format!("u_{}{}", fingerprint(account), fingerprint(&format!("member {account}"))),
        ),
        |s| s.self_member_id.clone(),
    )
}

/// Makes this account the owner of everything on the device. What was added before signing in comes
/// along; the examples do not, and neither does anything that belongs to somebody else.
pub fn use_account(state: &mut AppState, req: &UseAccountRequest) -> Result<bool, CoreError> {
    if state.account_id.as_ref() == Some(&req.account_id) {
        return Ok(false);
    }
    if state.account_id.is_some() {
        *state = signed_out(state);
    }
    remove_sample_data(state)?;
    let filled = |text: &Option<String>| text.as_deref().map(str::trim).filter(|t| !t.is_empty()).map(str::to_string);
    let email = filled(&req.email);
    let name = filled(&req.name).or_else(|| email.as_ref().and_then(|e| e.split('@').next()).map(str::to_string));
    if let Some(name) = name.filter(|_| !has_real_name(state)) {
        set_my_name(state, &name);
    }
    if let Some(me) = state.users.iter_mut().find(|u| u.is_current_user) {
        me.email = me.email.take().or(email);
    }
    state.account_id = Some(req.account_id.clone());
    state.shared_groups.retain(|s| s.group_id != PERSONAL);
    state.shared_groups.push(SharedGroup { online: true, ..new_shared(PERSONAL, PERSONAL.to_string(), CURRENT_USER_ID.to_string()) });
    Ok(true)
}

/// An empty device that keeps only the settings that are about the device itself.
pub fn signed_out(state: &AppState) -> AppState {
    let empty = empty_state();
    AppState {
        settings: AppSettings {
            default_currency: empty.settings.default_currency.clone(),
            single_currency: empty.settings.single_currency,
            ..state.settings.clone()
        },
        ..empty
    }
}

pub fn drop_group(state: &mut AppState, group_id: &str) {
    let gone = |id: &Option<String>| id.as_deref() == Some(group_id);
    // The device that removed the group has already decided what becomes of its bills.
    if let Some(personal) = state.shared_groups.iter_mut().find(|s| s.group_id == PERSONAL) {
        for rule in state.recurring_rules.iter().filter(|r| gone(&r.group_id)) {
            personal.synced.remove(&format!("rule:{}", rule.id));
            personal.pending.remove(&format!("rule:{}", rule.id));
        }
    }
    state.recurring_rules.retain(|r| !gone(&r.group_id));
    state.expenses.retain(|e| !gone(&e.group_id));
    state.settlements.retain(|s| !gone(&s.group_id));
    state.activities.retain(|a| !gone(&a.group_id));
    state.groups.retain(|g| g.id != group_id);
    state.shared_groups.retain(|s| s.group_id != group_id);
}

/// Takes out the examples and leaves whatever was added next to them.
fn remove_sample_data(state: &mut AppState) -> Result<(), CoreError> {
    let sample = build_sample_state()?;
    let shared: BTreeSet<&String> = state.shared_groups.iter().map(|s| &s.group_id).collect();
    let groups: Vec<String> = sample.groups.iter().map(|g| g.id.clone()).filter(|id| !shared.contains(id)).collect();
    if !state.groups.iter().any(|g| groups.contains(&g.id)) && !state.users.iter().any(|u| u.id == "u_alex") {
        return Ok(());
    }
    groups.iter().for_each(|id| drop_group(state, id));
    state.expenses.retain(|e| e.group_id.is_some() || !sample.expenses.iter().any(|x| x.id == e.id));
    state.settlements.retain(|s| s.group_id.is_some() || !sample.settlements.iter().any(|x| x.id == s.id));
    state.recurring_rules.retain(|r| r.group_id.is_some() || !sample.recurring_rules.iter().any(|x| x.id == r.id));
    state.budgets.retain(|b| !sample.budgets.iter().any(|x| x.id == b.id));
    let kept: BTreeSet<String> = state.expenses.iter().map(|e| e.id.clone()).chain(state.settlements.iter().map(|s| s.id.clone())).collect();
    state.activities.retain(|a| {
        !sample.activities.iter().any(|x| x.id == a.id) && a.expense_id.iter().chain(&a.settlement_id).all(|id| kept.contains(id))
    });
    let mut needed: BTreeSet<String> = state.expenses.iter().flat_map(expense_people).collect();
    needed.extend(state.groups.iter().flat_map(|g| g.member_ids.clone()));
    needed.extend(state.settlements.iter().flat_map(|s| [s.from_user_id.clone(), s.to_user_id.clone()]));
    needed.extend(state.recurring_rules.iter().flat_map(|r| r.payers.iter().map(|p| p.user_id.clone()).chain(
        compute_shares(r.total_minor, &r.split_input, &r.currency).into_iter().flat_map(|c| c.shares).map(|s| s.user_id),
    )));
    state.users.retain(|u| u.is_current_user || needed.contains(&u.id) || !sample.users.iter().any(|x| x.id == u.id));
    if let (Some(me), Some(example)) = (state.users.iter_mut().find(|u| u.is_current_user), sample.users.iter().find(|u| u.is_current_user)) {
        me.name = if me.name == example.name { "You".to_string() } else { me.name.clone() };
        me.email = me.email.take().filter(|e| Some(e) != example.email.as_ref());
        me.phone = me.phone.take().filter(|p| Some(p) != example.phone.as_ref());
        me.upi_id = me.upi_id.take().filter(|u| Some(u) != example.upi_id.as_ref());
    }
    Ok(())
}

fn new_shared(group_id: &str, code: String, self_member_id: String) -> SharedGroup {
    SharedGroup {
        group_id: group_id.to_string(),
        code,
        self_member_id,
        cursor_ms: 0,
        joined: BTreeSet::new(),
        synced: Default::default(),
        pending: Default::default(),
        unread: Vec::new(),
        online: false,
    }
}

fn set_my_name(state: &mut AppState, name: &str) {
    if let Some(me) = state.users.iter_mut().find(|u| u.is_current_user) {
        me.name = name.trim().to_string();
    }
}

fn has_real_name(state: &AppState) -> bool {
    state.users.iter().any(|u| u.is_current_user && !u.name.eq_ignore_ascii_case("you"))
}

pub fn start_sharing(state: &mut AppState, req: &ShareGroupRequest) -> Result<SharedGroup, CoreError> {
    if let Some(existing) = state.shared_groups.iter().find(|s| s.group_id == req.group_id) {
        return Ok(existing.clone());
    }
    if !state.groups.iter().any(|g| g.id == req.group_id) {
        return Err(CoreError::NotFound(format!("group '{}' not found", req.group_id)));
    }
    if let Some(name) = req.your_name.as_deref().filter(|n| !n.trim().is_empty()) {
        set_my_name(state, name);
    }
    if !has_real_name(state) {
        return Err(CoreError::InvalidInput("Enter your name, so the others know who you are".to_string()));
    }
    let shared = new_shared(&req.group_id, new_code(), my_shared_id(state));
    state.shared_groups.push(shared.clone());
    Ok(shared)
}

/// What someone sees before joining: the group's name and who is in it.
pub fn preview(state: &AppState, records: &[SharedRecord]) -> Result<SharedGroupPreview, CoreError> {
    let group = records.iter().find(|r| r.kind == SharedRecordKind::Group)
        .ok_or_else(|| CoreError::NotFound("No group was found for this code".to_string()))?;
    let group: GroupBody = parse(group)?;
    let members: Vec<SharedMember> = records.iter()
        .filter(|r| r.kind == SharedRecordKind::Member)
        .filter_map(|r| parse::<MemberBody>(r).ok())
        .filter(|m| !m.removed)
        .map(|m| SharedMember { id: m.id, name: m.name, avatar_color: m.avatar_color, joined: m.joined })
        .collect();
    let known = state.shared_groups.iter().map(|s| &s.self_member_id);
    Ok(SharedGroupPreview {
        already_joined: state.shared_groups.iter().any(|s| s.group_id == group.id),
        suggested_member_id: known.clone().find(|id| members.iter().any(|m| m.id == **id)).cloned()
            .or_else(|| member_named_like_me(state, &members)),
        group_id: group.id,
        name: group.name,
        members,
    })
}

/// The one person who has not joined yet and shares your name, or your first name if that is all they wrote.
fn member_named_like_me(state: &AppState, members: &[SharedMember]) -> Option<String> {
    if !has_real_name(state) {
        return None;
    }
    let me = state.users.iter().find(|u| u.is_current_user)?.name.trim().to_lowercase();
    let first = |name: &str| name.split_whitespace().next().unwrap_or_default().to_string();
    let named = |same: &dyn Fn(&str) -> bool| {
        let mut found = members.iter().filter(|m| !m.joined && same(&m.name.trim().to_lowercase()));
        found.next().filter(|_| found.next().is_none()).map(|m| m.id.clone())
    };
    named(&|name| name == me).or_else(|| named(&|name| first(name) == first(&me)))
}

pub fn join(state: &mut AppState, req: JoinSharedGroupRequest) -> Result<Group, CoreError> {
    let code = find_code(&req.code).ok_or_else(|| CoreError::InvalidInput("That is not a group code".to_string()))?;
    let preview = preview(state, &req.records)?;
    if state.groups.iter().any(|g| g.id == preview.group_id) {
        return Err(CoreError::Conflict("You are already in this group".to_string()));
    }
    let member = req.member_id.as_ref()
        .map(|id| preview.members.iter().find(|m| m.id == *id).ok_or_else(|| CoreError::NotFound("That person is not in the group any more".to_string())))
        .transpose()?;
    match (member, req.your_name.as_deref().map(str::trim).filter(|n| !n.is_empty())) {
        (_, Some(name)) => set_my_name(state, name),
        (Some(member), None) if !has_real_name(state) => set_my_name(state, &member.name),
        (None, None) if !has_real_name(state) => {
            return Err(CoreError::InvalidInput("Enter your name, so the others know who you are".to_string()));
        }
        _ => {}
    }

    let group: GroupBody = req.records.iter().find(|r| r.kind == SharedRecordKind::Group)
        .map(parse).transpose()?.ok_or_else(|| bad("no group"))?;
    // Every new phone starts out the same colour, and colour is how people are told apart in a split.
    let taken = |colour: &str| preview.members.iter().any(|m| Some(&m.id) != req.member_id.as_ref() && m.avatar_color == colour);
    if let Some(me) = state.users.iter_mut().find(|u| u.is_current_user && taken(&u.avatar_color)) {
        let free = AVATAR_PALETTE.iter().map(|c| c.to_string()).find(|c| !taken(c));
        if let Some(colour) = member.map(|m| m.avatar_color.clone()).filter(|c| !taken(c)).or(free) {
            me.avatar_color = colour;
        }
    }
    // Somebody who deleted this group kept its expenses without a group. They are in it again now.
    let theirs: BTreeSet<&String> = req.records.iter().map(|r| &r.id).collect();
    state.expenses.retain(|e| e.group_id.is_some() || !theirs.contains(&e.id));
    state.settlements.retain(|s| s.group_id.is_some() || !theirs.contains(&s.id));
    state.leaving.remove(&code);
    let ts = now_rfc3339();
    let gid = group.id.clone();
    let self_member_id = member.map_or_else(|| my_shared_id(state), |m| m.id.clone());
    state.groups.push(Group {
        id: gid.clone(),
        name: group.name,
        group_type: group.group_type,
        member_ids: vec![CURRENT_USER_ID.to_string()],
        simplify_debts: group.simplify_debts,
        default_split_mode: group.default_split_mode,
        default_currency: group.default_currency,
        invite_code: String::new(),
        invite_link: String::new(),
        is_archived: false,
        created_at: ts.clone(),
        updated_at: ts,
    });
    state.shared_groups.push(SharedGroup { cursor_ms: req.cursor_ms, ..new_shared(&gid, code, self_member_id.clone()) });
    let mine = member_record_id(&self_member_id);
    let my_record = req.records.iter().filter(|r| r.id == mine).max_by_key(|r| r.version).map(parse::<MemberBody>).transpose()?;
    apply_records(state, &gid, req.records, false)?;
    // Being here undoes an earlier removal, and you may go by another name now. Compared with what the
    // server has, that is an edit, even though it was not made on this device.
    let index = shared_index(state, &gid)?;
    if let (Some(synced), Some(theirs)) = (state.shared_groups[index].synced.get_mut(&mine), my_record) {
        synced.hash = fingerprint(&json(&theirs)?);
    }
    state.shared_groups[index].joined.insert(self_member_id);
    let joined = state.groups.iter_mut().find(|g| g.id == gid).ok_or_else(|| bad("no group"))?;
    if !joined.member_ids.iter().any(|m| m == CURRENT_USER_ID) {
        joined.member_ids.push(CURRENT_USER_ID.to_string());
    }
    let joined = joined.clone();
    add_history(state, Some(&gid));
    state.activities.push(make_activity(
        ActivityType::MemberAdded, CURRENT_USER_ID, Some(gid), None, None,
        format!("You joined \"{}\"", joined.name), None, None,
    ));
    Ok(joined)
}
