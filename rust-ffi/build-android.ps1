<#
.SYNOPSIS
    Cross-compiles `splitwise_core` (rust-ffi) for Android ABIs using cargo-ndk.

.DESCRIPTION
    Builds `libsplitwise_core.so` for arm64-v8a, armeabi-v7a, and x86_64 and
    outputs them directly into `app/src/main/jniLibs/<abi>/libsplitwise_core.so`
    so Gradle packages them automatically into the APK/AAB.

.PARAMETER Profile
    Cargo build profile: "release" (default) or "debug".

.PARAMETER Platform
    Android API level passed to `cargo ndk --platform` (should match app minSdk;
    default is 26).

.PARAMETER Abis
    Target Android ABIs to compile. Default: arm64-v8a, armeabi-v7a, x86_64.

.PARAMETER OutputDir
    Destination jniLibs directory. Default: ..\app\src\main\jniLibs relative to
    this script.

.PARAMETER SkipTargetInstall
    Fail instead of automatically invoking `rustup target add` when a Rust
    Android target is missing.

.EXAMPLE
    .\build-android.ps1
    .\build-android.ps1 -Profile debug -Abis arm64-v8a,x86_64
#>
[CmdletBinding()]
param(
    [ValidateSet("debug", "release")]
    [string]$Profile = "release",

    [ValidateRange(21, 36)]
    [int]$Platform = 26,

    [ValidateSet("arm64-v8a", "armeabi-v7a", "x86_64", "x86")]
    [string[]]$Abis = @("arm64-v8a", "armeabi-v7a", "x86_64"),

    [string]$OutputDir = "",

    [switch]$SkipTargetInstall
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$AbiToRustTarget = @{
    "arm64-v8a"   = "aarch64-linux-android"
    "armeabi-v7a" = "armv7-linux-androideabi"
    "x86_64"      = "x86_64-linux-android"
    "x86"         = "i686-linux-android"
}

function Require-Command {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$InstallHint
    )
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Required tool '$Name' was not found on PATH. $InstallHint"
    }
}

function Resolve-AndroidNdk {
    foreach ($varName in @("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME")) {
        $candidate = [Environment]::GetEnvironmentVariable($varName)
        if (-not [string]::IsNullOrWhiteSpace($candidate) -and (Test-Path -LiteralPath $candidate)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }

    $sdkRoots = @()
    foreach ($sdkVar in @("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
        $val = [Environment]::GetEnvironmentVariable($sdkVar)
        if (-not [string]::IsNullOrWhiteSpace($val)) {
            $sdkRoots += $val
        }
    }
    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $sdkRoots += (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    }

    foreach ($root in ($sdkRoots | Select-Object -Unique)) {
        $ndkParent = Join-Path $root "ndk"
        if (Test-Path -LiteralPath $ndkParent) {
            $latest = Get-ChildItem -LiteralPath $ndkParent -Directory |
                Sort-Object -Property Name -Descending |
                Select-Object -First 1
            if ($null -ne $latest) {
                return $latest.FullName
            }
        }
        $legacyBundle = Join-Path $root "ndk-bundle"
        if (Test-Path -LiteralPath $legacyBundle) {
            return (Resolve-Path -LiteralPath $legacyBundle).Path
        }
    }

    return $null
}

$scriptDir = $PSScriptRoot
$manifestPath = Join-Path $scriptDir "Cargo.toml"
$workspaceRoot = Split-Path -Parent $scriptDir
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $OutputDir = Join-Path $workspaceRoot "app\src\main\jniLibs"
}

Write-Host "==> Checking Rust & Android NDK prerequisites..."
Require-Command -Name "rustup" -InstallHint "Install Rust via https://rustup.rs/ or 'winget install Rustlang.Rustup'."
Require-Command -Name "cargo"  -InstallHint "Install Rust via https://rustup.rs/ or 'winget install Rustlang.Rustup'."
Require-Command -Name "rustc"  -InstallHint "Install Rust via https://rustup.rs/ or 'winget install Rustlang.Rustup'."

$prevEap = $ErrorActionPreference
try {
    $ErrorActionPreference = "Continue"
    $null = & cargo ndk --version 2>&1
    $cargoNdkExit = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $prevEap
}
if ($cargoNdkExit -ne 0) {
    throw "cargo-ndk is not installed. Run: cargo install cargo-ndk"
}

$ndkPath = Resolve-AndroidNdk
if ($null -eq $ndkPath) {
    throw "Android NDK was not found. Install NDK (Side by side) via Android Studio SDK Manager or sdkmanager 'ndk;<version>', and set ANDROID_NDK_HOME."
}
$env:ANDROID_NDK_HOME = $ndkPath
Write-Host "    Using ANDROID_NDK_HOME = $ndkPath"

$installedTargets = @(& rustup target list --installed)
if ($LASTEXITCODE -ne 0) {
    throw "Failed to list installed rustup targets."
}

$uniqueAbis = @($Abis | Select-Object -Unique)
$missingTargets = @()
foreach ($abi in $uniqueAbis) {
    $triple = $AbiToRustTarget[$abi]
    if ($installedTargets -notcontains $triple) {
        $missingTargets += $triple
    }
}

if ($missingTargets.Count -gt 0) {
    if ($SkipTargetInstall) {
        throw "Missing rustup targets: $($missingTargets -join ', '). Install with: rustup target add $($missingTargets -join ' ')"
    }
    Write-Host "==> Installing missing Rust Android targets: $($missingTargets -join ', ')"
    & rustup target add @missingTargets
    if ($LASTEXITCODE -ne 0) {
        throw "rustup target add failed with exit code $LASTEXITCODE."
    }
}

if (-not (Test-Path -LiteralPath $OutputDir)) {
    New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
}
$resolvedOutput = (Resolve-Path -LiteralPath $OutputDir).Path

$ndkArgs = @("ndk")
foreach ($abi in $uniqueAbis) {
    $ndkArgs += "-t"
    $ndkArgs += $abi
}
$ndkArgs += "--platform"
$ndkArgs += "$Platform"
$ndkArgs += "-o"
$ndkArgs += $resolvedOutput
$ndkArgs += "build"
$ndkArgs += "--manifest-path"
$ndkArgs += $manifestPath
if ($Profile -eq "release") {
    $ndkArgs += "--release"
}

Write-Host "==> Running: cargo $($ndkArgs -join ' ')"
Push-Location -LiteralPath $scriptDir
try {
    & cargo @ndkArgs
    $ndkExit = $LASTEXITCODE
} finally {
    Pop-Location
}
if ($ndkExit -ne 0) {
    throw "cargo ndk build failed with exit code $ndkExit."
}

Write-Host "==> Verifying output shared libraries:"
$results = @()
foreach ($abi in $uniqueAbis) {
    $soPath = Join-Path (Join-Path $resolvedOutput $abi) "libsplitwise_core.so"
    if (-not (Test-Path -LiteralPath $soPath)) {
        throw "Expected output library not found: $soPath"
    }
    $item = Get-Item -LiteralPath $soPath
    $results += [PSCustomObject]@{
        ABI    = $abi
        SizeKB = [Math]::Round($item.Length / 1KB, 1)
        Path   = $item.FullName
    }
}

$results | Format-Table -AutoSize
Write-Host "Done. All $($results.Count) Android ABI build(s) succeeded."
