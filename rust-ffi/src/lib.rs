//! JNI and C-ABI bridge exposing `splitwise-core` as `libsplitwise_core`.
//!
//! All entrypoints catch Rust panics (`std::panic::catch_unwind`) and validate
//! NULL inputs and UTF-8 encoding so native failures surface as structured JSON
//! error envelopes instead of aborting the host process.

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use serde_json::{json, Value};
use std::any::Any;
use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;

const FALLBACK_INTERNAL_ERROR_JSON: &str =
    r#"{"ok":false,"data":null,"error":{"code":"internal_error","message":"Native bridge encountered an unrecoverable error"}}"#;
const FALLBACK_VERSION: &str = env!("CARGO_PKG_VERSION");

/// Execute a JSON command against `splitwise-core` with panic protection.
///
/// Guarantees a valid JSON `EngineResponse` string is returned even if the
/// underlying engine panics.
pub fn execute_json_safe(data_dir: &str, request_json: &str) -> String {
    execute_with_panic_guard(|| splitwise_core_engine::execute_json(data_dir, request_json))
}

/// Return the semantic version of the underlying `splitwise-core` engine,
/// falling back to this crate's package version if a panic occurs.
pub fn engine_version_safe() -> String {
    match catch_unwind(AssertUnwindSafe(|| {
        splitwise_core_engine::engine_version().to_owned()
    })) {
        Ok(version) => version,
        Err(_) => FALLBACK_VERSION.to_owned(),
    }
}

/// Build a JSON-escaped `EngineResponse` error envelope matching `rust-core/CONTRACT.md`.
pub fn error_json(code: &str, message: &str) -> String {
    match catch_unwind(AssertUnwindSafe(|| {
        json!({
            "ok": false,
            "data": Value::Null,
            "error": {
                "code": code,
                "message": message,
            }
        })
        .to_string()
    })) {
        Ok(serialized) => serialized,
        Err(_) => FALLBACK_INTERNAL_ERROR_JSON.to_owned(),
    }
}

fn execute_with_panic_guard<F>(op: F) -> String
where
    F: FnOnce() -> String,
{
    match catch_unwind(AssertUnwindSafe(op)) {
        Ok(response) => response,
        Err(payload) => error_json(
            "internal_error",
            &format!(
                "Native engine panicked: {}",
                extract_panic_message(payload.as_ref())
            ),
        ),
    }
}

fn extract_panic_message(payload: &(dyn Any + Send)) -> String {
    if let Some(msg) = payload.downcast_ref::<&str>() {
        (*msg).to_owned()
    } else if let Some(msg) = payload.downcast_ref::<String>() {
        msg.clone()
    } else {
        "unknown panic payload".to_owned()
    }
}

fn clear_pending_exception(env: &mut JNIEnv<'_>) {
    if let Ok(true) = env.exception_check() {
        let _ = env.exception_clear();
    }
}

fn jstring_to_rust(
    env: &mut JNIEnv<'_>,
    s: &JString<'_>,
    arg_name: &str,
) -> Result<String, String> {
    if s.is_null() {
        return Err(format!("Argument '{arg_name}' is null"));
    }

    let decoded = match env.get_string(s) {
        Ok(java_str) => catch_unwind(AssertUnwindSafe(|| String::from(java_str))).map_err(
            |payload| {
                format!(
                    "Failed to decode JNI string '{arg_name}': {}",
                    extract_panic_message(payload.as_ref())
                )
            },
        ),
        Err(err) => Err(format!("Failed to read JNI string '{arg_name}': {err}")),
    };

    if decoded.is_err() {
        clear_pending_exception(env);
    }

    decoded
}

fn json_response_to_jstring(env: &mut JNIEnv<'_>, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => {
            clear_pending_exception(env);
            match env.new_string(FALLBACK_INTERNAL_ERROR_JSON) {
                Ok(fallback) => fallback.into_raw(),
                Err(_) => ptr::null_mut(),
            }
        }
    }
}

fn raw_string_to_jstring(env: &mut JNIEnv<'_>, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(jstr) => jstr.into_raw(),
        Err(_) => {
            clear_pending_exception(env);
            if value != FALLBACK_VERSION {
                if let Ok(fallback) = env.new_string(FALLBACK_VERSION) {
                    return fallback.into_raw();
                }
                clear_pending_exception(env);
            }
            ptr::null_mut()
        }
    }
}

fn c_str_to_rust<'a>(ptr: *const c_char, arg_name: &str) -> Result<&'a str, String> {
    if ptr.is_null() {
        return Err(format!("Argument '{arg_name}' is NULL"));
    }
    // SAFETY: The C-ABI caller must pass a valid NUL-terminated C string that
    // remains live and immutable for the duration of this call.
    let c_str = unsafe { CStr::from_ptr(ptr) };
    c_str
        .to_str()
        .map_err(|err| format!("Argument '{arg_name}' contains invalid UTF-8: {err}"))
}

fn string_to_c_string_or_fallback(value: String, fallback: &str) -> *mut c_char {
    match CString::new(value) {
        Ok(cstr) => cstr.into_raw(),
        Err(_) => match CString::new(fallback) {
            Ok(cstr) => cstr.into_raw(),
            Err(_) => ptr::null_mut(),
        },
    }
}

/// JNI entrypoint for `com.splitwiseclone.bridge.NativeBridge.executeCommand(String, String): String`.
#[no_mangle]
#[allow(non_snake_case)]
pub extern "system" fn Java_com_splitwiseclone_bridge_NativeBridge_executeCommand<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    data_dir: JString<'local>,
    request_json: JString<'local>,
) -> jstring {
    let dir = match jstring_to_rust(&mut env, &data_dir, "dataDir") {
        Ok(value) => value,
        Err(message) => {
            let err = error_json("invalid_input", &message);
            return json_response_to_jstring(&mut env, &err);
        }
    };

    let req = match jstring_to_rust(&mut env, &request_json, "requestJson") {
        Ok(value) => value,
        Err(message) => {
            let err = error_json("invalid_input", &message);
            return json_response_to_jstring(&mut env, &err);
        }
    };

    let response = execute_json_safe(&dir, &req);
    json_response_to_jstring(&mut env, &response)
}

/// JNI entrypoint for `com.splitwiseclone.bridge.NativeBridge.getEngineVersion(): String`.
#[no_mangle]
#[allow(non_snake_case)]
pub extern "system" fn Java_com_splitwiseclone_bridge_NativeBridge_getEngineVersion<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    let version = engine_version_safe();
    raw_string_to_jstring(&mut env, &version)
}

/// C-ABI entrypoint matching `include/splitwise_core.h`.
///
/// The caller must release any non-NULL returned pointer using `splitwise_free_string`.
#[no_mangle]
pub extern "C" fn splitwise_execute_json(
    data_dir: *const c_char,
    request_json: *const c_char,
) -> *mut c_char {
    let response = match catch_unwind(AssertUnwindSafe(|| {
        let dir = match c_str_to_rust(data_dir, "data_dir") {
            Ok(value) => value,
            Err(message) => return error_json("invalid_input", &message),
        };
        let req = match c_str_to_rust(request_json, "request_json") {
            Ok(value) => value,
            Err(message) => return error_json("invalid_input", &message),
        };
        execute_json_safe(dir, req)
    })) {
        Ok(json_str) => json_str,
        Err(payload) => error_json(
            "internal_error",
            &format!(
                "Native bridge panicked: {}",
                extract_panic_message(payload.as_ref())
            ),
        ),
    };

    string_to_c_string_or_fallback(response, FALLBACK_INTERNAL_ERROR_JSON)
}

/// C-ABI entrypoint returning the semantic engine version string.
///
/// The caller must release any non-NULL returned pointer using `splitwise_free_string`.
#[no_mangle]
pub extern "C" fn splitwise_get_engine_version() -> *mut c_char {
    let version = engine_version_safe();
    string_to_c_string_or_fallback(version, FALLBACK_VERSION)
}

/// Frees a NUL-terminated string previously allocated by this library.
///
/// Passing NULL is a safe no-op.
#[no_mangle]
pub extern "C" fn splitwise_free_string(ptr: *mut c_char) {
    if ptr.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: `ptr` must originate from `CString::into_raw` returned by
        // `splitwise_execute_json` or `splitwise_get_engine_version`, and be
        // freed at most once.
        unsafe {
            let _ = CString::from_raw(ptr);
        }
    }));
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::ffi::CStr;
    use std::fs;
    use std::panic::panic_any;

    fn parse_response(raw: &str) -> Value {
        serde_json::from_str(raw).expect("response must be valid JSON")
    }

    #[test]
    fn error_json_escapes_special_and_nul_characters() {
        let msg = "line1\n\"quoted\" \\ slash \0 nul";
        let raw = error_json("invalid_input", msg);
        let parsed = parse_response(&raw);
        assert_eq!(parsed["ok"], Value::Bool(false));
        assert!(parsed["data"].is_null());
        assert_eq!(parsed["error"]["code"], "invalid_input");
        assert_eq!(parsed["error"]["message"], msg);
        assert!(CString::new(raw).is_ok());
    }

    #[test]
    fn panic_guard_catches_str_string_and_unknown_payloads() {
        let r1 = parse_response(&execute_with_panic_guard(|| panic!("boom-str")));
        assert_eq!(r1["ok"], Value::Bool(false));
        assert!(r1["data"].is_null());
        assert_eq!(r1["error"]["code"], "internal_error");
        assert!(r1["error"]["message"]
            .as_str()
            .expect("message string")
            .contains("boom-str"));

        let r2 = parse_response(&execute_with_panic_guard(|| {
            panic!("{}", "boom-string".to_owned());
        }));
        assert_eq!(r2["error"]["code"], "internal_error");
        assert!(r2["error"]["message"]
            .as_str()
            .expect("message string")
            .contains("boom-string"));

        let r3 = parse_response(&execute_with_panic_guard(|| panic_any(42_i32)));
        assert_eq!(r3["error"]["code"], "internal_error");
        assert!(r3["error"]["message"]
            .as_str()
            .expect("message string")
            .contains("unknown panic payload"));
    }

    #[test]
    fn c_abi_handles_null_and_invalid_utf8_inputs() {
        let ptr_null_dir = splitwise_execute_json(ptr::null(), c_literal("{}").as_ptr());
        let resp_null_dir = take_c_string(ptr_null_dir);
        let parsed_null_dir = parse_response(&resp_null_dir);
        assert_eq!(parsed_null_dir["ok"], Value::Bool(false));
        assert_eq!(parsed_null_dir["error"]["code"], "invalid_input");

        let ptr_null_req = splitwise_execute_json(c_literal(".").as_ptr(), ptr::null());
        let resp_null_req = take_c_string(ptr_null_req);
        let parsed_null_req = parse_response(&resp_null_req);
        assert_eq!(parsed_null_req["ok"], Value::Bool(false));
        assert_eq!(parsed_null_req["error"]["code"], "invalid_input");

        let invalid_utf8: [u8; 3] = [0xFF, 0xFE, 0x00];
        let ptr_bad_utf8 = splitwise_execute_json(
            invalid_utf8.as_ptr().cast::<c_char>(),
            c_literal("{}").as_ptr(),
        );
        let resp_bad_utf8 = take_c_string(ptr_bad_utf8);
        let parsed_bad_utf8 = parse_response(&resp_bad_utf8);
        assert_eq!(parsed_bad_utf8["ok"], Value::Bool(false));
        assert_eq!(parsed_bad_utf8["error"]["code"], "invalid_input");
    }

    #[test]
    fn c_abi_version_and_free_null_are_safe() {
        splitwise_free_string(ptr::null_mut());
        let ver_ptr = splitwise_get_engine_version();
        let ver = take_c_string(ver_ptr);
        assert_eq!(ver, splitwise_core_engine::engine_version());
        assert_eq!(ver, "1.2.0");
    }

    #[test]
    fn execute_json_safe_forwards_invalid_json_error() {
        let dir = std::env::temp_dir().join("splitwise_ffi_test_invalid_json");
        let _ = fs::remove_dir_all(&dir);
        let dir_str = dir.to_string_lossy().into_owned();
        let resp = parse_response(&execute_json_safe(&dir_str, "{not-valid-json"));
        let _ = fs::remove_dir_all(&dir);
        assert_eq!(resp["ok"], Value::Bool(false));
        assert!(resp["data"].is_null());
        assert_eq!(resp["error"]["code"], "invalid_json");
    }

    fn c_literal(s: &str) -> CString {
        CString::new(s).expect("valid C string literal")
    }

    fn take_c_string(ptr: *mut c_char) -> String {
        assert!(!ptr.is_null(), "expected non-NULL C string");
        let out = unsafe { CStr::from_ptr(ptr) }
            .to_str()
            .expect("valid UTF-8 C string")
            .to_owned();
        splitwise_free_string(ptr);
        out
    }
}
