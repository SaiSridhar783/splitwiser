use serde_json::{json, Value};
use splitwise_core_engine::execute_json;
use splitwise_core_engine::export::csv_escape;
use std::path::PathBuf;
use uuid::Uuid;

fn temp_data_dir() -> PathBuf {
    let dir = std::env::temp_dir().join(format!("splitwise_test_{}", Uuid::new_v4().simple()));
    std::fs::create_dir_all(&dir).expect("create temp test dir");
    dir
}

fn call(dir: &PathBuf, req: Value) -> Value {
    let dir_str = dir.to_str().expect("utf8 path");
    let raw = execute_json(dir_str, &req.to_string());
    serde_json::from_str(&raw).expect("valid EngineResponse JSON")
}

#[test]
fn end_to_end_json_commands_persistence_backup_and_csv() {
    let dir = temp_data_dir();

    // Ping (unit command without payload)
    let ping = call(&dir, json!({ "cmd": "ping" }));
    assert_eq!(ping["ok"], true);
    assert_eq!(ping["data"]["status"], "ok");

    // Load sample data
    let boot = call(&dir, json!({ "cmd": "load_sample_data" }));
    assert_eq!(boot["ok"], true);
    assert_eq!(boot["data"]["friends"].as_array().expect("friends").len(), 4);
    assert_eq!(boot["data"]["groups"].as_array().expect("groups").len(), 4);

    // Invalid unit command with object payload fails cleanly with invalid_json
    let bad = call(&dir, json!({ "cmd": "list_friends", "payload": {} }));
    assert_eq!(bad["ok"], false);
    assert_eq!(bad["error"]["code"], "invalid_json");

    // Add friend, create group, add multi-payer expense, comment, delete & restore
    let friend = call(
        &dir,
        json!({
            "cmd": "add_friend",
            "payload": { "name": "Sam Lee", "email": "sam@example.com", "upi_id": "sam@upi" }
        }),
    );
    assert_eq!(friend["ok"], true);
    let sam_id = friend["data"]["id"].as_str().expect("sam id").to_string();

    let group = call(
        &dir,
        json!({
            "cmd": "create_group",
            "payload": {
                "name": "Road Trip",
                "group_type": "trip",
                "member_ids": ["u_self", sam_id],
                "simplify_debts": true,
                "default_currency": "USD"
            }
        }),
    );
    assert_eq!(group["ok"], true);
    let gid = group["data"]["id"].as_str().expect("group id").to_string();

    let exp = call(
        &dir,
        json!({
            "cmd": "add_expense",
            "payload": {
                "group_id": gid,
                "description": "Gas & Snacks, Hwy 1",
                "total_minor": 1000,
                "currency": "USD",
                "category": "fuel",
                "date": "2026-12-20",
                "notes": "=SUM(A1:A2)",
                "payers": [
                    { "user_id": "u_self", "paid_minor": 700 },
                    { "user_id": sam_id, "paid_minor": 300 }
                ],
                "split_input": {
                    "mode": "equal",
                    "participant_ids": ["u_self", sam_id]
                }
            }
        }),
    );
    assert_eq!(exp["ok"], true);
    let eid = exp["data"]["id"].as_str().expect("expense id").to_string();

    // Soft-delete -> balance becomes 0 -> restore -> balance returns to +200
    let del = call(&dir, json!({ "cmd": "delete_expense", "payload": { "id": eid } }));
    assert_eq!(del["ok"], true);
    assert_eq!(del["data"]["is_deleted"], true);

    let g_after_del = call(&dir, json!({ "cmd": "get_group_detail", "payload": { "id": gid } }));
    assert!(g_after_del["data"]["active_debts"].as_array().expect("debts").is_empty());

    let res = call(&dir, json!({ "cmd": "restore_expense", "payload": { "id": eid } }));
    assert_eq!(res["ok"], true);
    assert_eq!(res["data"]["is_deleted"], false);

    // Comment add & delete
    let cmt = call(
        &dir,
        json!({ "cmd": "add_comment", "payload": { "expense_id": eid, "body": "Paid at Shell" } }),
    );
    assert_eq!(cmt["ok"], true);
    let cid = cmt["data"]["id"].as_str().expect("comment id").to_string();
    let del_cmt = call(
        &dir,
        json!({ "cmd": "delete_comment", "payload": { "expense_id": eid, "comment_id": cid } }),
    );
    assert_eq!(del_cmt["ok"], true);

    // Guard rail: cannot remove member with unsettled balance
    let bad_rm = call(
        &dir,
        json!({ "cmd": "remove_group_member", "payload": { "group_id": gid, "user_id": sam_id } }),
    );
    assert_eq!(bad_rm["ok"], false);
    assert_eq!(bad_rm["error"]["code"], "conflict");

    // Settle full balance (Sam owes u_self 200) -> removal now succeeds
    let st = call(
        &dir,
        json!({
            "cmd": "record_settlement",
            "payload": {
                "group_id": gid,
                "from_user_id": sam_id,
                "to_user_id": "u_self",
                "amount_minor": 200,
                "currency": "USD",
                "payment_method": "upi",
                "date": "2026-12-21",
                "note": "Settled!"
            }
        }),
    );
    assert_eq!(st["ok"], true);
    let ok_rm = call(
        &dir,
        json!({ "cmd": "remove_group_member", "payload": { "group_id": gid, "user_id": sam_id } }),
    );
    assert_eq!(ok_rm["ok"], true);

    // Recurring generation posts due expenses from sample data
    let rec = call(
        &dir,
        json!({ "cmd": "generate_due_recurring", "payload": { "today_date": "2026-12-25" } }),
    );
    assert_eq!(rec["ok"], true);
    assert!(!rec["data"]["generated_expenses"].as_array().expect("gen").is_empty());

    // Insights & CSV quoting/formula protection
    let insights = call(
        &dir,
        json!({ "cmd": "get_insights", "payload": { "currency": "USD" } }),
    );
    assert_eq!(insights["ok"], true);
    assert!(insights["data"]["total_spent_minor"].as_i64().expect("total") > 0);

    let csv = call(
        &dir,
        json!({ "cmd": "export_csv", "payload": { "include_deleted": true } }),
    );
    assert_eq!(csv["ok"], true);
    let csv_text = csv["data"]["content"].as_str().expect("csv content");
    assert!(csv_text.contains("\"Gas & Snacks, Hwy 1\""));
    assert!(csv_text.contains("'=SUM(A1:A2)"));

    // Backup export -> reset -> restore round-trip
    let backup = call(&dir, json!({ "cmd": "export_backup_json" }));
    assert_eq!(backup["ok"], true);
    let backup_str = backup["data"]["content"].as_str().expect("backup").to_string();

    let reset = call(&dir, json!({ "cmd": "reset_all_data" }));
    assert_eq!(reset["ok"], true);
    assert!(reset["data"]["groups"].as_array().expect("empty groups").is_empty());

    let imported = call(
        &dir,
        json!({ "cmd": "import_backup_json", "payload": { "json_content": backup_str } }),
    );
    assert_eq!(imported["ok"], true);
    assert_eq!(imported["data"]["friends"].as_array().expect("friends").len(), 5);

    // Reject corrupt backup
    let bad_imp = call(
        &dir,
        json!({ "cmd": "import_backup_json", "payload": { "json_content": "{\"schema_version\":99}" } }),
    );
    assert_eq!(bad_imp["ok"], false);
    assert_eq!(bad_imp["error"]["code"], "import_error");

    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn csv_escape_handles_quotes_commas_newlines_and_formulas() {
    assert_eq!(csv_escape("simple"), "simple");
    assert_eq!(csv_escape("a, b"), "\"a, b\"");
    assert_eq!(csv_escape("say \"hi\""), "\"say \"\"hi\"\"\"");
    assert_eq!(csv_escape("line1\nline2"), "\"line1\nline2\"");
    assert_eq!(csv_escape("=1+1"), "'=1+1");
    assert_eq!(csv_escape("+cmd"), "'+cmd");
}
