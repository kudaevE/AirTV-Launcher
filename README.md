<div align="center">

<img src="docs/brand/hero-banner.png" alt="AirTV Launcher — Lightweight Cinema Android TV Launcher" width="100%" />

<br>

### Ультралёгкий кинематографический лаунчер для Android TV / Google TV

Создан с нуля на чистой Java для телевизоров и приставок с **1 ГБ ОЗУ** —  
без рекламы, без рекомендаций, без Gradle и без фоновой нагрузки.

<p>
  <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">
    <img src="https://img.shields.io/badge/Скачать-v3.3.0-10B981?style=for-the-badge&logo=android&logoColor=white" alt="Download v3.3.0" />
  </a>
  <img src="https://img.shields.io/badge/APK-~197%20КБ-14161B?style=for-the-badge" alt="APK Size 197 KB" />
  <img src="https://img.shields.io/badge/Android%20TV-8.0%20–%2015%2B-14161B?style=for-the-badge" alt="Android TV 8.0+" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Apache-2.0-14161B?style=for-the-badge" alt="Apache 2.0 License" />
  </a>
</p>

<p>
  <a href="#галерея-интерфейса">Галерея</a> •
  <a href="#возможности">Возможности</a> •
  <a href="#7-тем-оформления">Темы</a> •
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
  <sub><i>Главный экран на Xiaomi Mi TV (Android 11, 1.4 ГБ ОЗУ): тема «Зимняя ночь», встроенный шрифт Manrope, 654 МБ свободно.</i></sub>
</div>

<br>

## Почему AirTV Launcher?

На телевизорах с 1–1.5 ГБ оперативной памяти штатный лаунчер Android TV / Google TV занимает до 250 МБ ОЗУ и тормозит из-за рекламных баннеров и бесконечных рекомендаций. **AirTV** написан с нуля напрямую под чистый Android SDK (`aapt2 → javac → d8`), не содержит ни одной сторонней библиотеки и полностью засыпает до `0% CPU`, когда вы смотрите фильм или играете.

| Параметр | AirTV Launcher 3.3 | Штатный Android TV / Google TV |
| :--- | :--- | :--- |
| **Размер APK** | **197 КБ** *(включая вариативный шрифт Manrope)* | 60 – 150+ МБ |
| **Память ОЗУ** | **~27–33 МБ** *(Java Heap ~2.7 МБ)* | 80 – 250+ МБ |
| **Сторонние зависимости** | **0** *(чистая Java 11, без Gradle / AndroidX / Kotlin)* | Play Services, реклама, телеметрия |
| **Нагрузка в фоне** | **0% CPU** при просмотре видео и игр | Постоянная фоновая подгрузка лент |
| **Совместимость** | **Android TV / Google TV / AOSP 8.0 – 15+** *(API 26–35+)* | Привязка к конкретной прошивке |

---

## Галерея интерфейса

> Все скриншоты сняты вживую с реального телевизора **Xiaomi Mi TV**.

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/themes-bokeh.png" alt="Галерея из 7 тем с живым предпросмотром" />
      <br><sub><b>Живая галерея из 7 тем</b> — мгновенный предпросмотр <code>◀ ▶</code> прямо за часами</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/happ-switch.png" alt="Живая карточка-тумблер Happ VPN" />
      <br><sub><b>Живая карточка-тумблер Happ / VPN</b> — тихое вкл/выкл в 1 клик без открытия окна</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/studio-cards.png" alt="Единый тёмный стиль карточек" />
      <br><sub><b>Студийный тёмный стиль карточек</b> — векторные карточки и авто-приглушение белых баннеров</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/remote-keys.png" alt="Мульти-переназначение кнопок пульта" />
      <br><sub><b>Любое число кнопок пульта</b> — перехват Netflix / Prime / цветных клавиш по <code>scanCode</code></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/weather.png" alt="Погода в стиле Apple Weather" />
      <br><sub><b>Погода (Open-Meteo, без ключа)</b> — пропорциональная шкала мин/макс температур</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/settings.png" alt="Обсидиановая шторка настроек" />
      <br><sub><b>Цельные обсидиановые меню</b> — физические мини-тумблеры и отступы Overscan</sub>
    </td>
  </tr>
</table>

---

## Возможности

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Дизайн и типографика</h3>
      <ul>
        <li><b>Встроенный шрифт Manrope</b> (OFL 1.1) — лёгкие табличные цифры для часов и чистая кириллица.</li>
        <li><b>Адаптивная ТВ-сетка <code>960×540</code></b> — идеальные пропорции на 720p, 1080p, 4K и любых китайских приставках.</li>
        <li><b>Режим Overscan</b> — увеличенные безопасные поля для старых телевизоров.</li>
        <li><b>Единый тёмный стиль карточек</b> — студийные обложки для YouTube, SmartTube, Google Play, Send Files to TV, Lampa, TorrServe, Настроек, Часов, Файлов, Live TV и Проигрывателя.</li>
        <li><b>Живая сортировка</b> — перестановка избранного стрелками <code>◀ ▶</code> прямо на главном экране.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Управление, VPN и комфорт</h3>
      <ul>
        <li><b>Happ / VPN в 1 клик</b> — физический тумблер прямо на карточке и статус в верхней панели; тихое переключение без открытия окна (<code>happ://connect_without_ui</code>).</li>
        <li><b>Мульти-кнопки пульта</b> — назначайте сколько угодно ненужных клавиш на VPN, медиа, Яндекс Музыку, HDMI, темы или любое приложение + запасной режим <i>«Удержание Назад → VPN»</i>.</li>
        <li><b>Умный авто-мини-плеер</b> — невидим в простое, появляется с обложкой и <code>⏮ ⏯ ⏭</code> только при фоновой музыке.</li>
        <li><b>Входы HDMI / AV</b>, <b>погода Open-Meteo</b>, монитор ОЗУ, тихий индикатор обрыва Wi-Fi и <b>OLED-ночные часы</b>.</li>
        <li><b>Безопасный откат и бэкап</b> — встроенный Локальный ADB, Мастер запуска, JSON-бэкап и двуязычность <b>RU / EN</b>.</li>
      </ul>
    </td>
  </tr>
</table>

---

## 7 тем оформления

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

---

## Установка и откат в 1 клик

### Способ 1 — Через ПК (Windows, рекомендуется)

1. Скачайте **`AirTV-Launcher-3.3.0.zip`** со страницы [**Releases**](https://github.com/kudaevE/AirTV-Launcher/releases/latest) и распакуйте архив.
2. На телевизоре включите отладку по сети:  
   *Настройки → Настройки устройства → Об устройстве → 7 раз нажмите «Сборка» → Для разработчиков → Отладка по USB / сети*.
3. Запустите **`AirTV-Manager.bat`** *(скрипт **сам скачает официальный `adb` от Google**, если его нет на ПК)* и введите IP телевизора:

```text
  [1] Установить AirTV Launcher (с резервной копией штатного лаунчера)
  [2] Обновить AirTV Launcher (сохранить все настройки)
  [3] Полный откат (вернуть штатный Android TV и удалить AirTV)
  [4] Проверить статус и свободную ОЗУ на телевизоре
```

### Способ 2 — Прямо на телевизоре без ПК

Установите **`airtv-launcher.apk`** с флешки или через *Send Files to TV*. При первом запуске откроется 3-шаговый **Мастер настройки**, который умеет назначить AirTV домашним экраном и безопасно откатиться назад через встроенный **Локальный ADB** прямо с пульта ТВ (`⚙ → Откат и удаление AirTV`).

---

## Частые вопросы

<details>
<summary><b>Как полностью вернуть стандартный экран Android TV, если не понравится?</b></summary>
<br>
В любой момент выберите <b><code>[3] Полный откат</code></b> в <code>AirTV-Manager.bat</code> на ПК или откройте <b><code>⚙ Настройки → Откат и удаление AirTV</code></b> прямо на телевизоре. Штатный лаунчер (Google TV / Android TV / Xiaomi / TCL / Sony) полностью включится обратно, а AirTV удалится без следа. Никакие системные приложения при установке не удаляются — используется только обратимое <code>pm disable-user --user 0</code>.
</details>

<details>
<summary><b>Как переназначить фирменные кнопки пульта (Netflix / Prime / Mi / цветные)?</b></summary>
<br>
Откройте <b><code>⚙ Настройки → Кнопки пульта</code></b>. Если сверху горит оранжевый статус, нажмите <i>«Включить службу кнопок (в 1 клик)»</i> (при установке через <code>AirTV-Manager.bat</code> служба уже включена автоматически). Затем нажмите <b><code>+ Добавить кнопку пульта</code></b>, нажмите нужную клавишу и выберите действие. Поддерживается любое количество кнопок, включая клавиши с <code>keyCode = 0</code> (по аппаратному <code>scanCode</code>).
</details>

<details>
<summary><b>Как работает тихое переключение Happ VPN в 1 клик?</b></summary>
<br>
AirTV использует официальные фоновые диплинки Happ (<code>happ://connect_without_ui</code> и <code>happ://disconnect_without_ui</code>) и следит за активным VPN-туннелем через <code>ConnectivityManager.NetworkCallback</code>. Переключение происходит мгновенно без открытия окна приложения, без специальных прав и без расхода батареи/CPU.
</details>

<details>
<summary><b>Как перенести настройки на второй телевизор?</b></summary>
<br>
Откройте <b><code>⚙ Настройки → Сохранить резервную копию</code></b> — файл сохранится в <code>Download/airtv-backup.json</code>. Скопируйте его в папку <code>Download</code> на другом ТВ и нажмите <b><code>Восстановить из копии</code></b>.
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
├── MainActivity.java            # Главный экран, D-Pad фокус, слои и шторки
├── ObsidianBackdropView.java    # 7 тем оформления (0% CPU в фоне)
├── ThemeOverlay.java            # Живая галерея предпросмотра тем
├── AppTileView.java             # Карточки, живая сортировка ◀ ▶ и VPN-тумблер
├── CardArtwork.java             # Студийные векторные карточки и авто-приглушение
├── VpnModule.java               # Happ VPN в 1 клик и NetworkCallback
├── HappToggleService.java       # Глобальный перехват кнопок пульта (keyCode + scanCode)
├── MediaControlHub.java         # Event-driven MediaSession контроллер
├── MusicModule.java             # Умный авто-мини-плеер на главном экране
├── WeatherService.java          # Open-Meteo (без API-ключа) + геокодер городов
├── WeatherOverlay.java          # Прогноз со шкалой мин/макс температур
├── InputsModule.java            # Аппаратные входы HDMI / AV (TvInputManager)
├── LocalAdb.java                # Чистый Java-клиент локального ADB (RSA-2048)
├── SetupOverlay.java            # Мастер первого запуска и 1-клик откат
├── SettingsOverlay.java         # Цельные меню с мини-тумблерами и редактором кнопок
├── SettingsBackup.java          # JSON бэкап/восстановление и проверка обновлений
└── IdleClockOverlay.java        # OLED-ночные часы со сдвигом пикселей
```

</details>

---

<div align="center">

<img src="docs/brand/logo.png" alt="AirTV Logo" width="56" />

<br>

<sub><b>AirTV Launcher</b> · Apache License 2.0 · <a href="CHANGELOG.md">История версий</a> · <a href="https://github.com/kudaevE/AirTV-Launcher/releases/latest">Скачать последний релиз</a></sub>

</div>
