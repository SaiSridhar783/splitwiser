# rust-ffi (`libsplitwise_core`)

Thin JNI and C-ABI bridge around [`splitwise-core`](../rust-core) that compiles to `libsplitwise_core.so` (`cdylib`) and an `rlib` for host testing.

## Exported Interfaces

### Android JNI (`com.splitwiseclone.bridge.NativeBridge`)
- `Java_com_splitwiseclone_bridge_NativeBridge_executeCommand(dataDir: String, requestJson: String): String`
  - Executes a JSON command against the store at `dataDir` and returns the `EngineResponse` JSON envelope.
- `Java_com_splitwiseclone_bridge_NativeBridge_getEngineVersion(): String`
  - Returns the engine semantic version string (e.g. `"1.2.0"`).

### C ABI (`include/splitwise_core.h`)
- `char *splitwise_execute_json(const char *data_dir, const char *request_json);`
- `char *splitwise_get_engine_version(void);`
- `void splitwise_free_string(char *ptr);`

Every non-`NULL` `char *` returned by the C ABI must be freed exactly once with `splitwise_free_string`.

## Safety Guarantees
- All `rust-core` calls and string conversions across FFI are guarded by `std::panic::catch_unwind` so Rust panics return an `internal_error` JSON envelope instead of aborting the Android process.
- The root workspace `Cargo.toml` explicitly keeps `panic = "unwind"` in `[profile.release]` so `catch_unwind` remains effective in release builds.
- `NULL` pointers/strings and invalid UTF-8 inputs return structured JSON error envelopes (`invalid_input`).
- Any pending JVM exception raised during JNI string extraction is cleared before returning an error envelope.
- See [`../rust-core/CONTRACT.md`](../rust-core/CONTRACT.md) for the full JSON command and DTO specification.

## Prerequisites (Windows)
1. Install Rust via [rustup](https://rustup.rs/) (or `winget install Rustlang.Rustup`).
2. Install `cargo-ndk`:
   ```powershell
   cargo install cargo-ndk
   ```
3. Install the Android NDK (Side by side) via Android Studio SDK Manager or `sdkmanager "ndk;<version>"` and set `ANDROID_NDK_HOME` (the build script also auto-detects NDK under `ANDROID_HOME`, `ANDROID_SDK_ROOT`, or `%LOCALAPPDATA%\Android\Sdk\ndk`).
4. Install Rust Android targets (also done automatically by `build-android.ps1` unless `-SkipTargetInstall` is passed):
   ```powershell
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   ```

## Build for Android
From `rust-ffi\`:
```powershell
.\build-android.ps1
```
This compiles `arm64-v8a`, `armeabi-v7a`, and `x86_64` at API level 26 (`minSdk = 26`) in `release` mode and writes:
- `app/src/main/jniLibs/arm64-v8a/libsplitwise_core.so`
- `app/src/main/jniLibs/armeabi-v7a/libsplitwise_core.so`
- `app/src/main/jniLibs/x86_64/libsplitwise_core.so`

The compiled engine contains the paths of the computer that built it, user name included. For an APK that others get, set this first:
```powershell
$env:RUSTFLAGS = "--remap-path-prefix=$HOME=/build"
```

Useful flags:
```powershell
.\build-android.ps1 -Profile debug -Abis arm64-v8a,x86_64
.\build-android.ps1 -Platform 26 -SkipTargetInstall
```

## Run Host Unit Tests
From `.\`:
```powershell
cargo test -p splitwise-ffi
```
This tests the safe JSON wrapper, error envelope escaping, panic catching, engine version export, and C-ABI pointer/null/UTF-8 handling directly on the host without requiring a JVM or Android device.
