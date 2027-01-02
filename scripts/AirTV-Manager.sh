#!/usr/bin/env bash
set -euo pipefail

# AirTV Launcher 7.0 — 1-Click Installer & Safe Rollback Manager (macOS / Linux)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
if [ -f "$SCRIPT_DIR/airtv-launcher.apk" ]; then
  BACKUP_DIR="$SCRIPT_DIR"
else
  BACKUP_DIR="$ROOT_DIR"
fi
BACKUP_FILE="$BACKUP_DIR/tv_backup.json"
LOCAL_TOOLS="$SCRIPT_DIR/platform-tools"

IS_RU=0
if [[ "${LANG:-}" == ru_* ]] || [[ "${1:-}" == "--ru" ]]; then IS_RU=1; fi
if [[ "${1:-}" == "--en" ]]; then IS_RU=0; fi
msg() { if [ "$IS_RU" -eq 1 ]; then echo "$1"; else echo "$2"; fi; }

KNOWN_STOCK=(
  "com.google.android.tvlauncher"
  "com.google.android.apps.tv.launcherx"
  "com.mitv.tvhome.atv"
  "com.xiaomi.tv.launcher"
  "com.tcl.cyberui"
  "com.sony.dtv.homelauncher"
  "com.hisense.tv.launcher"
  "com.droidlogic.mboxlauncher"
  "com.amlogic.launcher"
  "ru.sberdevices.starlauncher"
  "com.yandex.tv.home"
  "org.droidtv.nettvmarket"
  "com.tanix.launcher"
  "com.ugoos.launcher"
)

ensure_adb() {
  if [ -x "$LOCAL_TOOLS/adb" ]; then echo "$LOCAL_TOOLS/adb"; return; fi
  if [ -x "$SCRIPT_DIR/adb" ]; then echo "$SCRIPT_DIR/adb"; return; fi
  if command -v adb >/dev/null 2>&1; then command -v adb; return; fi

  msg "adb не найден — скачиваем официальный Android Platform-Tools от Google..." \
      "adb not found — downloading official Google Android Platform-Tools..." >&2
  local os_name url zip_path
  os_name="$(uname -s)"
  if [ "$os_name" = "Darwin" ]; then
    url="https://dl.google.com/android/repository/platform-tools-latest-darwin.zip"
  else
    url="https://dl.google.com/android/repository/platform-tools-latest-linux.zip"
  fi
  zip_path="$SCRIPT_DIR/platform-tools.zip"
  curl -fsSL "$url" -o "$zip_path"
  unzip -qo "$zip_path" -d "$SCRIPT_DIR"
  rm -f "$zip_path"
  chmod +x "$LOCAL_TOOLS/adb"
  echo "$LOCAL_TOOLS/adb"
}

find_apk() {
  for p in "$ROOT_DIR/build/airtv-launcher.apk" "$ROOT_DIR/airtv-launcher.apk" "$SCRIPT_DIR/airtv-launcher.apk"; do
    if [ -f "$p" ]; then echo "$p"; return; fi
  done
  msg "Ошибка: airtv-launcher.apk не найден рядом со скриптом." \
      "Error: airtv-launcher.apk not found next to this script." >&2
  exit 1
}

resolve_home_component() {
  local adb="$1" target="$2" pkg="${3:-}"
  "$adb" -s "$target" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME $pkg 2>/dev/null \
    | tr -d '\r' | grep -E '^[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+$' | tail -n 1 || true
}

connect_tv() {
  local adb="$1"
  local saved=""
  if [ -f "$BACKUP_FILE" ]; then
    saved="$(grep -oE '"tv_target"[[:space:]]*:[[:space:]]*"[^"]+"' "$BACKUP_FILE" | head -n1 | sed 's/.*"tv_target"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/' || true)"
  fi
  local inp=""
  if [ -n "$saved" ]; then
    if [ "$IS_RU" -eq 1 ]; then
      read -r -p "IP телевизора [Enter = $saved]: " inp
    else
      read -r -p "TV IP address [Enter = $saved]: " inp
    fi
  else
    if [ "$IS_RU" -eq 1 ]; then
      read -r -p "IP телевизора (например 192.168.1.122): " inp
    else
      read -r -p "TV IP address (e.g. 192.168.1.122): " inp
    fi
  fi
  local ip="${inp:-$saved}"
  if [ -z "$ip" ]; then
    msg "IP не указан." "IP address is required." >&2
    exit 1
  fi
  local target="$ip"
  if [[ "$target" != *:* ]]; then target="$target:5555"; fi

  msg "Подключаемся к $target ... (при запросе на ТВ нажмите Разрешить)" \
      "Connecting to $target ... (accept the ADB prompt on your TV)" >&2
  "$adb" connect "$target" >/dev/null 2>&1 || true
  for _ in $(seq 1 15); do
    if [ "$("$adb" -s "$target" get-state 2>/dev/null || true)" = "device" ]; then
      msg "Телевизор подключён!" "TV connected!" >&2
      echo "$target"
      return
    fi
    sleep 1
  done
  msg "Нет ответа от $target. Включите отладку по USB/сети в разделе «Для разработчиков» на ТВ." \
      "No response from $target. Enable USB/Network debugging in Developer Options on your TV." >&2
  exit 1
}

do_pair() {
  local adb="$1"
  msg "--- Android 12–14 Wireless Debugging (adb pair) ---" "--- Android 12–14 Wireless Debugging (adb pair) ---"
  local pair_addr="" code=""
  if [ "$IS_RU" -eq 1 ]; then
    read -r -p "IP:ПОРТ для сопряжения (напр. 192.168.1.122:37891): " pair_addr
    read -r -p "6-значный код сопряжения: " code
  else
    read -r -p "Pairing IP:PORT (e.g. 192.168.1.122:37891): " pair_addr
    read -r -p "6-digit pairing code: " code
  fi
  "$adb" pair "$pair_addr" "$code"
}

do_install() {
  local adb="$1" target="$2" update_only="$3"
  local apk pkgs found_stock=()
  apk="$(find_apk)"
  pkgs="$("$adb" -s "$target" shell pm list packages | tr -d '\r')"

  for p in "${KNOWN_STOCK[@]}"; do
    if echo "$pkgs" | grep -qx "package:$p"; then
      found_stock+=("$p")
    fi
  done

  if [ "$update_only" -eq 0 ]; then
    local prev prev_comp
    prev="$("$adb" -s "$target" shell cmd shortcut get-default-launcher 2>/dev/null | tr -d '\r' || true)"
    prev_comp="$(resolve_home_component "$adb" "$target")"
    if [[ "$prev_comp" == com.airtv.launcher/* ]]; then prev_comp=""; fi
    {
      echo "{"
      echo "  \"tv_target\": \"$target\","
      echo "  \"saved_at\": \"$(date '+%Y-%m-%d %H:%M:%S')\","
      echo "  \"previous_default\": \"${prev//\"/\\\"}\","
      echo "  \"previous_component\": \"${prev_comp//\"/\\\"}\","
      printf "  \"stock_launchers\": ["
      for i in "${!found_stock[@]}"; do
        [ "$i" -gt 0 ] && printf ", "
        printf "\"%s\"" "${found_stock[$i]}"
      done
      echo "]"
      echo "}"
    } > "$BACKUP_FILE"
    msg "Резервная копия сохранена: $BACKUP_FILE" "Backup saved: $BACKUP_FILE"
  fi

  msg "Устанавливаем AirTV Launcher 7.0..." "Installing AirTV Launcher 7.0..."
  if ! "$adb" -s "$target" install -r "$apk"; then
    "$adb" -s "$target" uninstall com.airtv.launcher >/dev/null 2>&1 || true
    "$adb" -s "$target" install "$apk"
  fi

  if [ "$update_only" -eq 0 ]; then
    "$adb" -s "$target" shell cmd package set-home-activity com.airtv.launcher/.MainActivity >/dev/null 2>&1 || true
    local ans=""
    if [ "$IS_RU" -eq 1 ]; then
      read -r -p "Отключить штатный лаунчер для экономии 150-300 МБ ОЗУ? (Y/n): " ans
    else
      read -r -p "Disable stock launcher to free 150-300 MB RAM? (Y/n): " ans
    fi
    if [ -z "$ans" ] || [[ "$ans" =~ ^[YyДд] ]]; then
      for p in "${found_stock[@]}"; do
        msg "  Отключаем $p (обратимо)..." "  Disabling $p (reversible)..."
        "$adb" -s "$target" shell pm disable-user --user 0 "$p" >/dev/null 2>&1 || true
      done
    fi
  fi

  "$adb" -s "$target" shell appops set com.airtv.launcher ACCESS_RESTRICTED_SETTINGS allow >/dev/null 2>&1 || true
  "$adb" -s "$target" shell appops set com.airtv.launcher REQUEST_INSTALL_PACKAGES allow >/dev/null 2>&1 || true

  local svc="com.airtv.launcher/com.airtv.launcher.HappToggleService"
  local cur_svc
  cur_svc="$("$adb" -s "$target" shell settings get secure enabled_accessibility_services 2>/dev/null | tr -d '\r' || true)"
  if [ -z "$cur_svc" ] || [ "$cur_svc" = "null" ]; then
    "$adb" -s "$target" shell settings put secure enabled_accessibility_services "$svc" >/dev/null 2>&1 || true
  elif [[ "$cur_svc" != *com.airtv.launcher* ]]; then
    "$adb" -s "$target" shell settings put secure enabled_accessibility_services "$cur_svc:$svc" >/dev/null 2>&1 || true
  fi
  "$adb" -s "$target" shell settings put secure accessibility_enabled 1 >/dev/null 2>&1 || true

  local mls="com.airtv.launcher/com.airtv.launcher.AirMediaListenerService"
  "$adb" -s "$target" shell cmd notification allow_listener "$mls" >/dev/null 2>&1 || true
  local cur_mls
  cur_mls="$("$adb" -s "$target" shell settings get secure enabled_notification_listeners 2>/dev/null | tr -d '\r' || true)"
  if [ -z "$cur_mls" ] || [ "$cur_mls" = "null" ]; then
    "$adb" -s "$target" shell settings put secure enabled_notification_listeners "$mls" >/dev/null 2>&1 || true
  elif [[ "$cur_mls" != *com.airtv.launcher* ]]; then
    "$adb" -s "$target" shell settings put secure enabled_notification_listeners "$cur_mls:$mls" >/dev/null 2>&1 || true
  fi

  "$adb" -s "$target" shell am start -n com.airtv.launcher/.MainActivity >/dev/null 2>&1 || true
  msg "ГОТОВО! AirTV Launcher 7.0 запущен на телевизоре." "DONE! AirTV Launcher 7.0 is now running on your TV."
}

do_rollback() {
  local adb="$1" target="$2"
  local pkgs first="" saved_comp="" restore_comp=""
  if [ -f "$BACKUP_FILE" ]; then
    saved_comp="$(grep -oE '"previous_component"[[:space:]]*:[[:space:]]*"[^"]+"' "$BACKUP_FILE" | head -n1 | sed 's/.*"previous_component"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/' || true)"
  fi
  pkgs="$("$adb" -s "$target" shell pm list packages | tr -d '\r')"
  for p in "${KNOWN_STOCK[@]}"; do
    if echo "$pkgs" | grep -qx "package:$p"; then
      msg "  Возвращаем $p..." "  Re-enabling $p..."
      "$adb" -s "$target" shell pm enable "$p" >/dev/null 2>&1 || true
      [ -z "$first" ] && first="$p"
    fi
  done
  restore_comp="$saved_comp"
  if [ -z "$restore_comp" ] && [ -n "$first" ]; then
    restore_comp="$(resolve_home_component "$adb" "$target" "$first")"
  fi
  if [ -n "$restore_comp" ]; then
    "$adb" -s "$target" shell cmd package set-home-activity "$restore_comp" >/dev/null 2>&1 || true
  elif [ -n "$first" ]; then
    "$adb" -s "$target" shell cmd package set-home-activity "$first/$first.MainActivity" >/dev/null 2>&1 || true
  fi
  "$adb" -s "$target" uninstall com.airtv.launcher >/dev/null 2>&1 || true
  "$adb" -s "$target" shell input keyevent 3 >/dev/null 2>&1 || true
  msg "ОТКАТ ЗАВЕРШЁН! Штатный экран Android TV / Google TV полностью восстановлен." \
      "ROLLBACK COMPLETE! Stock Android TV / Google TV home screen restored."
}

do_status() {
  local adb="$1" target="$2"
  msg "--- Статус телевизора ---" "--- TV Status ---"
  "$adb" -s "$target" shell 'echo "Model: $(getprop ro.product.model) / Android $(getprop ro.build.version.release)"; cmd shortcut get-default-launcher; head -n 3 /proc/meminfo'
  msg "--- Память AirTV ---" "--- AirTV RAM ---"
  "$adb" -s "$target" shell "dumpsys meminfo com.airtv.launcher | grep -E 'TOTAL PSS|Java Heap|Native Heap'" || true
}

echo "=============================================="
msg "   AirTV Launcher 7.0 — Менеджер установки" "   AirTV Launcher 7.0 — Setup Manager"
echo "=============================================="
echo ""
msg "  [1] Установить AirTV Launcher (с бэкапом)" "  [1] Install AirTV Launcher (with backup)"
msg "  [2] Обновить AirTV Launcher (сохранить настройки)" "  [2] Update AirTV Launcher (keep settings)"
msg "  [3] Полный откат (вернуть штатный лаунчер)" "  [3] Full rollback (restore stock launcher)"
msg "  [4] Проверить статус и ОЗУ на телевизоре" "  [4] Check TV status & free RAM"
msg "  [5] Android 12–14 Wi-Fi Pairing (adb pair)" "  [5] Android 12–14 Wi-Fi Pairing (adb pair)"
msg "  [0] Выход" "  [0] Exit"
echo ""
if [ "$IS_RU" -eq 1 ]; then
  read -r -p "Выберите действие: " choice
else
  read -r -p "Select option: " choice
fi
[ "$choice" = "0" ] && exit 0

ADB="$(ensure_adb)"
if [ "$choice" = "5" ]; then
  do_pair "$ADB"
  TARGET="$(connect_tv "$ADB")"
  do_install "$ADB" "$TARGET" 0
  exit 0
fi

TARGET="$(connect_tv "$ADB")"

case "$choice" in
  1) do_install "$ADB" "$TARGET" 0 ;;
  2) do_install "$ADB" "$TARGET" 1 ;;
  3) do_rollback "$ADB" "$TARGET" ;;
  4) do_status "$ADB" "$TARGET" ;;
  *) msg "Неизвестный выбор." "Invalid option." ; exit 1 ;;
esac
