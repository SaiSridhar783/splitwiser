pub mod activity;
pub mod analytics;
pub mod budgets;
pub mod categorize;
pub mod currency;
pub mod debts;
pub mod export;
pub mod itemized;
pub mod models;
pub mod one_currency;
pub mod quickadd;
pub mod recurrence;
pub mod sample_data;
pub mod service;
pub mod share;
pub mod splits;
pub mod store;

pub use models::{
    CoreError, EngineCommand, EngineError, EngineResponse, ENGINE_VERSION,
};
pub use service::SplitwiseService;

use std::sync::{Mutex, PoisonError};

static COMMANDS: Mutex<()> = Mutex::new(());

/// Returns the semantic version of the pure-Rust Splitwise domain engine.
pub fn engine_version() -> &'static str {
    ENGINE_VERSION
}

/// Unified stateless JSON command entrypoint.
///
/// Opens the atomic JSON store at `data_dir`, parses `request_json` as an
/// `EngineCommand`, executes it, and returns a serialized `EngineResponse`.
/// Never panics on malformed JSON, invalid arguments, or storage errors.
pub fn execute_json(data_dir: &str, request_json: &str) -> String {
    let response = parse_command(request_json).map_or_else(
        |err| EngineResponse::err(&err),
        |command| {
            // Callers can ping before choosing a folder.
            if matches!(command, EngineCommand::Ping) {
                return EngineResponse::ok(&models::PingResponse {
                    version: ENGINE_VERSION.to_string(),
                    status: "ok".to_string(),
                });
            }
            // Each command reads the file, changes it and writes it back. Background sync and the screen
            // can ask at the same moment, so they take turns; otherwise the later write would undo the
            // earlier.
            let _turn = COMMANDS.lock().unwrap_or_else(PoisonError::into_inner);
            match SplitwiseService::open(data_dir) {
                Ok(mut service) => run(&mut service, command),
                Err(err) => EngineResponse::err(&err),
            }
        },
    );
    to_json(&response)
}

/// The same, on a service the caller already has open.
pub fn execute_in(service: &mut SplitwiseService, request_json: &str) -> String {
    let response = parse_command(request_json)
        .map_or_else(|err| EngineResponse::err(&err), |command| run(service, command));
    to_json(&response)
}

fn parse_command(request_json: &str) -> Result<EngineCommand, CoreError> {
    serde_json::from_str(request_json)
        .map_err(|err| CoreError::InvalidJson(format!("invalid command JSON: {err}")))
}

fn run(service: &mut SplitwiseService, command: EngineCommand) -> EngineResponse {
    match service.execute(command) {
        Ok(data) => EngineResponse::ok_value(data),
        Err(err) => EngineResponse::err(&err),
    }
}

fn to_json(response: &EngineResponse) -> String {
    match serde_json::to_string(response) {
        Ok(json) => json,
        Err(err) => format!(
            "{{\"ok\":false,\"data\":null,\"error\":{{\"code\":\"internal_error\",\"message\":\"{}\"}}}}",
            escape_json_minimal(&err.to_string())
        ),
    }
}

fn escape_json_minimal(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if c.is_control() => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}
