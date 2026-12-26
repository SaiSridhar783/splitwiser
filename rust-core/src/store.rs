use crate::currency::default_fx_rates;
use crate::models::{
    now_rfc3339, AppSettings, AppState, CoreError, User, CURRENT_SCHEMA_VERSION, CURRENT_USER_ID,
};
use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};
use uuid::Uuid;

pub const STATE_FILENAME: &str = "splitwise_state.json";

#[derive(Debug, Clone)]
pub struct JsonStore {
    data_dir: PathBuf,
}

impl JsonStore {
    pub fn open(data_dir: impl Into<PathBuf>) -> Result<Self, CoreError> {
        let dir = data_dir.into();
        if dir.as_os_str().is_empty() {
            return Err(CoreError::Storage("data_dir cannot be empty".to_string()));
        }
        fs::create_dir_all(&dir).map_err(|e| {
            CoreError::Storage(format!(
                "failed to create data directory '{}': {e}",
                dir.display()
            ))
        })?;
        Ok(Self { data_dir: dir })
    }

    pub fn data_dir(&self) -> &Path {
        &self.data_dir
    }

    pub fn state_path(&self) -> PathBuf {
        self.data_dir.join(STATE_FILENAME)
    }

    pub fn load_or_init(&self) -> Result<AppState, CoreError> {
        let path = self.state_path();
        if !path.exists() {
            let state = empty_state();
            self.save_atomic(&state)?;
            return Ok(state);
        }

        let content = fs::read_to_string(&path).map_err(|e| {
            CoreError::Storage(format!("failed to read state '{}': {e}", path.display()))
        })?;
        parse_state(&content, &path.display().to_string())
    }

    pub fn save_atomic(&self, state: &AppState) -> Result<(), CoreError> {
        fs::create_dir_all(&self.data_dir).map_err(|e| {
            CoreError::Storage(format!(
                "failed to ensure data directory '{}': {e}",
                self.data_dir.display()
            ))
        })?;

        let serialized = serde_json::to_vec_pretty(state)
            .map_err(|e| CoreError::Storage(format!("failed to serialize state: {e}")))?;

        let target_path = self.state_path();
        let tmp_name = format!(".splitwise_state.{}.tmp", Uuid::new_v4().simple());
        let tmp_path = self.data_dir.join(tmp_name);

        let write_result = (|| -> Result<(), CoreError> {
            let mut file = File::create(&tmp_path).map_err(|e| {
                CoreError::Storage(format!(
                    "failed to create temp file '{}': {e}",
                    tmp_path.display()
                ))
            })?;
            file.write_all(&serialized).map_err(|e| {
                CoreError::Storage(format!(
                    "failed to write temp file '{}': {e}",
                    tmp_path.display()
                ))
            })?;
            file.sync_all().map_err(|e| {
                CoreError::Storage(format!(
                    "failed to fsync temp file '{}': {e}",
                    tmp_path.display()
                ))
            })?;
            drop(file);

            fs::rename(&tmp_path, &target_path).map_err(|e| {
                CoreError::Storage(format!(
                    "failed to atomically replace '{}': {e}",
                    target_path.display()
                ))
            })?;
            Ok(())
        })();

        if write_result.is_err() {
            let _ = fs::remove_file(&tmp_path);
            return write_result;
        }

        // Best-effort directory fsync on Unix platforms so the rename entry is durable.
        #[cfg(unix)]
        {
            if let Ok(dir_file) = File::open(&self.data_dir) {
                let _ = dir_file.sync_all();
            }
        }

        Ok(())
    }
}

pub fn parse_state(content: &str, source: &str) -> Result<AppState, CoreError> {
    let state: AppState = serde_json::from_str(content)
        .map_err(|e| CoreError::Storage(format!("corrupt state JSON at '{source}': {e}")))?;
    if state.schema_version != CURRENT_SCHEMA_VERSION {
        return Err(CoreError::Storage(format!(
            "unsupported state schema_version {} (expected {CURRENT_SCHEMA_VERSION})",
            state.schema_version
        )));
    }
    Ok(state)
}

pub fn empty_state() -> AppState {
    let ts = now_rfc3339();
    AppState {
        schema_version: CURRENT_SCHEMA_VERSION,
        users: vec![User {
            id: CURRENT_USER_ID.to_string(),
            name: "You".to_string(),
            email: None,
            phone: None,
            upi_id: None,
            avatar_color: "#1CC29F".to_string(),
            is_current_user: true,
            created_at: ts,
        }],
        groups: Vec::new(),
        expenses: Vec::new(),
        settlements: Vec::new(),
        recurring_rules: Vec::new(),
        activities: Vec::new(),
        settings: AppSettings::default(),
        fx_rates: default_fx_rates(),
        budgets: Vec::new(),
        shared_groups: Vec::new(),
        account_id: None,
        leaving: Default::default(),
    }
}
