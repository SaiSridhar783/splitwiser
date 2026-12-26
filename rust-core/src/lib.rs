pub mod activity;
pub mod analytics;
pub mod currency;
pub mod debts;
pub mod export;
pub mod itemized;
pub mod models;
pub mod recurrence;
pub mod sample_data;
pub mod service;
pub mod splits;
pub mod store;

pub use models::{
    CoreError, EngineCommand, EngineError, EngineResponse, ENGINE_VERSION,
};
pub use service::SplitwiseService;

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
    let response = execute_json_inner(data_dir, request_json);
    match serde_json::to_string(&response) {
        Ok(json) => json,
        Err(err) => format!(
            "{{\"ok\":false,\"data\":null,\"error\":{{\"code\":\"internal_error\",\"message\":\"{}\"}}}}",
            escape_json_minimal(&err.to_string())
        ),
    }
}

fn execute_json_inner(data_dir: &str, request_json: &str) -> EngineResponse {
    let command: EngineCommand = match serde_json::from_str(request_json) {
        Ok(cmd) => cmd,
        Err(err) => {
            return EngineResponse::err(&CoreError::InvalidJson(format!(
                "invalid command JSON: {err}"
            )));
        }
    };

    // Fast path for stateless health check so callers can ping even before choosing a dir.
    if matches!(command, EngineCommand::Ping) {
        return EngineResponse::ok(&models::PingResponse {
            version: ENGINE_VERSION.to_string(),
            status: "ok".to_string(),
        });
    }

    let mut service = match SplitwiseService::open(data_dir) {
        Ok(svc) => svc,
        Err(err) => return EngineResponse::err(&err),
    };

    match service.execute(command) {
        Ok(data) => EngineResponse::ok_value(data),
        Err(err) => EngineResponse::err(&err),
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
