$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

$RootDir = Split-Path -Parent $PSScriptRoot
$BackupDir = if (Test-Path (Join-Path $PSScriptRoot "airtv-launcher.apk")) { $PSScriptRoot } else { $RootDir }
$BackupFile = Join-Path $BackupDir "tv_backup.json"
$LocalToolsDir = Join-Path $PSScriptRoot "platform-tools"

$KnownStockLaunchers = @(
    "com.google.android.tvlauncher",
    "com.google.android.apps.tv.launcherx",
    "com.mitv.tvhome.atv",
    "com.xiaomi.tv.launcher",
    "com.tcl.cyberui",
    "com.sony.dtv.homelauncher",
    "com.hisense.tv.launcher",
    "com.droidlogic.mboxlauncher"
)

function Ensure-Adb {
    $candidates = @(
        (Join-Path $LocalToolsDir "adb.exe"),
        (Join-Path $PSScriptRoot "adb.exe"),
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        (Join-Path $RootDir "..\platform-tools\adb.exe")
    )
    foreach ($p in $candidates) {
        if (Test-Path $p) { return (Resolve-Path $p).Path }
    }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    Write-Host "adb.exe не найден — скачиваем официальный Android Platform-Tools (~8 МБ) от Google..." -ForegroundColor Yellow
    $zipPath = Join-Path $PSScriptRoot "platform-tools.zip"
    Invoke-WebRequest -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zipPath
    Expand-Archive -Path $zipPath -DestinationPath $PSScriptRoot -Force
    Remove-Item $zipPath -Force
    $adbPath = Join-Path $LocalToolsDir "adb.exe"
    if (-not (Test-Path $adbPath)) { throw "Не удалось распаковать adb.exe" }
    Write-Host "Platform-Tools готовы!" -ForegroundColor Green
    return $adbPath
}

function Find-Apk {
    $candidates = @(
        (Join-Path $RootDir "build\airtv-launcher.apk"),
        (Join-Path $RootDir "airtv-launcher.apk"),
        (Join-Path $PSScriptRoot "airtv-launcher.apk")
    )
    foreach ($p in $candidates) {
        if (Test-Path $p) { return (Resolve-Path $p).Path }
    }
    throw "Файл airtv-launcher.apk не найден рядом со скриптом."
}

function Connect-Tv($Adb) {
    $saved = ""
    if (Test-Path $BackupFile) {
        try { $saved = (Get-Content $BackupFile -Raw | ConvertFrom-Json).tv_target } catch {}
    }
    $prompt = if ($saved) { "IP телевизора [Enter = $saved]" } else { "IP телевизора (например 192.168.1.122)" }
    $inp = (Read-Host $prompt).Trim()
    $ip = if ($inp) { $inp } elseif ($saved) { $saved } else { throw "IP не указан" }
    $target = if ($ip -match ":\d+$") { $ip } else { "$ip`:5555" }

    Write-Host "Подключаемся к $target ... (при запросе на экране ТВ нажмите Разрешить)" -ForegroundColor Yellow
    & $Adb connect $target | Out-Null
    for ($i = 0; $i -lt 15; $i++) {
        if ((& $Adb -s $target get-state 2>$null) -eq "device") {
            Write-Host "Телевизор подключён!" -ForegroundColor Green
            return $target
        }
        Start-Sleep -Seconds 1
    }
    throw "Нет ответа от $target. Включите «Отладку по USB/сети» в разделе «Для разработчиков» на ТВ."
}

function Do-Install($Adb, $Target, [switch]$UpdateOnly) {
    $apk = Find-Apk
    $pkgs = & $Adb -s $Target shell "pm list packages"
    $foundStock = @()
    foreach ($p in $KnownStockLaunchers) {
        if ($pkgs -match "package:$p(\r|$)") { $foundStock += $p }
    }

    if (-not $UpdateOnly) {
        $prev = (& $Adb -s $Target shell "cmd shortcut get-default-launcher" 2>$null | Out-String).Trim()
        $json = @{
            tv_target = $Target
            saved_at = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss")
            previous_default = $prev
            stock_launchers = $foundStock
        } | ConvertTo-Json -Depth 4
        Set-Content -Path $BackupFile -Value $json -Encoding UTF8
        Write-Host "Резервная копия сохранена: $BackupFile" -ForegroundColor Cyan
    }

    Write-Host "Устанавливаем AirTV Launcher..." -ForegroundColor Yellow
    $out = & $Adb -s $Target install -r $apk 2>&1 | Out-String
    if ($out -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
        & $Adb -s $Target uninstall com.airtv.launcher | Out-Null
        & $Adb -s $Target install $apk
    } elseif ($LASTEXITCODE -ne 0) {
        throw "Ошибка установки: $out"
    }

    if (-not $UpdateOnly) {
        & $Adb -s $Target shell "cmd package set-home-activity com.airtv.launcher/.MainActivity" | Out-Null
        $ans = Read-Host "Отключить штатный лаунчер для экономии 150-300 МБ ОЗУ? (Y/n)"
        if ($ans -eq "" -or $ans -match "^[YyДд]") {
            foreach ($p in $foundStock) {
                Write-Host "  Отключаем $p (обратимо)..." -ForegroundColor DarkGray
                & $Adb -s $Target shell "pm disable-user --user 0 $p" | Out-Null
            }
        }
    }

    # Enable lightweight remote button remap service safely (preserves existing accessibility services)
    $svc = "com.airtv.launcher/com.airtv.launcher.HappToggleService"
    $curSvc = (& $Adb -s $Target shell "settings get secure enabled_accessibility_services" 2>$null | Out-String).Trim()
    if (-not $curSvc -or $curSvc -eq "null") {
        & $Adb -s $Target shell "settings put secure enabled_accessibility_services $svc" | Out-Null
    } elseif ($curSvc -notmatch "com\.airtv\.launcher") {
        & $Adb -s $Target shell "settings put secure enabled_accessibility_services `"$curSvc`:$svc`"" | Out-Null
    }
    & $Adb -s $Target shell "settings put secure accessibility_enabled 1" | Out-Null

    # Enable zero-CPU MediaSession listener for live Yandex Music / media mini-player
    $mls = "com.airtv.launcher/com.airtv.launcher.AirMediaListenerService"
    & $Adb -s $Target shell "cmd notification allow_listener $mls" 2>$null | Out-Null
    $curMls = (& $Adb -s $Target shell "settings get secure enabled_notification_listeners" 2>$null | Out-String).Trim()
    if (-not $curMls -or $curMls -eq "null") {
        & $Adb -s $Target shell "settings put secure enabled_notification_listeners $mls" | Out-Null
    } elseif ($curMls -notmatch "com\.airtv\.launcher") {
        & $Adb -s $Target shell "settings put secure enabled_notification_listeners `"$curMls`:$mls`"" | Out-Null
    }

    # Allow 1-click OTA updates and Phone Wi-Fi APK installs without unknown-sources popup
    & $Adb -s $Target shell "appops set com.airtv.launcher REQUEST_INSTALL_PACKAGES allow" 2>$null | Out-Null

    & $Adb -s $Target shell "am start -n com.airtv.launcher/.MainActivity" | Out-Null
    Write-Host "ГОТОВО! AirTV Launcher запущен на телевизоре." -ForegroundColor Green
}

function Do-Rollback($Adb, $Target) {
    $toEnable = @($KnownStockLaunchers)
    if (Test-Path $BackupFile) {
        try {
            $b = Get-Content $BackupFile -Raw | ConvertFrom-Json
            if ($b.stock_launchers) { $toEnable = @($b.stock_launchers) + $toEnable | Select-Object -Unique }
        } catch {}
    }
    $pkgs = & $Adb -s $Target shell "pm list packages"
    $first = ""
    foreach ($p in $toEnable) {
        if ($pkgs -match "package:$p(\r|$)") {
            Write-Host "  Возвращаем $p..." -ForegroundColor Green
            & $Adb -s $Target shell "pm enable $p" | Out-Null
            if (-not $first) { $first = $p }
        }
    }
    if ($first) {
        & $Adb -s $Target shell "cmd package set-home-activity $first/$first.MainActivity" 2>$null | Out-Null
    }
    & $Adb -s $Target uninstall com.airtv.launcher 2>$null | Out-Null
    & $Adb -s $Target shell "input keyevent 3" | Out-Null
    Write-Host "ОТКАТ ЗАВЕРШЁН! Штатный экран Android TV полностью восстановлен." -ForegroundColor Green
}

function Do-Status($Adb, $Target) {
    Write-Host "`n--- Статус телевизора ---" -ForegroundColor Cyan
    & $Adb -s $Target shell "echo Модель: \$(getprop ro.product.model) / Android \$(getprop ro.build.version.release); cmd shortcut get-default-launcher; cat /proc/meminfo | head -n 3"
    Write-Host "--- Память AirTV ---" -ForegroundColor Cyan
    & $Adb -s $Target shell "dumpsys meminfo com.airtv.launcher | grep -E 'TOTAL PSS|Java Heap|Native Heap'"
}

Clear-Host
Write-Host "==============================================" -ForegroundColor Cyan
Write-Host "   AirTV Launcher 5.0 — Менеджер установки    " -ForegroundColor Cyan
Write-Host "==============================================" -ForegroundColor Cyan
Write-Host ""
Write-Host "  [1] Установить AirTV Launcher (с бэкапом)"
Write-Host "  [2] Обновить AirTV Launcher (сохранить настройки)"
Write-Host "  [3] Полный откат (вернуть штатный лаунчер и удалить AirTV)"
Write-Host "  [4] Проверить статус и ОЗУ на телевизоре"
Write-Host "  [0] Выход"
Write-Host ""
$choice = Read-Host "Выберите действие"
if ($choice -eq "0") { exit 0 }

$Adb = Ensure-Adb
$Target = Connect-Tv $Adb

switch ($choice) {
    "1" { Do-Install $Adb $Target }
    "2" { Do-Install $Adb $Target -UpdateOnly }
    "3" { Do-Rollback $Adb $Target }
    "4" { Do-Status $Adb $Target }
    default { Write-Host "Неизвестный выбор." -ForegroundColor Red }
}
