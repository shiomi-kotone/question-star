#Requires -Version 7
<#
关闭 scripts/start.ps1 启动的后端和前端窗口。

用法：
  pwsh scripts/stop.ps1             # 关后端和前端
  pwsh scripts/stop.ps1 -Database   # 连数据库一起关

只关 start.ps1 记录过的窗口（按进程号和启动时间核对），你自己在别处开的后端、前端不会被关掉。
#>
param(
    [switch]$Database
)

$root = Split-Path -Parent $PSScriptRoot
$stateFile = Join-Path $root '.wenqu-run.json'
$backendPort = if ($env:SERVER_PORT) { [int]$env:SERVER_PORT } else { 8088 }

if (Test-Path $stateFile) {
    $state = Get-Content $stateFile -Raw | ConvertFrom-Json
    foreach ($entry in $state.PSObject.Properties) {
        $process = Get-Process -Id $entry.Value.pid -ErrorAction SilentlyContinue
        if ($process -and $process.StartTime.Ticks -eq [long]$entry.Value.startTicks) {
            # /T 连同窗口里的 mvn、java、node 子进程一起结束。
            taskkill /PID $entry.Value.pid /T /F | Out-Null
            Write-Host "已关闭 $($entry.Name)。"
        } else {
            Write-Host "$($entry.Name) 已经不在运行。"
        }
    }
    Remove-Item $stateFile
} else {
    Write-Host '没有找到 start.ps1 启动的窗口。'
}

foreach ($port in $backendPort, 5173) {
    if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
        Write-Host "端口 $port 仍有程序在监听，它不是 start.ps1 启动的，没有动它。"
    }
}

if ($Database) {
    & (Join-Path $PSScriptRoot 'db-stop.ps1')
}
