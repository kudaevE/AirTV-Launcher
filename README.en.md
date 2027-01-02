<div align="center">

<img src="docs/brand/hero-banner.png" alt="AirTV Launcher — Lightweight Cinema Android TV Launcher" width="100%" />

<br>

<p><a href="README.md">Русский</a> &nbsp;|&nbsp; <b>English</b></p>

### Ultra-Lightweight Cinema Launcher for Android TV / Google TV

Built from scratch in pure Java for **1 GB RAM** TVs and set-top boxes —  
zero ads, zero recommendations, zero Gradle bloat, and `0%` background CPU.

<p>
  <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">
    <img src="https://img.shields.io/badge/Download-v7.0.0-10B981?style=for-the-badge&logo=android&logoColor=white" alt="Download v7.0.0" />
  </a>
  <a href="https://github.com/kudaevE/AirTV-Launcher/actions/workflows/build.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/kudaevE/AirTV-Launcher/build.yml?branch=main&style=for-the-badge&label=CI%20Build" alt="CI Build" />
  </a>
  <img src="https://img.shields.io/badge/APK-349%20KB-14161B?style=for-the-badge" alt="APK Size 349 KB" />
  <img src="https://img.shields.io/badge/Android%20TV-8.0%20–%2015%2B-14161B?style=for-the-badge" alt="Android TV 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Apache-2.0-14161B?style=for-the-badge" alt="Apache 2.0 License" />
  </a>
</p>

<p>
  <a href="#interface-gallery">Gallery</a> •
  <a href="#features">Features</a> •
  <a href="#7-themes--custom-wallpapers">Themes</a> •
  <a href="#1-click-install--safe-rollback">Install & Rollback</a> •
  <a href="#faq">FAQ</a> •
  <a href="#build-from-source">Build</a> •
  <a href="CHANGELOG.md">Changelog</a>
</p>

</div>

---

<div align="center">
  <img src="docs/screenshots/home-winter.png" alt="AirTV Launcher running live on Xiaomi Mi TV" width="96%" />
  <br>
  <sub><i>Running live on Xiaomi Mi TV (Android 11, 1.4 GB RAM): Winter Snow theme, bundled Manrope typography, 650+ MB free RAM.</i></sub>
</div>

<br>

## Why AirTV Launcher?

Stock Android TV and Google TV launchers consume up to 250 MB of RAM and stutter on 1–1.5 GB TVs due to ad carousels and endless recommendation feeds. **AirTV** is compiled directly against the bare Android SDK (`aapt2 → javac → d8`) with zero third-party dependencies and drops to `0% CPU` the instant you start watching a movie or playing a game.

| Metric | AirTV Launcher 7.0 | Stock Android TV / Google TV |
| :--- | :--- | :--- |
| **APK Size** | **~349 KB** *(Manrope, Search, Categories, Kids Mode, Yandex Music + Karaoke + EQ + QR/APK)* | 60 – 150+ MB |
| **RAM Footprint** | **~27–50 MB PSS** *(Java Heap ~3–4 MB)* | 80 – 250+ MB |
| **External Libraries** | **0** *(Pure Java 11 — no Gradle, AndroidX, or Kotlin)* | Play Services, ads, telemetry |
| **Background Load** | **0% CPU** & **0 open ports** when idle | Constant background feed polling |
| **Compatibility** | **Android TV / Google TV / AOSP 8.0 – 15+** *(API 26–35+)* | Locked to vendor firmware |

---

## Interface Gallery

> All screenshots captured live on a real **Xiaomi Mi TV** running Android 11.

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/now-playing-lyrics.png" alt="Redesigned Full-Screen Yandex Music TV Player v6.0" />
      <br><sub><b>Full-Screen Yandex Music Player (v6.0.1)</b> — real StackBlur album art backdrop, word-synced karaoke, <code>♥ / ⊘</code>, Shuffle/Repeat & 4 tabs: <b>Lyrics · Queue · Wave · Sound</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-wave.png" alt="In-Player Wave Tab — manual Source and My Wave Mood selector" />
      <br><sub><b>In-Player Wave Tab (v6.0.1)</b> — 1-click <b>My Wave / Liked / All Playlists</b> + manual mood, character & language chips with zero focus drops</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/music-hub.png" alt="Full-Screen Yandex Music TV Hub with My Wave tuner and cover shelves" />
      <br><sub><b>Full-Screen Yandex Music Hub</b> — My Wave, Daily Playlist, Deja Vu, Premiere, Chart, My Playlists, Visual Search & TV Radio</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-sound.png" alt="Sound Tab with 5-Band Hardware EQ Response Curve" />
      <br><sub><b>Sound Tab</b> — genuine 5-band EQ frequency curve, inline lyrics sync (<code>±0.25s</code>), Sleep Timer & 320 kbps toggle</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-queue.png" alt="Live Up Next Queue with album thumbnails" />
      <br><sub><b>Live Up Next Queue</b> — browse upcoming tracks with artwork and jump to any track in 1 click</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/home-music.png" alt="Background music mini-player on Home screen" />
      <br><sub><b>Background Music on Home Screen (0% WebView)</b> — native Yandex Music & HTTPS TV Radio</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/themes-bokeh.png" alt="Live 7-Theme Gallery" />
      <br><sub><b>Live 7-Theme Gallery</b> — instant full-screen preview behind the clock with <code>◀ ▶</code></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/web-qr.png" alt="Phone Wi-Fi QR Configurator & APK Sideloader" />
      <br><sub><b>Phone Wi-Fi Hub (QR)</b> — sideload <code>.apk</code> over Wi-Fi, connect Yandex Music, upload wallpapers & themes</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/happ-switch.png" alt="Live Happ VPN Switch Card" />
      <br><sub><b>Live 1-Click VPN Toggle Card</b> — silent toggle without opening the app + external IP/country check</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/weather.png" alt="Hourly + 5-day Apple-style Weather" />
      <br><sub><b>Hourly + 5-Day Weather</b> — keyless Open-Meteo forecast with 1-click IP city auto-detect</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/studio-cards.png" alt="Unified Dark Studio Cards" />
      <br><sub><b>25+ Dark Studio Cards</b> — bespoke artwork plus automatic dimming of harsh white banners</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/remote-keys.png" alt="Unlimited Remote Button Remapper" />
      <br><sub><b>Multi-Button Remote Remapper</b> — hijack Netflix / Prime / color keys by <code>keyCode + scanCode</code></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/system-power.png" alt="Memory, Bluetooth & Power Menu" />
      <br><sub><b>Memory, Bluetooth & Power</b> — headphones/gamepads, OLED clock now, TV sleep & clean reboot</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/settings.png" alt="Obsidian Settings Sheet" />
      <br><sub><b>Obsidian Settings Sheet</b> — 5 accents, 3–6 columns, 4-arrow PIN lock & GitHub OTA updates</sub>
    </td>
  </tr>
</table>

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Design, Themes & Personalization</h3>
      <ul>
        <li><b>Full-Screen Yandex Music TV Hub & Player + Word-Synced Karaoke + 5-Band EQ + Video Canvas</b> — real-photo StackBlur album backdrop (9 KB RAM, <code>0% idle CPU</code>), looping <b>Yandex Music animated video covers (Canvas)</b>, 4 clean tabs (<b>Lyrics · Queue · Wave · Sound</b>), manual 1-click Source (<b>My Wave / Liked / Playlists</b>) & Mood tuner, real <b>5-band hardware Equalizer with frequency response curve</b> (6 presets), Sleep Timer, 320 kbps toggle, and word-synced karaoke (<b>Yandex LRC</b> + <b>LRCLIB</b>) with inline sync calibration.</li>
        <li><b>Procedural Tactile SFX Engine (PS5 / Cinema & Soft tvOS)</b> — 6 synthesized micro-sounds (move, confirm, back, toggle on/off, like <code>♥</code>) generated in memory (<b>0 KB audio files in APK</b>, <code>0% CPU</code> when idle).</li>
        <li><b>Apple TV Glass Sheen & Colored Card Halo</b> — subtle diagonal specular sweep and accent rim glow on focused cards.</li>
        <li><b>Native Yandex Music + HTTPS TV Radio (0% WebView)</b> — true background playback on Home & OLED Clock via Android <code>MediaPlayer</code>: <b>My Wave</b>, <b>Liked tracks</b>, playlists, search, <code>♥</code> likes, plus 8 verified HTTPS MP3 radio stations (+ custom URLs).</li>
        <li><b>Phone Wi-Fi APK Sideloader (QR)</b> — stream any <code>.apk</code> up to 250 MB from your phone with a 16 KB buffer (zero OOM on 1 GB TVs) straight into Android's package installer — replaces <i>Send Files to TV</i>.</li>
        <li><b>Phone Wi-Fi Remote & Configurator (QR)</b> — search Yandex Music tracks from your phone keyboard, tune My Wave / EQ / Sleep Timer, sideload APKs, and upload up to 16 MB wallpapers with VPN-safe LAN IP detection (<code>0% CPU</code> and port closed on dismiss).</li>
        <li><b>Custom Wallpapers</b> — upload from your phone or drop <code>Download/airtv-wallpaper.jpg</code> with an automatic cinema readability vignette.</li>
        <li><b>5 Accent Palettes</b> — <i>Emerald</i>, <i>Champagne</i>, <i>Ice Blue</i>, <i>Warm Amber</i>, and <i>Monochrome</i>.</li>
        <li><b>3–6 Grid Columns & Pure Posters</b> — Large <code>3-column</code> mode for 32" TVs & parents, optional hidden labels, and <b>custom app renaming</b>.</li>
        <li><b>25+ Handcrafted Dark Studio Cards</b> — YouTube, SmartTube, Plex, Jellyfin, Kodi, VLC, TiviMate, OTT Navigator, Lampa, TorrServe, AmneziaVPN, ByeDPI, WireGuard, v2rayNG, Hiddify, NekoBox, plus major streaming services.</li>
        <li><b>Bundled Manrope Variable Font</b> (OFL 1.1), DPI-independent <code>960×540</code> TV grid, and <b>Overscan</b> safe margins.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Controls, VPN, Family & OTA</h3>
      <ul>
        <li><b>Built-In OTA Updater</b> — 1 click in <code>⚙ → Check for updates (OTA)</code> downloads the signed APK from GitHub Releases and triggers Android's native installer.</li>
        <li><b>1-Click Happ / VPN + IP Check</b> — live switch tile, silent <code>happ://connect_without_ui</code> deeplink, auto-detection of popular VPN clients, and external IP/country lookup.</li>
        <li><b>Multi-Button Remapper + Digits 1–9</b> — bind unlimited remote buttons (<code>keyCode + scanCode</code>), instant launch Favorites with <code>1–9</code> (<code>0</code> = VPN toggle), plus <i>Hold Back → VPN</i>.</li>
        <li><b>4-Arrow D-Pad Parental Lock</b> — protect Settings, Themes, and app options with a 4-arrow remote sequence (<code>▲ ▼ ◀ ▶</code>).</li>
        <li><b>Smart Auto-Modules</b> — invisible-when-idle <b>Mini-Player</b>, auto-appearing <b>USB</b> pill when a drive is mounted, <b>Bluetooth / Sleep / Reboot</b>, <b>HDMI / AV</b>, <b>Hourly Weather + IP city</b>, and <b>OLED Night Clock</b>.</li>
        <li><b>Safe Rollback & Backup</b> — built-in Local ADB, JSON export/import (TV or phone), and full <b>EN / RU</b> localization.</li>
      </ul>
    </td>
  </tr>
</table>

---

## 7 Themes & Custom Wallpapers

Open via **`⚙ Settings → Themes & atmosphere`** or by **long-pressing `OK` directly on `⚙`**. Navigating `◀ ▶` previews each atmosphere full-screen in real time behind the clock; launching any app immediately pauses rendering (`0% CPU`).

| Theme | Atmosphere |
| :--- | :--- |
| **Black Silk** | Calm monochrome liquid silk ribbons with subtle reactive aura |
| **Winter Snow** | Soft 3-layer parallax midnight snowfall with warm champagne horizon |
| **Festive Bokeh** | Velvety dark living-room 50mm f/1.2 holiday bokeh orbs & gold dust |
| **Arctic Aurora** | Deep emerald and polar indigo aurora curtains with faint stars |
| **Warm Ember** | Cozy dark hearth glow with gently rising amber embers |
| **Deep Space** | Crisp nocturnal starfield with an occasional slow shooting star |
| **Pure Black OLED** | Static `#000000`, zero animation — infinite contrast on OLED panels |
| **Custom Wallpaper** | Any image from your phone (QR) or `Download/airtv-wallpaper.jpg` with readability scrim |

---

## 1-Click Install & Safe Rollback

### Option 1 — From PC / Mac / Linux (Recommended)

1. Download **`AirTV-Launcher-7.0.0.zip`** from [**Releases**](https://github.com/kudaevE/AirTV-Launcher/releases/latest) and extract it.
2. Enable Network/USB Debugging on your TV:  
   *Settings → Device Preferences → About → click Build 7 times → Developer Options → USB / Network Debugging*.
3. Run the setup manager *(auto-downloads official Google `adb` if missing)*:
   - **Windows:** double-click **`AirTV-Manager.bat`**
   - **macOS / Linux:** `chmod +x AirTV-Manager.sh && ./AirTV-Manager.sh`

```text
  [1] Install AirTV Launcher (with automatic stock launcher backup)
  [2] Update AirTV Launcher (preserve all settings)
  [3] Full rollback (restore stock Android TV & uninstall AirTV)
  [4] Check TV status & free RAM
```

### Option 2 — Directly on Your TV (No PC Required)

Sideload **`airtv-launcher.apk`** via USB or *Send Files to TV*. The 3-step **Setup Wizard** detects your city by IP in 1 click, sets AirTV as Home via built-in **Local ADB**, and offers a 1-click safe rollback (`⚙ → Rollback & uninstall AirTV`). Future updates install directly on the TV via the built-in **OTA Updater**.

---

## FAQ

<details>
<summary><b>How do I completely restore the stock Android TV home screen?</b></summary>
<br>
Choose <b><code>[3] Full rollback</code></b> in <code>AirTV-Manager.bat</code> / <code>AirTV-Manager.sh</code>, or open <b><code>⚙ Settings → Rollback & uninstall AirTV</code></b> directly on the TV. Your stock launcher (Google TV / Android TV / Xiaomi / TCL / Sony) is re-enabled cleanly and AirTV is uninstalled. Nothing is ever permanently deleted (uses reversible <code>pm disable-user --user 0</code>).
</details>

<details>
<summary><b>How does Phone Wi-Fi Setup (QR) work?</b></summary>
<br>
Open <b><code>⚙ Settings → Phone Wi-Fi setup (QR)</code></b> and scan the QR code from your phone on the same Wi-Fi network. You can switch themes, upload custom wallpapers, search your weather city, rename/pin/hide apps, and download/restore JSON backups. If a VPN is currently active on the TV, temporarily toggle it off so local LAN traffic reaches the TV. Closing the QR sheet shuts down the HTTP server immediately (<code>0% CPU</code>, zero open ports).
</details>

<details>
<summary><b>How do I remap branded remote keys (Netflix / Prime / color buttons)?</b></summary>
<br>
Open <b><code>⚙ Settings → Remote hotkeys</code></b>. Enable the key service in 1 click if inactive (enabled automatically by <code>AirTV-Manager</code>), tap <b><code>+ Add remote button</code></b>, press any remote key, and assign an action. Supports unlimited buttons including <code>keyCode = 0</code> keys via hardware <code>scanCode</code>, plus numeric <code>1–9</code> quick-launch for Favorites and <code>0</code> for VPN.
</details>

---

## Build from Source

Zero Gradle, zero Android Studio required — just **JDK 17+** and **Android SDK** (`platforms/android-35`, `build-tools/35.0.0`):

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1 -Release
# Signed, zipaligned APK -> build\airtv-launcher.apk
```

Every commit to `main` is automatically built and verified via [GitHub Actions CI](.github/workflows/build.yml).

---

<div align="center">

<img src="docs/brand/logo.png" alt="AirTV Logo" width="56" />

<br>

<sub><b>AirTV Launcher</b> · Apache License 2.0 · <a href="CHANGELOG.md">Changelog</a> · <a href="README.md">Русский</a> · <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">Latest Release</a></sub>

</div>
