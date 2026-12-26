//! Groups shared between phones.
//!
//! A shared group is a set of small records (the group, its members, each expense, each payment)
//! kept on a server under a secret code. Every phone keeps a full copy and works offline; this
//! module works out which records changed here and merges the ones that changed elsewhere. It does
//! no networking.
//!
//! On every phone the owner is `u_self`, so ids are translated on the way out and in: in a shared
//! group each person has one id everybody agrees on, and [`SharedGroup::self_member_id`] says which
//! of them is you.

use crate::activity::{expense_user_net_impact, make_activity, settlement_user_net_impact};
use crate::currency::format_minor_amount;
use crate::export::validate_state_integrity;
use crate::models::*;
use crate::service::AVATAR_PALETTE;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use uuid::Uuid;

/// No vowels, and no letters that look like digits, so codes are easy to read out and spell nothing.
const CODE_ALPHABET: &[u8] = b"23456789BCDFGHJKLMNPQRSTVWXYZ";
const CODE_LENGTH: usize = 24;
const MAX_BODY_BYTES: usize = 100_000;
const GROUP_RECORD: &str = "group";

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

/// Everything in the group as it should look on the server.
fn current_records(state: &AppState, shared: &SharedGroup) -> Result<Vec<(String, SharedRecordKind, String)>, CoreError> {
    let gid = shared.group_id.as_str();
    let me = shared.self_member_id.as_str();
    let group = state.groups.iter().find(|g| g.id == gid)
        .ok_or_else(|| CoreError::NotFound(format!("group '{gid}' not found")))?;
    let mut out = vec![(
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
        out.push((member_record_id(&id), SharedRecordKind::Member, json(&body)?));
    }

    for e in state.expenses.iter().filter(|e| e.group_id.as_deref() == Some(gid)) {
        let mut e = map_expense(e.clone(), |id| to_shared(id, me));
        // Photos stay on the phone that took them, and only the phone with the rule repeats it.
        e.receipt_uri = None;
        e.recurring_rule_id = None;
        out.push((e.id.clone(), SharedRecordKind::Expense, json(&e)?));
    }
    for s in state.settlements.iter().filter(|s| s.group_id.as_deref() == Some(gid)) {
        let mut s = s.clone();
        s.from_user_id = to_shared(&s.from_user_id, me);
        s.to_user_id = to_shared(&s.to_user_id, me);
        out.push((s.id.clone(), SharedRecordKind::Settlement, json(&s)?));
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
    for (id, kind, body) in records {
        let hash = fingerprint(&body);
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
        if shared.pending.get(&pushed.id).is_some_and(|p| p.version == pushed.version) {
            if let Some(version) = shared.pending.remove(&pushed.id) {
                shared.synced.insert(pushed.id.clone(), version);
            }
        }
    }
    Ok(())
}

/// Merges records from the server. The newest version of each record wins; anything malformed is
/// skipped so one bad record cannot block a group. Returns whether anything visible changed.
pub fn apply_records(state: &mut AppState, group_id: &str, mut records: Vec<SharedRecord>, announce: bool) -> Result<bool, CoreError> {
    let index = shared_index(state, group_id)?;
    records.sort_by_key(|r| (r.kind, r.version));
    let mut changed = false;
    let mut merged = BTreeSet::new();
    for record in records {
        let shared = &state.shared_groups[index];
        if shared.synced.get(&record.id).is_some_and(|s| record.version <= s.version)
            || shared.pending.get(&record.id).is_some_and(|p| record.version < p.version)
        {
            continue;
        }
        let before = state.clone();
        let applied = apply_one(state, index, &record, announce).and_then(|c| validate_state_integrity(state).map(|()| c));
        match applied {
            Ok(did_change) => changed |= did_change,
            Err(_) => *state = before,
        }
        // A skipped record is remembered too, and stays skipped until someone sends a newer version.
        let shared = &mut state.shared_groups[index];
        shared.pending.remove(&record.id);
        shared.synced.insert(record.id.clone(), RecordVersion { version: record.version, hash: String::new() });
        merged.insert(record.id);
    }
    // Remember each one in the form this phone would send, so that it does not look like an edit made here.
    for (id, _, body) in current_records(state, &state.shared_groups[index])? {
        if merged.contains(&id) {
            if let Some(synced) = state.shared_groups[index].synced.get_mut(&id) {
                synced.hash = fingerprint(&body);
            }
        }
    }
    Ok(changed)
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

fn apply_one(state: &mut AppState, index: usize, record: &SharedRecord, announce: bool) -> Result<bool, CoreError> {
    let gid = state.shared_groups[index].group_id.clone();
    let me = state.shared_groups[index].self_member_id.clone();
    let actor = to_local(&record.by, &me);
    let actor_name = |state: &AppState| {
        state.users.iter().find(|u| u.id == actor)
            .map_or_else(|| "Someone".to_string(), |u| if u.is_current_user { "You".to_string() } else { u.name.clone() })
    };
    match record.kind {
        SharedRecordKind::Group => {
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
            if body.id != record.id || expense_people(&body).contains(CURRENT_USER_ID) {
                return Err(bad("invalid ids"));
            }
            let mut e = map_expense(body, |id| to_local(id, &me));
            e.group_id = Some(gid.clone());
            e.receipt_uri = None;
            e.recurring_rule_id = None;
            ensure_people(state, &gid, expense_people(&e));
            let old = state.expenses.iter().position(|x| x.id == e.id);
            let verb = match old.map(|i| &state.expenses[i]) {
                Some(x) if x.group_id.as_deref() != Some(gid.as_str()) => return Err(bad("an id from outside the group")),
                Some(x) => {
                    e.receipt_uri = x.receipt_uri.clone();
                    e.recurring_rule_id = x.recurring_rule_id.clone();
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
                    verb.0, actor.clone(), Some(gid), Some(e.id.clone()), None,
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
            if s.id != record.id || s.from_user_id == CURRENT_USER_ID || s.to_user_id == CURRENT_USER_ID {
                return Err(bad("invalid ids"));
            }
            s.from_user_id = to_local(&s.from_user_id, &me);
            s.to_user_id = to_local(&s.to_user_id, &me);
            s.group_id = Some(gid.clone());
            ensure_people(state, &gid, BTreeSet::from([s.from_user_id.clone(), s.to_user_id.clone()]));
            let old = state.settlements.iter().position(|x| x.id == s.id);
            let kind = match old.map(|i| &state.settlements[i]) {
                Some(x) if x.group_id.as_deref() != Some(gid.as_str()) => return Err(bad("an id from outside the group")),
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
                    kind, actor.clone(), Some(gid), None, Some(s.id.clone()), summary,
                    Some(s.currency.clone()), Some(settlement_user_net_impact(&s, CURRENT_USER_ID)),
                ));
            }
            match old {
                Some(i) => state.settlements[i] = s,
                None => state.settlements.push(s),
            }
            Ok(true)
        }
    }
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
                u.name = body.name.trim().to_string();
                u.upi_id = body.upi_id.clone();
                u.avatar_color = body.avatar_color.clone();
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
fn ensure_people(state: &mut AppState, group_id: &str, ids: BTreeSet<String>) {
    for id in ids {
        if !state.users.iter().any(|u| u.id == id) {
            state.users.push(new_person(&id, "Someone", None, "#8E44AD"));
            if let Some(group) = state.groups.iter_mut().find(|g| g.id == group_id) {
                group.member_ids.push(id);
            }
        }
    }
}

/// The id you already go by in another shared group, so friends see one of you and not two.
fn my_shared_id(state: &AppState) -> String {
    state.shared_groups.first()
        .map_or_else(|| format!("u_{}", Uuid::new_v4().simple()), |s| s.self_member_id.clone())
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
    let shared = SharedGroup {
        group_id: req.group_id.clone(),
        code: new_code(),
        self_member_id: my_shared_id(state),
        cursor_ms: 0,
        joined: BTreeSet::new(),
        synced: Default::default(),
        pending: Default::default(),
    };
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
    state.shared_groups.push(SharedGroup {
        group_id: gid.clone(),
        code,
        self_member_id: self_member_id.clone(),
        cursor_ms: req.cursor_ms,
        joined: BTreeSet::new(),
        synced: Default::default(),
        pending: Default::default(),
    });
    apply_records(state, &gid, req.records, false)?;
    // Being here undoes an earlier removal. The others do not know yet, so your own record has to be
    // sent even though nothing in it was edited on this phone.
    let index = shared_index(state, &gid)?;
    if let Some(mine) = state.shared_groups[index].synced.get_mut(&member_record_id(&self_member_id)) {
        mine.hash.clear();
    }
    state.shared_groups[index].joined.insert(self_member_id);
    let joined = state.groups.iter_mut().find(|g| g.id == gid).ok_or_else(|| bad("no group"))?;
    if !joined.member_ids.iter().any(|m| m == CURRENT_USER_ID) {
        joined.member_ids.push(CURRENT_USER_ID.to_string());
    }
    let joined = joined.clone();
    state.activities.push(make_activity(
        ActivityType::MemberAdded, CURRENT_USER_ID, Some(gid), None, None,
        format!("You joined \"{}\"", joined.name), None, None,
    ));
    Ok(joined)
}
