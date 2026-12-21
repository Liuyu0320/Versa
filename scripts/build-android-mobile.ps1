# Build Versa Android Phone APK on Windows (requires Go, JDK 17/21, Android SDK & NDK).
# Usage:
#   .\scripts\build-android-mobile.ps1 [-Variant debug|release] [-Version 1.0.2] [-SkipCore] [-RunTests]
param(
    [ValidateSet('debug', 'release')]
    [string]$Variant = 'debug',
    [string]$Version = '1.0.2',
    [string[]]$Abis = @('arm64-v8a', 'armeabi-v7a'),
    [switch]$SkipCore,
    [switch]$RunTests
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot -Parent
$AppDir = Join-Path $Root 'mobile\android'
$CleanVersion = $Version.TrimStart('v')

function Resolve-Tool($Cmd, $Candidates) {
    $found = Get-Command $Cmd -ErrorAction SilentlyContinue
    if ($found) { return $found.Source }
    foreach ($c in $Candidates) {
        if ($c -and (Test-Path $c)) { return $c }
    }
    return $null
}

$GoExe = Resolve-Tool 'go' @('D:\Tool\go\bin\go.exe', 'C:\Program Files\Go\bin\go.exe', 'C:\Go\bin\go.exe')
if (-not $GoExe) { throw 'Go not found. Install Go 1.24+ or add it to PATH.' }

$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (-not (Test-Path $Sdk)) { throw "Android SDK not found at '$Sdk'. Set ANDROID_HOME or install Android SDK." }
$env:ANDROID_HOME = $Sdk
$env:ANDROID_SDK_ROOT = $Sdk

if (-not $SkipCore) {
    $Ndk = $env:ANDROID_NDK_HOME
    if (-not $Ndk -or -not (Test-Path $Ndk)) {
        $NdkBase = Join-Path $Sdk 'ndk'
        if (Test-Path $NdkBase) {
            $Ndk = (Get-ChildItem $NdkBase -Directory | Sort-Object Name | Select-Object -Last 1).FullName
        }
    }
    if (-not $Ndk -or -not (Test-Path $Ndk)) { throw 'Android NDK not found. Install NDK via sdkmanager or set ANDROID_NDK_HOME.' }
    $TcBin = Join-Path $Ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
    $Api = if ($env:ANDROID_API) { $env:ANDROID_API } else { '26' }

    Push-Location $Root
    try {
        foreach ($abi in $Abis) {
            $goarch = if ($abi -eq 'arm64-v8a') { 'arm64' } else { 'arm' }
            $goarm = if ($abi -eq 'armeabi-v7a') { '7' } else { '' }
            $ccName = if ($abi -eq 'arm64-v8a') { "aarch64-linux-android$Api-clang.cmd" } else { "armv7a-linux-androideabi$Api-clang.cmd" }
            $cc = Join-Path $TcBin $ccName
            if (-not (Test-Path $cc)) { throw "Missing NDK compiler: $cc" }

            $dstDir = Join-Path $AppDir "app\src\main\jniLibs\$abi"
            New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
            $so = Join-Path $dstDir 'libversa_core.so'

            Write-Host "==> Building libversa_core.so ($abi, API $Api)"
            $env:CGO_ENABLED = '1'
            $env:GOOS = 'android'
            $env:GOARCH = $goarch
            $env:GOARM = $goarm
            $env:CC = $cc
            & $GoExe build -trimpath -buildmode=c-shared -ldflags '-s -w -extldflags=-Wl,-z,max-page-size=16384' -o $so ./cmd/mobilecore
            if ($LASTEXITCODE -ne 0) { throw "Go core build failed for $abi" }
            Remove-Item (Join-Path $dstDir 'libversa_core.h') -ErrorAction SilentlyContinue
        }
    } finally {
        Remove-Item Env:CGO_ENABLED, Env:GOOS, Env:GOARCH, Env:GOARM, Env:CC -ErrorAction SilentlyContinue
        Pop-Location
    }
}

Push-Location $AppDir
try {
    $tasks = @()
    if ($RunTests) { $tasks += 'testDebugUnitTest' }
    $tasks += if ($Variant -eq 'release') { 'assembleRelease' } else { 'assembleDebug' }
    Write-Host "==> gradlew.bat -PversaVersion=$CleanVersion $($tasks -join ' ')"
    & .\gradlew.bat --console=plain "-PversaVersion=$CleanVersion" @tasks
    if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed.' }
    $outDir = Join-Path $AppDir "app\build\outputs\apk\$Variant"
    Write-Host "==> APKs in $outDir"
    Get-ChildItem $outDir -Filter '*.apk' | Select-Object Name, @{N='MB';E={[Math]::Round($_.Length/1MB, 1)}}
} finally {
    Pop-Location
}
