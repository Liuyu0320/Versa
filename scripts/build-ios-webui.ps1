param(
    [string]$Version = "1.0.2",
    [string]$Repo = "Liuyu0320/Versa",
    [string]$Notes = "Apple HIG UI & Remote Update"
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

$shortSha = (git -C $root rev-parse --short HEAD 2>$null)
if (-not $shortSha) { $shortSha = (Get-Date -Format "yyyyMMddHHmm") }
$buildId = "$Version+$($shortSha.Trim())"
$publishedAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")

Write-Host "==> Syncing mobile/web-ui -> mobile/ios/Versa/Resources/WebUI (buildId=$buildId)" -ForegroundColor Cyan
if (Test-Path $bundleDst) { Remove-Item -Recurse -Force $bundleDst }
New-Item -ItemType Directory -Force -Path $bundleDst | Out-Null
Copy-Item -Path (Join-Path $src "*") -Destination $bundleDst -Recurse -Force

New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$fileEntries = @()
foreach ($name in @("index.html", "styles.css", "app.js")) {
    $filePath = Join-Path $bundleDst $name
    if (Test-Path $filePath) {
        $sha = (Get-FileHash -Algorithm SHA256 $filePath).Hash.ToLower()
        Copy-Item -Path $filePath -Destination (Join-Path $outDir "webui-$name") -Force
        $fileEntries += @{
            path = $name
            url = "https://github.com/$Repo/releases/download/ios-latest/webui-$name"
            sha256 = $sha
        }
    }
}

$manifestObj = @{
    version = $Version
    buildId = $buildId
    publishedAt = $publishedAt
    notes = $Notes
    files = $fileEntries
}
$manifestJson = $manifestObj | ConvertTo-Json -Depth 4
[System.IO.File]::WriteAllText((Join-Path $bundleDst "webui-manifest.json"), $manifestJson, [System.Text.UTF8Encoding]::new($false))
[System.IO.File]::WriteAllText((Join-Path $outDir "webui-manifest.json"), $manifestJson, [System.Text.UTF8Encoding]::new($false))

$zipPath = Join-Path $outDir "versa-ios-webui-$Version.zip"
if (Test-Path $zipPath) { Remove-Item -Force $zipPath }
Compress-Archive -Path (Join-Path $bundleDst "*") -DestinationPath $zipPath -Force

$hash = (Get-FileHash -Algorithm SHA256 $zipPath).Hash.ToLower()
Write-Host "==> Packed $zipPath (sha256=$hash)" -ForegroundColor Green
