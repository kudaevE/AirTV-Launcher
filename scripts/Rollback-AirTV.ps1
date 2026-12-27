param(
    [string]$TvIp = ""
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Find-Adb {
    $paths = @(
        (Join-Path $PSScriptRoot "adb.exe"),
        (Join-Path $PSScriptRoot "platform-tools\adb.exe"),
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        (Join-Path $PSScriptRoot "..\..\platform-tools\adb.exe")
    )
    foreach ($p in $paths) {
        if (Test-Path $p) { return (Resolve-Path $p).Path }
    }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "adb.exe не найден."
}

$Adb = Find-Adb
$backupFile = Join-Path (Split-Path -Parent $PSScriptRoot) "tv_backup.json"
$savedTarget = ""
$stockToRestore = @(
    "com.google.android.tvlauncher",
    "com.google.android.apps.tv.launcherx",
    "com.mitv.tvhome.atv",
    "com.xiaomi.tv.launcher",
    "com.tcl.cyberui",
    "com.sony.dtv.homelauncher",
    "com.droidlogic.mboxlauncher"
)

if (Test-Path $backupFile) {
    try {
        $b = Get-Content $backupFile -Raw | ConvertFrom-Json
        if ($b.tv_target) { $savedTarget = $b.tv_target }
        if ($b.stock_launchers -and $b.stock_launchers.Count -gt 0) {
            $stockToRestore = @($b.stock_launchers) + $stockToRestore | Select-Object -Unique
        }
    } catch {}
}

Write-Host "==============================================" -ForegroundColor Magenta
Write-Host "  AirTV Launcher — Полный безопасный откат" -ForegroundColor Magenta
Write-Host "==============================================" -ForegroundColor Magenta
Write-Host ""

if (-not $TvIp) {
    if ($savedTarget) {
        $inputIp = Read-Host "IP телевизора [Enter = $savedTarget]"
        $TvIp = if ($inputIp.Trim()) { $inputIp.Trim() } else { $savedTarget }
    } else {
        $TvIp = Read-Host "Введите IP-адрес телевизора (например 192.168.1.122)"
    }
}
if ($TvIp -notmatch ":\d+$") { $Target = "$TvIp`:5555" } else { $Target = $TvIp }

Write-Host "[1/3] Подключаемся к $Target ..." -ForegroundColor Yellow
& $Adb connect $Target | Out-Null
Start-Sleep -Seconds 1
if ((& $Adb -s $Target get-state 2>$null) -ne "device") {
    throw "Не удалось подключиться к $Target. Убедитесь, что ТВ включён."
}

Write-Host "[2/3] Включаем штатный лаунчер обратно..." -ForegroundColor Yellow
$installedPackages = & $Adb -s $Target shell "pm list packages"
$restoredPrimary = ""
foreach ($pkg in $stockToRestore) {
    if ($installedPackages -match "package:$pkg(\r|$)") {
        Write-Host "      Включаем $pkg..." -ForegroundColor Green
        & $Adb -s $Target shell "pm enable $pkg" | Out-Null
        if (-not $restoredPrimary) { $restoredPrimary = $pkg }
    }
}

if ($restoredPrimary) {
    & $Adb -s $Target shell "cmd package set-home-activity $restoredPrimary/$restoredPrimary.MainActivity" 2>$null | Out-Null
}

Write-Host "[3/3] Удаляем AirTV Launcher..." -ForegroundColor Yellow
& $Adb -s $Target uninstall com.airtv.launcher 2>$null | Out-Null
& $Adb -s $Target shell "input keyevent 3" | Out-Null

Write-Host ""
Write-Host "ОТКАТ ЗАВЕРШЁН! Телевизор полностью возвращён к штатному экрану." -ForegroundColor Green
