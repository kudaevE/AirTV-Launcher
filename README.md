<div align="center">

<img src="docs/brand/hero-banner.png" alt="AirTV Launcher — Lightweight Cinema Android TV Launcher" width="100%" />

<br>

<p><b>Русский</b> &nbsp;|&nbsp; <a href="README.en.md">English</a></p>

### Ультралёгкий кинематографический лаунчер для Android TV / Google TV

Создан с нуля на чистой Java для телевизоров и приставок с **1 ГБ ОЗУ** —  
без рекламы, без рекомендаций, без Gradle и без фоновой нагрузки.

<p>
  <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">
    <img src="https://img.shields.io/badge/Скачать-v7.0.0-10B981?style=for-the-badge&logo=android&logoColor=white" alt="Download v7.0.0" />
  </a>
  <a href="https://github.com/kudaevE/AirTV-Launcher/actions/workflows/build.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/kudaevE/AirTV-Launcher/build.yml?branch=main&style=for-the-badge&label=CI%20Build" alt="CI Build" />
  </a>
  <img src="https://img.shields.io/badge/APK-349%20КБ-14161B?style=for-the-badge" alt="APK Size 349 KB" />
  <img src="https://img.shields.io/badge/Android%20TV-8.0%20–%2015%2B-14161B?style=for-the-badge" alt="Android TV 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Apache-2.0-14161B?style=for-the-badge" alt="Apache 2.0 License" />
  </a>
</p>

<p>
  <a href="#галерея-интерфейса">Галерея</a> •
  <a href="#возможности">Возможности</a> •
  <a href="#7-тем-и-свои-обои">Темы и обои</a> •
  <a href="#установка-и-откат-в-1-клик">Установка и откат</a> •
  <a href="#частые-вопросы">FAQ</a> •
  <a href="#сборка-из-исходников">Сборка</a> •
  <a href="CHANGELOG.md">Changelog</a>
</p>

</div>

---

<div align="center">
  <img src="docs/screenshots/home-winter.png" alt="AirTV Launcher — главный экран на Xiaomi Mi TV" width="96%" />
  <br>
  <sub><i>Главный экран на Xiaomi Mi TV (Android 11, 1.4 ГБ ОЗУ): тема «Зимняя ночь», встроенный шрифт Manrope, 650+ МБ свободно.</i></sub>
</div>

<br>

## Почему AirTV Launcher?

На телевизорах с 1–1.5 ГБ оперативной памяти штатный лаунчер Android TV / Google TV занимает до 250 МБ ОЗУ и тормозит из-за рекламных баннеров и бесконечных рекомендаций. **AirTV** написан с нуля напрямую под чистый Android SDK (`aapt2 → javac → d8`), не содержит ни одной сторонней библиотеки и полностью засыпает до `0% CPU`, когда вы смотрите фильм или играете.

| Параметр | AirTV Launcher 7.0 | Штатный Android TV / Google TV |
| :--- | :--- | :--- |
| **Размер APK** | **~349 КБ** *(Manrope, Поиск, Категории, Детский режим, Яндекс Музыка + Караоке + EQ + QR/APK)* | 60 – 150+ МБ |
| **Память ОЗУ** | **~27–50 МБ PSS** *(Java Heap ~3–4 МБ)* | 80 – 250+ МБ |
| **Сторонние зависимости** | **0** *(чистая Java 11, без Gradle / AndroidX / Kotlin)* | Play Services, реклама, телеметрия |
| **Нагрузка в фоне** | **0% CPU** и **0 открытых портов** вне настройки | Постоянная фоновая подгрузка лент |
| **Совместимость** | **Android TV / Google TV / AOSP 8.0 – 15+** *(API 26–35+)* | Привязка к конкретной прошивке |

---

## Галерея интерфейса

> Все скриншоты сняты вживую с реального телевизора **Xiaomi Mi TV**.

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/now-playing-lyrics.png" alt="Полноэкранный плеер Яндекс Музыки — студийный редизайн v6.0" />
      <br><sub><b>Полноэкранный плеер Яндекс Музыки (v6.0.1)</b> — размытие реальной обложки, пословное караоке, <code>♥ / ⊘</code>, Shuffle/Repeat и 4 вкладки <b>Текст · Далее · Волна · Звук</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-wave.png" alt="Вкладка Волна в плеере — ручной выбор источника и настроения Моей волны" />
      <br><sub><b>Вкладка «Волна» прямо в плеере (v6.0.1)</b> — 1-клик <b>Моя волна / Мне нравится / Все плейлисты</b> + ручной выбор настроения, характера и языка без зависаний</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/music-hub.png" alt="Полноэкранный хаб Яндекс Музыки на ТВ с обложками и настройкой Моей волны" />
      <br><sub><b>Полноэкранный хаб Яндекс Музыки</b> — живая «Моя волна», Дежавю, Премьера, Плейлист дня, Чарт, Мои плейлисты, Поиск и ТВ-Радио</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-sound.png" alt="Вкладка Звук — 5-полосная кривая АЧХ эквалайзера и калибровка синхрона" />
      <br><sub><b>Вкладка «Звук»</b> — 5-полосная кривая аппаратного EQ, инлайн-синхрон текста (<code>±0.25с</code>), таймер сна и выбор 320 kbps</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/player-queue.png" alt="Живая очередь треков Далее с обложками" />
      <br><sub><b>Живая очередь «Далее»</b> — переключение на любой трек в очереди в 1 клик с обложками и длительностью</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/home-music.png" alt="Фоновая музыка и мини-плеер на главном экране" />
      <br><sub><b>Фоновая музыка на главном экране (0% WebView)</b> — Яндекс Музыка и ТВ-Радио прямо за часами</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/themes-bokeh.png" alt="Галерея из 7 тем с живым предпросмотром" />
      <br><sub><b>Живая галерея из 7 тем</b> — мгновенный предпросмотр <code>◀ ▶</code> прямо за часами</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/web-qr.png" alt="Настройка и установка APK с телефона по QR-коду" />
      <br><sub><b>Телефон (QR + Wi-Fi)</b> — установка <code>.apk</code> на ТВ, вход в Яндекс Музыку, обои и темы</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/happ-switch.png" alt="Живая карточка-тумблер Happ VPN" />
      <br><sub><b>Живая карточка-тумблер Happ / VPN</b> — тихое вкл/выкл в 1 клик + проверка IP и страны</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/weather.png" alt="Почасовая погода и прогноз на 5 дней" />
      <br><sub><b>Почасовая + 5-дневная погода</b> — Open-Meteo без ключа и автоопределение города по IP</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/studio-cards.png" alt="Единый тёмный стиль карточек" />
      <br><sub><b>25+ студийных тёмных карточек</b> — единый стиль + авто-приглушение ярких баннеров</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/remote-keys.png" alt="Мульти-переназначение кнопок пульта" />
      <br><sub><b>Любое число кнопок пульта</b> — перехват Netflix / Prime / цветных клавиш по <code>scanCode</code></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/system-power.png" alt="Память, Bluetooth и питание" />
      <br><sub><b>Память, Bluetooth и питание</b> — наушники, геймпады, OLED-часы, режим сна и перезагрузка</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/settings.png" alt="Обсидиановая шторка настроек" />
      <br><sub><b>Обсидиановые настройки</b> — 5 акцентов, 3–6 колонок, PIN-замок и OTA-обновления</sub>
    </td>
  </tr>
</table>

---

## Возможности

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Дизайн, темы и кастомизация</h3>
      <ul>
        <li><b>Строки-категории + Закреплённые HDMI-входы + Свои постеры 16:9</b> — раскладывайте приложения по полкам (<i>Кино</i>, <i>ТВ и Спорт</i>, <i>Игры</i>, <i>Детям</i>), закрепляйте вход <b>PS5 / HDMI 1</b> прямо в Избранном и загружайте кастомные постеры с телефона по QR.</li>
        <li><b>Полноэкранный плеер Яндекс Музыки + Полноэкранное караоке (`⛶`) + Обзор плейлистов + «Играть следующим»</b> — мягкое размытие обложки (9 КБ ОЗУ, <code>0% CPU</code>), видеообложки, 4 вкладки (<b>Текст · Далее · Волна · Звук</b>), 5-полосный аппаратный эквалайзер с кривой АЧХ, просмотр треклиста плейлистов и добавление треков следующим в очередь.</li>
        <li><b>Процедурные SFX-звуки интерфейса (Кино / PS5 и Мягкий tvOS)</b> — 6 тактильных звуков (навигация, подтверждение, назад, тумблер, лайк <code>♥</code>) синтезируются в памяти (<b>0 КБ аудио в APK</b>, <code>0% CPU</code> в простое).</li>
        <li><b>Стеклянный блик и цветной ореол карточек (Apple TV)</b> — диагональный блик света и мягкий цветной контур при фокусе.</li>
        <li><b>Нативная Яндекс Музыка + ТВ-Радио (0% WebView)</b> — фоновое воспроизведение прямо на главном экране и OLED-часах: <b>«Моя волна»</b>, <b>«Мне нравится»</b>, плейлисты, поиск, лайки <code>♥</code> и 8 встроенных HTTPS MP3 радиостанций (+ свои URL).</li>
        <li><b>Установка APK с телефона по Wi-Fi (QR)</b> — потоковая передача любых <code>.apk</code> до 250 МБ прямо с телефона (буфер 16 КБ, без OOM на 1 ГБ ТВ) с мгновенным запуском установщика — полностью заменяет <i>Send Files to TV</i>.</li>
        <li><b>Настройка и музыкальный пульт со смартфона (QR + Wi-Fi)</b> — поиск треков Яндекс Музыки с клавиатуры телефона, настройка «Моей волны», EQ, таймера сна, установка APK и загрузка обоев до 16 МБ (VPN-устойчивый IP, <code>0% CPU</code> и закрытый порт после выхода).</li>
        <li><b>Свои обои</b> — загрузка фото с телефона или из <code>Download/airtv-wallpaper.jpg</code> с автоматической тёмной кинематографической виньеткой.</li>
        <li><b>5 акцентных цветов</b> — <i>Изумруд</i>, <i>Шампанское</i>, <i>Ледяной синий</i>, <i>Тёплый янтарь</i> и <i>Монохром</i>.</li>
        <li><b>Сетка 3–6 колонок + чистые постеры</b> — крупный режим <code>3 колонки</code> для 32" ТВ и родителей, скрытие подписей карточек и <b>переименование любого приложения</b>.</li>
        <li><b>25+ студийных тёмных карточек</b> — YouTube, SmartTube, Иви, Okko, Wink, KION, Rutube, Premier, Start, Plex, Jellyfin, Kodi, VLC, TiviMate, OTT Navigator, Lampa, TorrServe, RuStore, AmneziaVPN, ByeDPI, WireGuard, v2rayNG, Hiddify, NekoBox и др.</li>
        <li><b>Встроенный шрифт Manrope</b> (OFL 1.1), DPI-независимая ТВ-сетка <code>960×540</code> и режим <b>Overscan</b>.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Управление, VPN, семья и OTA</h3>
      <ul>
        <li><b>Обновления по воздуху (OTA)</b> — 1 клик в <code>⚙ → Проверить обновления</code>: скачивает подписанный APK с GitHub Releases и запускает установщик прямо на ТВ.</li>
        <li><b>Голосовой и мгновенный поиск приложений (`SearchModule`)</b> — нативная кнопка лупы в верхней панели для голосового поиска фильмов/приложений и живой фильтрации больших библиотек (30+ приложений).</li>
        <li><b>3 слота VPN / DPI + реальный IPv4 & YouTube-чек</b> — тихий 1-клик для Happ + слоты 2 и 3 (например, <b>ByeDPI</b> или запасной VPN) на отдельных кнопках пульта, плюс проверка реального внешнего IPv4 и доступности YouTube.</li>
        <li><b>Детский режим + PIN на отдельные приложения и VPN + Крупный режим (32" / для родителей)</b> — безопасный детский экран с выходом по PIN, защита отдельных приложений и VPN 4-стрелочным PIN-кодом (с защитой от подбора), автозапуск любимого ТВ-приложения через 3 с при старте и крупный интерфейс для родителей.</li>
        <li><b>USB Action Sheet + Полный 1-в-1 клон-бэкап + Геймпад (`L1/R1/X/Y`)</b> — выбор плеера (Nova/VLC/Kodi/X-plore) при вставке флешки, перенос настроек 1-в-1 с обоями и PIN, а также пакетная установка на несколько ТВ (`AirTV-Manager.ps1 -BatchIps`).</li>
        <li><b>Умные авто-модули</b> — скрытый в покое <b>мини-плеер</b>, авто-появляющаяся кнопка <b>USB</b> при подключении флешки, <b>Bluetooth / Сон / Перезагрузка</b>, <b>HDMI / AV</b>, <b>почасовая погода + город по IP</b> и <b>OLED-ночные часы</b>.</li>
        <li><b>Безопасный откат и бэкап</b> — встроенный Локальный ADB, JSON-бэкап (на ТВ и со смартфона) и двуязычность <b>RU / EN</b>.</li>
      </ul>
    </td>
  </tr>
</table>

---

## 7 тем и свои обои

Открываются через **`⚙ Настройки → Темы оформления`** или **долгим `OK` прямо на `⚙`**. Перелистывание `◀ ▶` показывает живую анимацию на весь экран в реальном времени; при запуске любого приложения анимация мгновенно ставится на паузу (`0% CPU`).

| Тема | Атмосфера |
| :--- | :--- |
| **Чёрный шёлк** | Спокойные монохромные шёлковые ленты с мягким бликом |
| **Зимняя ночь (Снег)** | Трёхслойный мягкий снегопад в тёмном зимнем небе с тёплым отблеском шампанского |
| **Новогодний боке** | Тёплые огни ёлки в глубоком оптическом 50mm f/1.2 боке и золотая пыльца |
| **Северное сияние** | Изумрудно-индиговые полярные волны и далёкие звёзды |
| **Тёплый камин** | Мягкий ночной отблеск очага и поднимающиеся угольки |
| **Звёздное небо** | Ночное звёздное небо с редкой падающей звездой |
| **Чистый чёрный OLED** | Статичный `#000000` без анимации — максимальный контраст на OLED |
| **Свои обои** | Любое фото с телефона (QR) или из `Download/airtv-wallpaper.jpg` с кинематографической виньеткой |

---

## Установка и откат в 1 клик

### Способ 1 — Через ПК (Windows, macOS или Linux — рекомендуется)

1. Скачайте **`AirTV-Launcher-7.0.0.zip`** со страницы [**Releases**](https://github.com/kudaevE/AirTV-Launcher/releases/latest) и распакуйте архив.
2. На телевизоре включите отладку по сети:  
   *Настройки → Настройки устройства → Об устройстве → 7 раз нажмите «Сборка» → Для разработчиков → Отладка по USB / сети*.
3. Запустите менеджер *(скрипт **сам скачает официальный `adb` от Google**, если его нет)*:
   - **Windows:** двойной клик по **`AirTV-Manager.bat`**
   - **macOS / Linux:** `chmod +x AirTV-Manager.sh && ./AirTV-Manager.sh`

```text
  [1] Установить AirTV Launcher (с резервной копией штатного лаунчера)
  [2] Обновить AirTV Launcher (сохранить все настройки)
  [3] Полный откат (вернуть штатный Android TV и удалить AirTV)
  [4] Проверить статус и свободную ОЗУ на телевизоре
```

### Способ 2 — Прямо на телевизоре без ПК

Установите **`airtv-launcher.apk`** с флешки или через *Send Files to TV*. При первом запуске откроется 3-шаговый **Мастер настройки** с автоопределением города по IP, назначением AirTV домашним экраном и безопасным откатом через встроенный **Локальный ADB** прямо с пульта ТВ (`⚙ → Откат и удаление AirTV`). Все последующие версии можно устанавливать в 1 клик через встроенный **OTA-апдейтер**.

---

## Частые вопросы

<details>
<summary><b>Как полностью вернуть стандартный экран Android TV, если не понравится?</b></summary>
<br>
В любой момент выберите <b><code>[3] Полный откат</code></b> в <code>AirTV-Manager.bat</code> / <code>AirTV-Manager.sh</code> или откройте <b><code>⚙ Настройки → Откат и удаление AirTV</code></b> прямо на телевизоре. Штатный лаунчер (Google TV / Android TV / Xiaomi / TCL / Sony) полностью включится обратно, а AirTV удалится без следа. Используется только обратимое <code>pm disable-user --user 0</code>.
</details>

<details>
<summary><b>Как настроить телевизор с телефона?</b></summary>
<br>
Откройте <b><code>⚙ Настройки → Настройка с телефона (QR)</code></b> и наведите камеру смартфона в той же Wi-Fi сети. Откроется тёмная веб-панель с темами, загрузкой своих обоев, поиском города, переименованием приложений и бэкапом JSON. Если на телевизоре в этот момент активен VPN, временно выключите его на минуту, чтобы смартфон смог подключиться по локальному IP. Как только вы закроете QR-окно на ТВ, сервер мгновенно остановится (<code>0% CPU</code>, порт закрыт).
</details>

<details>
<summary><b>Как переназначить фирменные кнопки пульта (Netflix / Prime / Mi / цветные)?</b></summary>
<br>
Откройте <b><code>⚙ Настройки → Кнопки пульта</code></b>. Если сверху горит оранжевый статус, нажмите <i>«Включить службу кнопок (в 1 клик)»</i> (при установке через <code>AirTV-Manager</code> служба уже включена). Затем нажмите <b><code>+ Добавить кнопку пульта</code></b>, нажмите нужную клавишу и выберите действие. Поддерживается любое количество кнопок, включая клавиши с <code>keyCode = 0</code> (по аппаратному <code>scanCode</code>), а также цифровые кнопки <code>1–9</code> (запуск Избранного) и <code>0</code> (Happ VPN).
</details>

<details>
<summary><b>Как работает тихое переключение Happ VPN в 1 клик?</b></summary>
<br>
AirTV использует официальные фоновые диплинки Happ (<code>happ://connect_without_ui</code> и <code>happ://disconnect_without_ui</code>) и следит за активным VPN-туннелем через <code>ConnectivityManager.NetworkCallback</code>. Переключение происходит мгновенно без открытия окна приложения; при долгом нажатии <code>OK</code> на кнопке VPN доступна проверка внешнего IP и страны.
</details>

<details>
<summary><b>Как перенести настройки на второй телевизор?</b></summary>
<br>
Откройте <b><code>⚙ Настройки → Сохранить резервную копию</code></b> (или скачайте JSON прямо с телефона через QR-панель). На втором ТВ нажмите <b><code>Восстановить из копии</code></b> — перенесутся темы, акценты, порядок избранного, переименования приложений, город погоды и назначенные кнопки пульта.
</details>

---

## Сборка из исходников

Сборка не требует Gradle или Android Studio — нужны только **JDK 17+** и **Android SDK** (`platforms/android-35`, `build-tools/35.0.0`):

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1 -Release
# Готовый выровненный и подписанный APK -> build\airtv-launcher.apk
```

<details>
<summary><b>Структура проекта (чистая Java 11, 0 зависимостей)</b></summary>

```text
src/com/airtv/launcher/
├── MainActivity.java            # Главный экран, D-Pad/цифры 1–9, PIN-проверка, шторки
├── ObsidianBackdropView.java    # 7 тем оформления + движок своих обоев (0% CPU в фоне)
├── ThemeOverlay.java            # Живая галерея предпросмотра тем
├── AppTileView.java             # Карточки, чистые постеры, живая сортировка ◀ ▶ и VPN-тумблер
├── CardArtwork.java             # 25+ студийных тёмных карточек и авто-приглушение баннеров
├── WebConfigServer.java         # On-demand Wi-Fi HTTP-сервер настройки со смартфона
├── WebConfigOverlay.java        # ТВ-шторка QR-кода (автостоп сервера при закрытии)
├── QrCodeView.java              # Чистый ISO/IEC 18004 QR-кодер с Reed-Solomon GF(256)
├── PinLockOverlay.java          # Родительский PIN-замок из 4 стрелок пульта
├── AirFileProvider.java         # Zero-AndroidX ContentProvider для OTA-установки APK
├── VpnModule.java               # Happ VPN в 1 клик, NetworkCallback, автопоиск VPN и IP-чек
├── HappToggleService.java       # Глобальный перехват кнопок пульта (keyCode + scanCode)
├── MediaControlHub.java         # Event-driven MediaSession контроллер
├── MusicModule.java             # Умный авто-мини-плеер на главном экране
├── UsbModule.java               # Авто-появляющаяся кнопка USB-накопителей
├── RamModule.java               # Монитор ОЗУ, Bluetooth, Wi-Fi, OLED-часы, Сон и Перезагрузка
├── WeatherService.java          # Open-Meteo (почасовая + 5 дней) + IP-геолокация города
├── WeatherOverlay.java          # Почасовая лента и 5-дневная шкала температур
├── InputsModule.java            # Аппаратные входы HDMI / AV (TvInputManager)
├── LocalAdb.java                # Чистый Java-клиент локального ADB (RSA-2048)
├── SetupOverlay.java            # Мастер первого запуска (IP-город) и 1-клик откат
├── SettingsOverlay.java         # Цельные меню с мини-тумблерами, OTA, обоями и PIN
├── SettingsBackup.java          # JSON бэкап/восстановление + OTA-загрузчик GitHub Releases
└── IdleClockOverlay.java        # OLED-ночные часы со сдвигом пикселей
```

</details>

---

<div align="center">

<img src="docs/brand/logo.png" alt="AirTV Logo" width="56" />

<br>

<sub><b>AirTV Launcher</b> · Apache License 2.0 · <a href="CHANGELOG.md">История версий</a> · <a href="README.en.md">English</a> · <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">Скачать последний релиз</a></sub>

</div>
