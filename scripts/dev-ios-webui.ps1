param(
    [int]$Port = 5173
)
$ErrorActionPreference = "Stop"
$goExe = (Get-Command go -ErrorAction SilentlyContinue).Source
if (-not $goExe -and (Test-Path "D:\Tool\go\bin\go.exe")) { $goExe = "D:\Tool\go\bin\go.exe" }
if (-not $goExe) { throw "未找到 go 可执行文件，请将其加入 PATH" }

Write-Host "Starting Versa iOS Web UI live-reload server on port $Port..." -ForegroundColor Cyan
& $goExe run ./cmd/webui-dev -port $Port
