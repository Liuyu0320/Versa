# Build Versa Android TV / Projector APKs on Windows (requires Go, JDK 17/21/JBR, Android SDK & NDK).
# Outputs named APKs into dist-tv/ (plus SHA256SUMS), ready for local emulator testing or GitHub Release upload.
#
# Usage:
#   .\scripts\build-android-tv.ps1 [-Variant debug|release] [-Version 1.3.0] [-Api22] [-All] [-SkipCore] [-RunTests] [-OutDir dist-tv]
param(
    [ValidateSet('debug', 'release')]
    [string]$Variant = 'release',
    [string]$Version = '1.3.0',
    [string[]]$Abis = @('arm64-v8a', 'armeabi-v7a'),
    [switch]$Api22,
    [switch]$All,
    [switch]$IncludeEmulatorAbi,
    [switch]$DeployToEmulator,
    [switch]$SkipCore,
    [switch]$RunTests,
    [string]$OutDir = 'dist-tv'
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path $PSScriptRoot -Parent
$AppDir = Join-Path $Root 'tv\android'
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

# Prefer Android Studio's bundled JBR or configured JAVA_HOME so Gradle works out of the box
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    foreach ($cand in @(
        'E:\Android Studio\app\jbr',
        'C:\Program Files\Android\Android Studio\jbr',
        'C:\Program Files\Eclipse Adoptium\jdk-21*',
        'C:\Program Files\Java\jdk-21*',
        'C:\Program Files\Java\jdk-17*'
    )) {
        $resolved = Get-Item $cand -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
        if ($resolved -and (Test-Path (Join-Path $resolved.FullName 'bin\java.exe'))) {
            $env:JAVA_HOME = $resolved.FullName
            break
        }
    }
}

$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME }
    elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
    elseif ([Environment]::GetEnvironmentVariable('ANDROID_HOME', 'User')) { [Environment]::GetEnvironmentVariable('ANDROID_HOME', 'User') }
    elseif (Test-Path 'E:\Studio') { 'E:\Studio' }
    else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (-not (Test-Path $Sdk)) { throw "Android SDK not found at '$Sdk'. Set ANDROID_HOME or install Android SDK." }
$env:ANDROID_HOME = $Sdk
$env:ANDROID_SDK_ROOT = $Sdk

# Keep Gradle cache under E:\Android Studio\gradle if configured in User env
if (-not $env:GRADLE_USER_HOME) {
    $uGradle = [Environment]::GetEnvironmentVariable('GRADLE_USER_HOME', 'User')
    if ($uGradle) { $env:GRADLE_USER_HOME = $uGradle }
}

$ResolvedOutDir = if ([System.IO.Path]::IsPathRooted($OutDir)) { $OutDir } else { Join-Path $Root $OutDir }

function New-Time32Overlay([string]$OverlayDir) {
    $goroot = (& $GoExe env GOROOT).Trim()
    $src = Join-Path $goroot 'src\runtime\os_linux32.go'
    if (-not (Test-Path $src)) { throw "Missing Go runtime source: $src" }
    New-Item -ItemType Directory -Force -Path $OverlayDir | Out-Null
    $raw = [System.IO.File]::ReadAllText($src, [System.Text.UTF8Encoding]::new($false))
    $p1 = '(?m)^var use64bitsTimeOn32bits bool$'
    $p2 = '(?ms)^func configure64bitsTimeOn32BitsArchitectures\(\) \{\r?\n.*?\r?\n\}$'
    if ($raw -notmatch $p1 -or $raw -notmatch $p2) {
        throw "$src no longer matches expected time32 overlay pattern"
    }
    $patched = [regex]::Replace($raw, $p1, 'const use64bitsTimeOn32bits = false', 1)
    $patched = [regex]::Replace($patched, $p2, 'func configure64bitsTimeOn32BitsArchitectures() {}', 1)
    $dstGo = Join-Path $OverlayDir 'os_linux32.go'
    [System.IO.File]::WriteAllText($dstGo, $patched, [System.Text.UTF8Encoding]::new($false))
    $overlayJson = @{ Replace = @{ $src = $dstGo } } | ConvertTo-Json -Compress
    $overlayPath = Join-Path $OverlayDir 'overlay.json'
    [System.IO.File]::WriteAllText($overlayPath, $overlayJson, [System.Text.UTF8Encoding]::new($false))
    return $overlayPath
}

function Invoke-BuildOne([bool]$IsApi22, [bool]$ShouldTest) {
    $CoreBaseDir = if ($IsApi22) { Join-Path $AppDir 'app\build\api22-jni' } else { Join-Path $AppDir 'app\src\main\jniLibs' }
    $Api = if ($IsApi22) { '22' } elseif ($env:ANDROID_API) { $env:ANDROID_API } else { '23' }
    $AssetPrefix = if ($IsApi22) { 'versa-tv-api22' } else { 'versa-tv' }
    $TargetAbis = if ($IsApi22) {
        @('armeabi-v7a')
    } elseif ($IncludeEmulatorAbi) {
        @('arm64-v8a', 'armeabi-v7a', 'x86_64')
    } else {
        $Abis
    }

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

        Push-Location $Root
        try {
            foreach ($abi in $TargetAbis) {
                $goarch = switch ($abi) {
                    'arm64-v8a' { 'arm64' }
                    'x86_64' { 'amd64' }
                    default { 'arm' }
                }
                $goarm = if ($abi -eq 'armeabi-v7a') { '7' } else { '' }
                $ccName = switch ($abi) {
                    'arm64-v8a' { "aarch64-linux-android$Api-clang.cmd" }
                    'x86_64' { "x86_64-linux-android$Api-clang.cmd" }
                    default { "armv7a-linux-androideabi$Api-clang.cmd" }
                }
                $cc = Join-Path $TcBin $ccName
                if (-not (Test-Path $cc)) { throw "Missing NDK compiler: $cc" }

                $dstDir = Join-Path $CoreBaseDir $abi
                New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
                $so = Join-Path $dstDir 'libversa_tv_core.so'

                $extraArgs = @()
                if ($abi -eq 'armeabi-v7a') {
                    $ovDir = Join-Path $Root "build.noindex\android-tv-core-api$Api\$abi\go-overlay"
                    $ovPath = New-Time32Overlay $ovDir
                    $extraArgs += @('-overlay', $ovPath)
                }

                Write-Host "==> Building libversa_tv_core.so ($abi, API $Api)"
                $env:CGO_ENABLED = '1'
                $env:GOOS = 'android'
                $env:GOARCH = $goarch
                $env:GOARM = $goarm
                $env:CC = $cc
                & $GoExe build -trimpath -buildmode=c-shared @extraArgs -ldflags '-s -w -extldflags=-Wl,-z,max-page-size=16384' -o $so ./cmd/tvcore
                if ($LASTEXITCODE -ne 0) { throw "Go TV core build failed for $abi" }
                Remove-Item (Join-Path $dstDir 'libversa_tv_core.h') -ErrorAction SilentlyContinue
            }
        } finally {
            Remove-Item Env:CGO_ENABLED, Env:GOOS, Env:GOARCH, Env:GOARM, Env:CC -ErrorAction SilentlyContinue
            Pop-Location
        }
    }

    Push-Location $AppDir
    try {
        $gradleArgs = @('--console=plain', "-PversaVersion=$CleanVersion")
        if ($IsApi22) { $gradleArgs += '-Papi22=true' }
        if ($IncludeEmulatorAbi -and -not $IsApi22) { $gradleArgs += '-PincludeX86_64=true' }
        if ($ShouldTest) { $gradleArgs += 'testDebugUnitTest' }
        $gradleArgs += if ($Variant -eq 'release') { 'assembleRelease' } else { 'assembleDebug' }
        Write-Host "==> gradlew.bat $($gradleArgs -join ' ')"
        & .\gradlew.bat @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw 'Gradle TV build failed.' }
        $apkDir = if ($IsApi22) {
            Join-Path $AppDir "app\build\api22\outputs\apk\$Variant"
        } else {
            Join-Path $AppDir "app\build\outputs\apk\$Variant"
        }

        New-Item -ItemType Directory -Force -Path $ResolvedOutDir | Out-Null
        if ($IsApi22) {
            $srcApk = Join-Path $apkDir "app-armeabi-v7a-$Variant.apk"
            if (-not (Test-Path $srcApk)) { throw "Missing expected API 22 APK: $srcApk" }
            Copy-Item -Force $srcApk (Join-Path $ResolvedOutDir "$AssetPrefix-$CleanVersion-armeabi-v7a.apk")
        } else {
            $srcApk = Join-Path $apkDir "app-$Variant.apk"
            if (-not (Test-Path $srcApk)) { throw "Missing expected universal APK: $srcApk" }
            Copy-Item -Force $srcApk (Join-Path $ResolvedOutDir "$AssetPrefix-$CleanVersion-universal.apk")
        }
    } finally {
        Pop-Location
    }
}

if (Test-Path $ResolvedOutDir) {
    Get-ChildItem $ResolvedOutDir -Filter '*.apk' | Remove-Item -Force -ErrorAction SilentlyContinue
}

if ($All) {
    Invoke-BuildOne -IsApi22 $false -ShouldTest $RunTests.IsPresent
    Invoke-BuildOne -IsApi22 $true -ShouldTest $false
} else {
    Invoke-BuildOne -IsApi22 $Api22.IsPresent -ShouldTest $RunTests.IsPresent
}

# Write SHA256SUMS in $ResolvedOutDir
$apks = Get-ChildItem $ResolvedOutDir -Filter '*.apk' | Sort-Object Name
$sumLines = foreach ($f in $apks) {
    $h = (Get-FileHash -Algorithm SHA256 -Path $f.FullName).Hash.ToLowerInvariant()
    "$h  $($f.Name)"
}
[System.IO.File]::WriteAllLines((Join-Path $ResolvedOutDir 'SHA256SUMS'), $sumLines, [System.Text.UTF8Encoding]::new($false))

Write-Host "`n==> Built APKs in $ResolvedOutDir"
$apks | Select-Object Name, @{N='MB';E={[Math]::Round($_.Length/1MB, 1)}} | Format-Table -AutoSize

if ($DeployToEmulator) {
    $adb = Join-Path $Sdk 'platform-tools\adb.exe'
    $targetApk = Join-Path $ResolvedOutDir "versa-tv-$CleanVersion-universal.apk"
    if ((Test-Path $adb) -and (Test-Path $targetApk)) {
        $emu = (& $adb devices | Select-String -Pattern '^(emulator-\d+)\s+device' | Select-Object -First 1)
        if ($emu) {
            $serial = $emu.Matches[0].Groups[1].Value
            Write-Host "==> Deploying $targetApk to $serial..."
            & $adb -s $serial install -r -d $targetApk
            if ($LASTEXITCODE -eq 0) {
                & $adb -s $serial shell am force-stop com.versa.tv
                & $adb -s $serial shell am start -n com.versa.tv/.MainActivity
            }
        } else {
            Write-Host "No running emulator detected; skipping auto-deploy."
        }
    }
}
