//! The engine for the browser. It takes the same JSON commands as the Android app. A page has no
//! files, so the engine holds the state and the page saves it after every change.

use splitwise_core_engine::{execute_in, SplitwiseService};
use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub struct Engine(SplitwiseService);

#[wasm_bindgen]
impl Engine {
    /// Opens a saved state, or starts empty.
    #[wasm_bindgen(constructor)]
    pub fn new(state: Option<String>) -> Result<Engine, JsError> {
        SplitwiseService::in_memory(state.as_deref())
            .map(Engine)
            .map_err(|e| JsError::new(&e.to_string()))
    }

    pub fn execute(&mut self, request: &str) -> String {
        execute_in(&mut self.0, request)
    }

    /// Goes up with every change. Save [`Engine::state`] when it does.
    #[wasm_bindgen(getter)]
    pub fn revision(&self) -> u32 {
        self.0.revision()
    }

    pub fn state(&self) -> Result<String, JsError> {
        self.0.state_json().map_err(|e| JsError::new(&e.to_string()))
    }
}
