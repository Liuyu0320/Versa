param(
    [string]$Version = "1.0.2"
)
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root "mobile\web-ui"
$bundleDst = Join-Path $root "mobile\ios\Versa\Resources\WebUI"
$outDir = Join-Path $root "dist-ios"

if (-not (Test-Path (Join-Path $src "index.html"))) {
    throw "Missing $src\index.html"
}

Write-Host "==> Syncing mobile/web-ui -> mobile/ios/Versa/Resources/WebUI" -ForegroundColor Cyan
if (Test-Path $bundleDst) { Remove-Item -Recurse -Force $bundleDst }
New-Item -ItemType Directory -Force -Path $bundleDst | Out-Null
Copy-Item -Path (Join-Path $src "*") -Destination $bundleDst -Recurse -Force

New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$zipPath = Join-Path $outDir "versa-ios-webui-$Version.zip"
if (Test-Path $zipPath) { Remove-Item -Force $zipPath }
Compress-Archive -Path (Join-Path $bundleDst "*") -DestinationPath $zipPath -Force

$hash = (Get-FileHash -Algorithm SHA256 $zipPath).Hash.ToLower()
Write-Host "==> Packed $zipPath (sha256=$hash)" -ForegroundColor Green
