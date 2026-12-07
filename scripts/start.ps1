#Requires -Version 7
<#
一键启动问渠：数据库 → 后端 → 前端，等后端健康检查通过后打开浏览器。

用法：
  pwsh scripts/start.ps1                 # 启动后打开答辩幻灯片
  pwsh scripts/start.ps1 -Open app       # 启动后打开系统首页
  pwsh scripts/start.ps1 -Open none      # 只启动，不打开浏览器
也可以双击 scripts/start.cmd。

已经在运行的部分会跳过，不会重复启动。后端和前端各开一个窗口，日志在窗口里看。
关闭用 scripts/stop.ps1，它只关这个脚本启动的窗口；数据库用 scripts/db-stop.ps1 关，或者 stop.ps1 -Database。
#>
param(
    [ValidateSet('presentation', 'app', 'none')]
    [string]$Open = 'presentation'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$stateFile = Join-Path $root '.wenqu-run.json'
$backendPort = if ($env:SERVER_PORT) { [int]$env:SERVER_PORT } else { 8088 }
$frontendPort = 5173
$shell = (Get-Process -Id $PID).Path

function Test-Port([int]$port) {
    $null -ne (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)
}

function Test-Backend {
    try {
        $health = Invoke-RestMethod -Uri "http://127.0.0.1:$backendPort/api/v1/health" -TimeoutSec 3
        return $health.status -eq 'UP'
    } catch {
        return $false
    }
}

function Stop-WithError([string]$message) {
    Write-Host ''
    Write-Host $message -ForegroundColor Red
    exit 1
}

# 在新窗口里运行一条命令，返回窗口进程。窗口用 -NoExit 保留，出错时能看到日志。
function Start-Window([string]$title, [string]$folder, [string]$command) {
    $script = "`$Host.UI.RawUI.WindowTitle = '$title'; Set-Location -LiteralPath '$folder'; $command"
    Start-Process -FilePath $shell -ArgumentList '-NoExit', '-NoProfile', '-Command', $script -PassThru
}

Write-Host '问渠 · 一键启动' -ForegroundColor Cyan

# 0. 检查环境
foreach ($tool in 'java', 'mvn', 'npm') {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        Stop-WithError "找不到 $tool。请先安装，并确认它在 PATH 里。"
    }
}
if (-not (Test-Path (Join-Path $root 'backend/config/application-local.yml'))) {
    Stop-WithError '缺少 backend/config/application-local.yml。把同目录的 application-local.example.yml 复制一份并填好数据库账号。'
}
if (-not (Test-Path (Join-Path $root 'frontend/node_modules'))) {
    Stop-WithError '前端依赖还没装。先在 frontend 目录运行一次 npm install（需要联网）。'
}

# 读取上次的记录，保留仍在运行的窗口，下面只补上缺的。
$started = [ordered]@{}
if (Test-Path $stateFile) {
    $previous = Get-Content $stateFile -Raw | ConvertFrom-Json
    foreach ($entry in $previous.PSObject.Properties) {
        $process = Get-Process -Id $entry.Value.pid -ErrorAction SilentlyContinue
        if ($process -and $process.StartTime.Ticks -eq [long]$entry.Value.startTicks) {
            $started[$entry.Name] = $entry.Value
        }
    }
}

function Save-State {
    $started | ConvertTo-Json | Set-Content -Path $stateFile -Encoding utf8
}

function Remember([string]$name, $process) {
    $started[$name] = [ordered]@{ pid = $process.Id; startTicks = $process.StartTime.Ticks }
    Save-State
}

# 1. 数据库
Write-Host '[1/3] 数据库（端口 3307）'
& (Join-Path $PSScriptRoot 'db-start.ps1')
if ($LASTEXITCODE -ne 0) {
    Stop-WithError '数据库没有启动。看 E:\wenqu-mysql\mysqld.err 了解原因。'
}

# 2. 后端
Write-Host "[2/3] 后端（端口 $backendPort）"
if (Test-Port $backendPort) {
    Write-Host "      端口 $backendPort 已经有程序在监听，跳过。"
} else {
    $command = if ($env:SERVER_PORT) { "`$env:SERVER_PORT = '$backendPort'; mvn spring-boot:run" } else { 'mvn spring-boot:run' }
    $backend = Start-Window "问渠 后端 :$backendPort" (Join-Path $root 'backend') $command
    Remember 'backend' $backend
    Write-Host '      已在新窗口启动，第一次要编译，可能需要一两分钟。'
}

# 3. 前端
Write-Host "[3/3] 前端（端口 $frontendPort）"
if (Test-Port $frontendPort) {
    Write-Host "      端口 $frontendPort 已经有程序在监听，跳过。"
} else {
    $command = "`$env:WENQU_API = 'http://127.0.0.1:$backendPort'; npm run dev -- --port $frontendPort --strictPort"
    $frontend = Start-Window "问渠 前端 :$frontendPort" (Join-Path $root 'frontend') $command
    Remember 'frontend' $frontend
    Write-Host '      已在新窗口启动。'
}

# 4. 等后端健康检查通过、前端端口打开
Write-Host ''
Write-Host '等待服务就绪' -NoNewline
$deadline = (Get-Date).AddMinutes(4)
while (-not ((Test-Backend) -and (Test-Port $frontendPort))) {
    foreach ($name in @($started.Keys)) {
        if (-not (Get-Process -Id $started[$name].pid -ErrorAction SilentlyContinue)) {
            Stop-WithError "$name 的窗口已经关闭，启动失败。"
        }
    }
    if ((Get-Date) -gt $deadline) {
        Stop-WithError '4 分钟内没有就绪。看后端和前端窗口里的报错。'
    }
    Write-Host '.' -NoNewline
    Start-Sleep -Seconds 2
}
Write-Host ''

$site = "http://localhost:$frontendPort"
Write-Host ''
Write-Host '全部就绪。' -ForegroundColor Green
Write-Host "  系统      $site"
Write-Host "  幻灯片    $site/presentation.html"
Write-Host '  关闭      pwsh scripts/stop.ps1（加 -Database 连数据库一起关）'

switch ($Open) {
    'presentation' { Start-Process "$site/presentation.html" }
    'app' { Start-Process $site }
}
