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
    throw "adb.exe не найден. Скачайте Android Platform-Tools и положите adb.exe рядом со скриптом."
}

$Adb = Find-Adb
$Apk = Join-Path (Split-Path -Parent $PSScriptRoot) "build\airtv-launcher.apk"
if (-not (Test-Path $Apk)) {
    $Apk = Join-Path $PSScriptRoot "airtv-launcher.apk"
}
if (-not (Test-Path $Apk)) {
    throw "Файл airtv-launcher.apk не найден! Сначала соберите APK (build.ps1 -Release)."
}

Write-Host "==============================================" -ForegroundColor Cyan
Write-Host "  AirTV Launcher — Установка с безопасным бэкапом" -ForegroundColor Cyan
Write-Host "==============================================" -ForegroundColor Cyan
Write-Host ""

if (-not $TvIp) {
    $TvIp = Read-Host "Введите IP-адрес телевизора (например 192.168.1.122)"
}
$TvIp = $TvIp.Trim()
if ($TvIp -notmatch ":\d+$") { $Target = "$TvIp`:5555" } else { $Target = $TvIp }

Write-Host "[1/5] Подключаемся к $Target ..." -ForegroundColor Yellow
& $Adb connect $Target | Out-Null
Write-Host "      Если на экране ТВ появилось окно «Разрешить отладку» — нажмите OK!" -ForegroundColor DarkYellow

for ($i = 0; $i -lt 15; $i++) {
    $state = (& $Adb -s $Target get-state 2>$null)
    if ($state -eq "device") { break }
    Start-Sleep -Seconds 1
}
if ((& $Adb -s $Target get-state 2>$null) -ne "device") {
    throw "Телевизор не авторизован. Включите «Отладку по USB/сети» и нажмите Разрешить на экране ТВ."
}
Write-Host "      Подключено!" -ForegroundColor Green

Write-Host "[2/5] Сохраняем резервную копию штатного лаунчера..." -ForegroundColor Yellow
$defaultHome = (& $Adb -s $Target shell "cmd shortcut get-default-launcher" 2>$null | Out-String).Trim()
$knownStock = @(
    "com.google.android.tvlauncher",
    "com.google.android.apps.tv.launcherx",
    "com.mitv.tvhome.atv",
    "com.xiaomi.tv.launcher",
    "com.tcl.cyberui",
    "com.sony.dtv.homelauncher",
    "com.droidlogic.mboxlauncher"
)
$installedPackages = & $Adb -s $Target shell "pm list packages"
$foundStock = @()
foreach ($pkg in $knownStock) {
    if ($installedPackages -match "package:$pkg(\r|$)") {
        $foundStock += $pkg
    }
}

$backupFile = Join-Path (Split-Path -Parent $PSScriptRoot) "tv_backup.json"
$backup = @{
    tv_target = $Target
    saved_at = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
    previous_default = $defaultHome
    stock_launchers = $foundStock
} | ConvertTo-Json -Depth 4
Set-Content -Path $backupFile -Value $backup -Encoding UTF8
Write-Host "      Бэкап сохранён: $backupFile" -ForegroundColor Green

Write-Host "[3/5] Устанавливаем AirTV Launcher..." -ForegroundColor Yellow
$installOut = & $Adb -s $Target install -r $Apk 2>&1 | Out-String
if ($installOut -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
    Write-Host "      Обнаружена версия с другой подписью — переустанавливаем..." -ForegroundColor DarkYellow
    & $Adb -s $Target uninstall com.airtv.launcher | Out-Null
    & $Adb -s $Target install $Apk
} elseif ($LASTEXITCODE -ne 0) {
    throw "Ошибка установки APK: $installOut"
}
Write-Host "      Установлено!" -ForegroundColor Green

Write-Host "[4/5] Назначаем AirTV основным домашним экраном..." -ForegroundColor Yellow
& $Adb -s $Target shell "cmd package set-home-activity com.airtv.launcher/.MainActivity" | Out-Null

$disableChoice = Read-Host "Отключить штатный лаунчер для экономии 150-300 МБ ОЗУ? (Y/n)"
if ($disableChoice -eq "" -or $disableChoice -match "^[YyДд]") {
    foreach ($pkg in $foundStock) {
        Write-Host "      Отключаем $pkg (полностью обратимо)..." -ForegroundColor DarkGray
        & $Adb -s $Target shell "pm disable-user --user 0 $pkg" | Out-Null
    }
}

Write-Host "[5/5] Запускаем AirTV Launcher..." -ForegroundColor Yellow
& $Adb -s $Target shell "am start -n com.airtv.launcher/.MainActivity" | Out-Null

Write-Host ""
Write-Host "ГОТОВО! AirTV Launcher установлен и запущен." -ForegroundColor Green
Write-Host "Если захотите вернуть всё как было — просто запустите Rollback-AirTV.bat!" -ForegroundColor Cyan
