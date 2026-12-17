[English](README.md) | [Русский](README.ru.md)

# <p align="center"><img src="docs/screenshots/logo.png" width="96" height="96" alt="Pixelflow Logo"><br>Pixelflow</p>

<p align="center">
  <b>VPN-клиент для Windows и Android на базе Xray-core с интерфейсом в стиле Google Material Design 3.</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT">
  <img src="https://img.shields.io/badge/Core-Xray--core-purple.svg" alt="Xray-core">
  <img src="https://img.shields.io/badge/Platform-Windows%20%7C%20Android-informational.svg" alt="Platforms">
  <img src="https://img.shields.io/badge/Style-Material%203-brightgreen.svg" alt="Material 3">
</p>

---

## 📦 Downloads

Все готовые сборки доступны в разделе [**Releases**](https://github.com/anglezz-awp/Pixelflow/releases):

* **Windows** — Установщик (`.exe`)
* **Android** — Пакет приложения (`.apk`)

> В репозитории находятся два клиента, которые используют общие подходы к протоколам, маршрутизации и подпискам:
> * **Windows:** десктопный клиент на **Tauri v2, Rust, TypeScript/Vite и Material Web**, со встроенными Xray-core, `tun2socks` и Wintun в виде sidecar-бинарников и ресурсов под x64.
> * **Android:** нативное приложение на **Kotlin, Jetpack Compose Material 3 и `libv2ray.aar` (Xray-core)**, использующее `hevtunnel` для работы с TUN-трафиком.
>
> *Примечание: интерфейс приложения в данный момент выполнен на русском языке.*

---

## 📸 Screenshots

### Windows

![Pixelflow on Windows](docs/screenshots/windows-v0.2.5.png)

### Android

![Pixelflow on Android](docs/screenshots/android-v0.2.5.png)

---

## 🖥️ Клиент для Windows

Десктопный клиент для Windows 10/11 (x64) с интерфейсом в стиле Material Design 3.

### ✨ Возможности

* **Интерфейс и тема**
  * Системная, светлая и тёмная темы.
  * Стили палитры Tonal Spot и Monochrome с генерацией цветов по HCT.
  * Опциональная синхронизация с акцентным цветом Windows из реестра или выбор своего базового цвета.
  * Безрамочное окно, боковая навигация, SVG-флаги стран и живой график трафика.
* **Режимы подключения**
  * **Системный прокси:** настраивает прокси Windows с сохранением и восстановлением предыдущих параметров.
  * **Режим TUN:** Xray-core + `tun2socks` + `wintun.dll`, требует прав администратора (с предложением перезапуска через UAC), пускает адрес VPN-сервера в обход туннеля и привязывает исходящие подключения к физическому сетевому адаптеру.
  * Управление из системного трея: подключение/отключение, смена режима работы, показ окна и выход; при закрытии окно сворачивается в трей.
  * Автоподключение при запуске, старт свёрнутым и автозапуск вместе с Windows.
* **Маршрутизация и раздельное туннелирование**
  * Пресеты: **Smart RU Direct** (российские домены/IP и зоны `.ru`/`.рф`/`.su` напрямую, реклама блокируется), **Global Proxy** и **Targeted Proxy**.
  * Пользовательские правила с действиями `Proxy`, `Direct` или `Block` и условиями по домену, суффиксу домена, ключевому слову, IP/CIDR, набору правил, имени процесса и пути к процессу.
  * Раздельное туннелирование по процессам с выбором запущенных программ: выключено, исключить выбранные процессы или пускать через прокси только выбранные.
  * Настройка портов SOCKS5/HTTP (по умолчанию `2080`/`2081`), доступа из локальной сети, IPv6, TUN MTU, DNS-серверов и FakeIP.
  * Просмотр и копирование сгенерированного `config.json` для Xray.
* **Импорт и подписки**
  * Импорт из списка ссылок/текста, подписок в Base64, Clash YAML или Xray JSON.
  * Быстрый импорт из буфера обмена (`Ctrl+V`), из файла с QR-кодом или захват QR-кода с экрана.
  * Управление подписками: обновление и удаление, отображение расхода трафика и срока действия, фоновое автообновление (выключено, 6, 12 или 24 часа).
  * Запросы подписок отправляют заголовки `X-HWID` (`MachineGuid` Windows или заданное значение), `X-Device-OS`, `X-Ver-OS` и `X-Device-Model`, а также умеют автоматически перебирать User-Agent по пресетам клиентов.
* **Мониторинг и надёжность**
  * Проверка задержки по TCP (таймаут 3 сек) для одного сервера, подписки или всех серверов с сортировкой по пингу.
  * Фильтры серверов (все, ручные или по подписке) и проверка пинга/удаление для отдельного сервера.
  * Проверка внешнего IP через локальный HTTP-прокси при активном подключении.
  * Живой график скорости загрузки/отдачи и мониторинг CPU/RAM для всей системы либо для связки Pixelflow + Xray.
  * Просмотр логов ядра с фильтрацией по уровню, поиском, автопрокруткой и очисткой.
  * Восстановление после сбоя или некорректного завершения: возвращает настройки прокси Windows, чистит маршруты TUN и отслеживает незавершённые сессии через `active_session.lock`.

### 🌐 Протоколы и транспорты

* **Генерация конфигов для подключения:** VLESS, VMess, Trojan, Shadowsocks и WireGuard (с опциональным Mux).
* **Транспорты:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP и QUIC.
* **Безопасность и транспорт:** TLS и REALITY (SNI, ALPN, fingerprint, флаг insecure, публичный ключ и short ID для REALITY).
* **Сырые профили Xray JSON:** сохраняют конфигурации с несколькими outbound, а также секции `balancer` и `observatory`.

---

## 📱 Клиент для Android

Нативный клиент для Android 8.0+ (API 26+) на Kotlin, Jetpack Compose Material 3, MaterialKolor и Xray-core через `libv2ray.aar`.

### ✨ Возможности

* **Подключение и фоновая работа**
  * **Режим VPN (TUN):** `VpnService` + `hevtunnel` TProxy + Xray-core, весь трафик устройства направляется через VPN.
  * **Режим локального прокси:** открывает порты SOCKS5/HTTP от Xray для других приложений.
  * Уведомление foreground-сервиса и плитка в быстрых настройках для быстрого подключения и отключения.
  * Автоподключение после перезагрузки устройства, если разрешение на VPN уже выдано.
  * Периодическое обновление подписок через WorkManager (выключено, 6, 12 или 24 часа).
  * Экономия батареи: опрос трафика и памяти ставится на паузу в фоне и при выключенном экране.
* **Серверы и подписки**
  * Сворачиваемые группы подписок с фильтрами по всем серверам, ручным серверам или конкретной подписке.
  * Карточки подписок с расходом трафика, датой окончания и кнопками обновления/удаления.
  * Переопределение маскировки устройства для отдельной подписки.
  * Проверка пинга одного или всех серверов, сортировка по задержке и выбор метода проверки: TCP, ICMP, HTTP HEAD или HTTP GET (с резервным переходом на TCP при необходимости).
  * Импорт по ссылке подписки, из буфера обмена, сканированием QR-кода камерой или из картинки в галерее (список ссылок, Base64, Xray JSON, Clash YAML).
  * Поддержка пресетов/своего User-Agent, автоматического fallback по User-Agent, `X-HWID` и заголовков устройства при запросах подписок.
* **Маршрутизация и раздельное туннелирование**
  * Те же три пресета: **Smart RU Direct**, **Global Proxy** и **Targeted Proxy**.
  * Пользовательские правила с действиями `Proxy`, `Direct` или `Block` по домену, суффиксу, ключевому слову, IP/CIDR или набору правил.
  * Раздельное туннелирование по установленным пакетам Android: выключено, исключить выбранные приложения или пускать только выбранные.
  * Настройка портов SOCKS5/HTTP, доступа из локальной сети, IPv6, MTU для TUN (1500/1400/1280), удалённого/прямого DNS и FakeIP.
  * Просмотр и копирование сгенерированного конфига Xray.
* **Интерфейс и маскировка устройства**
  * Основные разделы: Главная, Серверы, Маршрутизация и Настройки.
  * Динамические цвета Material You на Android 12+, стили Tonal Spot/Monochrome, выбор базового цвета и системная/светлая/тёмная темы.
  * Главный экран со статусом подключения, активным сервером, таймером сессии, графиком трафика, проверкой внешнего IP и показателями памяти приложения/устройства.
  * Пресеты маскировки устройства (Windows 11 PC, iPhone / iOS, macOS, реальное Android-устройство или свой профиль) с настройкой User-Agent, `X-HWID` (Android ID, свой или случайный), `X-Device-OS`, `X-Ver-OS` и `X-Device-Model`.

### 🌐 Протоколы и транспорты

* **Генерация конфигов для подключения:** VLESS, VMess, Trojan, Shadowsocks и WireGuard (с опциональным Mux).
* **Транспорты:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP и QUIC.
* **Безопасность и транспорт:** TLS и REALITY (SNI, ALPN, fingerprint, флаг insecure, публичный ключ и short ID для REALITY).
* **Сырые профили Xray JSON:** сохраняют конфигурации с несколькими outbound, а также секции `balancer` и `observatory`.

---

## 📂 Структура репозитория

* `src/`, `src-tauri/` — клиент для Windows (фронтенд на TypeScript и бэкенд на Rust/Tauri).
* `android/` — клиент для Android (проект Gradle).
* `docs/screenshots/` — скриншоты репозитория (`windows.png`, `android.png` и `logo.png`).

---

## 🛠️ Сборка из исходников

### Windows (x64)

#### Требования
* Windows 10/11 x64
* Node.js 20+ и npm
* Тулчейн Rust stable MSVC (`stable-x86_64-pc-windows-msvc`)
* Visual Studio Build Tools с компонентом *Desktop development with C++* и Windows SDK
* Microsoft Edge WebView2 Runtime

Бинарники и ресурсы под x64 уже лежат в репозитории: `src-tauri/binaries/` (`xray-x86_64-pc-windows-msvc.exe`, `tun2socks-x86_64-pc-windows-msvc.exe`) и `src-tauri/resources/` (`wintun.dll`, `geoip.dat`, `geosite.dat`).

#### Сборка и тесты
```powershell
npm install
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri build
```

Установщик NSIS собирается в `src-tauri/target/release/bundle/nsis/`.

Режим разработки:
```powershell
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri dev
```

Unit-тесты бэкенда на Rust:
```powershell
cargo +stable-x86_64-pc-windows-msvc test --manifest-path src-tauri/Cargo.toml --lib
```

### Android

#### Требования
* JDK 17
* Android SDK Platform 37 (`compileSdk` / `targetSdk` 37)
* Android SDK, настроенный через `ANDROID_HOME` или `android/local.properties` (`sdk.dir=...`)
* Минимальная версия Android: 8.0 (API 26)

Библиотека `android/app/libs/libv2ray.aar` уже добавлена в репозиторий, а Gradle wrapper скачает нужную версию Gradle автоматически.

#### Сборка
Из каталога `android/` в Windows:
```powershell
cd android
$env:JAVA_HOME = "<путь-к-jdk-17>"
$env:ANDROID_HOME = "<путь-к-android-sdk>"
.\gradlew.bat assembleDebug
```

Релизная сборка:
```powershell
.\gradlew.bat assembleRelease
```

Артефакты:
* Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
* Release APK: `android/app/build/outputs/apk/release/app-release.apk`

> Note: `android/app/build.gradle.kts` currently signs release builds with the debug signing config. Configure a release keystore and `signingConfig` before distributing release builds.

---

## ⚠️ Примечания и ограничения

* Ссылки Hysteria2 и TUIC распознаются парсером, но генерация конфигов для активного подключения по ним пока не реализована ни в Windows-, ни в Android-клиенте.
* Режим TUN в Windows требует прав администратора; системный прокси работает без повышения прав через UAC.
* Сборка для Windows ориентирована на x64 под комплект бинарников Xray и `tun2socks` (`x86_64-pc-windows-msvc`).

---

## 👥 Авторы и участники: 

* **[anglezz](https://github.com/anglezz-awp)** — Создатель идеи и разработчик Windows версии.
* **[pivozavr892-eng (Dima)](https://github.com/pivozavr892-eng)** — Создатель порта на Android и участник.

---


---

## 💖 Support the Project

Если вам нравится PixelFlow и вы хотите поддержать будущую разработку, улучшения, и новые функции, донат будет очень приятен: 

| Currency | Network | Address |
| :--- | :--- | :--- |
| **USDT** | **TRC-20 (Tron)** | `TRj1my5R7ge4rcHU7JneYR6nTS3om6hZSg` |

---


## 📄 Лицензия

Pixelflow распространяется под лицензией MIT. Подробности см. в файле [LICENSE](LICENSE).
