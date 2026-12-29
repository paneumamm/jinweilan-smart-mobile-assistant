param([switch]$NoBrowser)

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$frontend = 'http://127.0.0.1:5173'
$login = "$frontend/login"
$backendHealth = 'http://127.0.0.1:8080/api/health'
$shell = "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe"

function Test-ProjectHealth {
    param([string]$Url, [string]$ExpectedDatabase = 'UP')
    try {
        $health = Invoke-RestMethod -UseBasicParsing -Uri $Url -TimeoutSec 2
        return ($health.code -eq 0 -and $health.data.status -eq 'UP' -and
            $health.data.database -eq $ExpectedDatabase)
    } catch {
        return $false
    }
}

function Test-ProjectLoginPage {
    try {
        $page = Invoke-WebRequest -UseBasicParsing -Uri $login -TimeoutSec 2
        $html = [Text.Encoding]::UTF8.GetString($page.RawContentStream.ToArray())
        return ($page.StatusCode -eq 200 -and $html -match '<title>金微蓝' -and
            $html.Contains('/src/main.ts'))
    } catch {
        return $false
    }
}

function Start-ProjectServiceWindow {
    param([string]$Script)
    $path = Join-Path $PSScriptRoot $Script
    $arguments = '-NoProfile -NoExit -ExecutionPolicy Bypass -File "' + $path + '"'
    Start-Process -FilePath $shell -ArgumentList $arguments -WorkingDirectory $project -WindowStyle Normal
}

try {
    $devScript = Join-Path $project '.local\start-dev.ps1'
    $devDatabase = Join-Path $env:LOCALAPPDATA 'Jinweilan\DevRuntime\database\app.xml'
    $useDevRuntime = (Test-Path -LiteralPath $devScript -PathType Leaf) -and
        (Test-Path -LiteralPath $devDatabase -PathType Leaf) -and
        !$env:DB_URL -and !$env:DB_USER -and !$env:DB_PASSWORD -and
        (!$env:SPRING_PROFILES_ACTIVE -or $env:SPRING_PROFILES_ACTIVE -eq 'dev')

    if ($useDevRuntime) {
        Write-Host '使用本机教学环境启动项目（MySQL 3307）。'
        & $devScript
    } else {
        if (-not (Test-ProjectHealth "${backendHealth}?probe=live" 'SKIPPED')) {
            Write-Host '正在启动后端。'
            Start-ProjectServiceWindow 'start-backend.ps1'
        }
        if (-not (Test-ProjectLoginPage)) {
            Write-Host '正在启动前端。'
            Start-ProjectServiceWindow 'start-frontend.ps1'
        }
    }

    Write-Host '正在等待网页和数据库就绪。首次启动可能需要下载依赖。'
    $deadline = (Get-Date).AddMinutes(5)
    while ((Get-Date) -lt $deadline) {
        if ((Test-ProjectLoginPage) -and (Test-ProjectHealth "$frontend/api/health")) {
            Write-Host "已就绪：$login"
            if (-not $NoBrowser) { Start-Process $login }
            exit 0
        }
        Start-Sleep -Seconds 2
    }

    throw '等待启动超时。请检查前端和后端窗口中的错误，以及本机的数据库配置。'
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}
