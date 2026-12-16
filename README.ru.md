[English](README.md) | [Русский](README.ru.md)

# Pixelflow

Pixelflow — VPN-клиент для Windows и Android на базе **Xray-core**. В репозитории находятся две отдельные реализации с общими принципами работы с протоколами, маршрутизацией и подписками:

- **Windows:** десктопное приложение на **Tauri v2, Rust, TypeScript/Vite и Material Web**; Xray-core, `tun2socks` и Wintun поставляются как x64-sidecar-файлы и ресурсы для Windows.
- **Android:** нативное приложение на **Kotlin, Jetpack Compose Material 3 и встроенном `libv2ray.aar` (Xray-core)**; для обработки TUN-трафика используется `hevtunnel`.

> Интерфейс приложений сейчас на русском языке.

## Скриншоты

### Windows

![Pixelflow в Windows](docs/screenshots/windows.png)

### Android

![Pixelflow на Android](docs/screenshots/android.png)

> Файлы скриншотов пока не добавлены в репозиторий. Поместите скриншот Windows-клиента в `docs/screenshots/windows.png`, а скриншот Android-клиента — в `docs/screenshots/android.png`; после этого изображения выше будут отображаться в обоих README.

## Клиент для Windows

Windows-приложение — десктопный клиент для Windows 10/11 (x64) с интерфейсом в стиле Material Design 3.

### Возможности

- **Интерфейс Material 3 / Material You**
  - Системная, светлая и тёмная темы.
  - Стили палитры Tonal Spot и Monochrome с генерацией цветов в пространстве HCT.
  - Синхронизация с акцентным цветом Windows из реестра или собственный seed-цвет.
  - Frameless-окно, боковая навигационная панель, SVG-флаги стран и живой график трафика.
- **Режимы подключения**
  - **Системный прокси:** настраивает системный прокси Windows с резервным копированием и восстановлением предыдущих параметров.
  - **TUN-режим:** Xray-core + `tun2socks` + `wintun.dll`, требует прав администратора (в приложении есть перезапуск через UAC), исключает IP VPN-сервера из туннеля и привязывает outbound-соединения к физическому сетевому адаптеру.
  - Меню в системном трее: подключение/отключение, переключение режима, открытие окна и выход. Закрытие окна сворачивает приложение в трей.
  - Автоподключение при запуске, запуск свёрнутым в трей и автозапуск вместе с Windows.
- **Маршрутизация и Split Tunneling**
  - Пресеты: **«Умный обход (РФ напрямую)»** (российские домены/IP и зоны `.ru`/`.рф`/`.su` напрямую, блокировка рекламы), **«Глобальный прокси»** и **«Точечный режим»**.
  - Пользовательские правила с действиями `Proxy`, `Direct` или `Block`. Движок маршрутизации поддерживает совпадения по домену, суффиксу домена, ключевому слову, IP/CIDR, rule-set, имени процесса и пути процесса.
  - Split Tunneling по процессам Windows с выбором из запущенных процессов: выключено, исключить выбранные процессы из VPN или проксировать только выбранные процессы.
  - Настройка портов SOCKS5/HTTP (по умолчанию `2080`/`2081`), Allow LAN, IPv6, MTU для TUN, DNS-серверов и FakeIP.
  - Предпросмотр и копирование сгенерированного Xray-конфига `config.json`.
- **Импорт и подписки**
  - Импорт из списка URI/текста, Base64-подписок, Clash YAML и Xray JSON.
  - Быстрый импорт из буфера обмена (`Ctrl+V`), QR-кодов из файла изображения и QR-кодов, захваченных с экрана.
  - Подписки по URL с обновлением и удалением, отображением расхода трафика и срока действия, а также фоновым автообновлением (6, 12 или 24 часа либо выключено).
  - Запросы подписок передают `X-HWID` (`MachineGuid` Windows или своё значение) и заголовки `X-Device-OS`, `X-Ver-OS`, `X-Device-Model`, а также автоматически перебирают User-Agent из списка популярных клиентов.
- **Мониторинг и надёжность**
  - Проверка задержки по TCP (таймаут 3 секунды) для одного сервера, всех серверов или подписки; сортировка серверов по пингу.
  - Фильтрация серверов по подпискам и ручным серверам, пинг и удаление отдельных серверов.
  - Проверка внешнего IP через локальный HTTP-прокси при активном подключении.
  - Живой график входящего/исходящего трафика и мониторинг CPU/RAM для всей системы или для Pixelflow вместе с ядром Xray.
  - Просмотр логов ядра с фильтрами по уровню, поиском, автопрокруткой и очисткой.
  - Очистка при сбое и завершении работы: восстановление прокси Windows, удаление TUN-маршрутов и использование файла `active_session.lock` для восстановления после некорректного выхода.

### Протоколы и транспорты

- **Генерация конфигурации:** VLESS, VMess, Trojan, Shadowsocks, WireGuard; опционально с Mux.
- **Транспорты:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, QUIC.
- **Безопасность и транспорт:** TLS и REALITY (SNI, ALPN, fingerprint, флаг insecure, публичный ключ и short ID REALITY).
- **Исходные Xray JSON-профили:** multi-outbound-конфигурации, секции `balancer` и `observatory` сохраняются при формировании итогового конфига.

> Ссылки Hysteria2 и TUIC распознаются парсером, но генератор конфигурации для Windows пока их не поддерживает и возвращает ошибку неподдерживаемого протокола. Для подключения используйте VLESS, VMess, Trojan, Shadowsocks или WireGuard.

## Клиент для Android

Android-приложение — нативный VPN-клиент для Android 8.0+ (API 26+), собранный на Kotlin, Jetpack Compose Material 3, MaterialKolor и Xray-core через `libv2ray.aar`.

### Возможности

- **Подключение и фоновая работа**
  - **Режим VPN (TUN):** `VpnService` + `hevtunnel` TProxy + Xray-core; весь трафик устройства проходит через VPN.
  - **Режим локального прокси:** открывает порты SOCKS5/HTTP Xray для использования другими приложениями.
  - Уведомление foreground-сервиса и плитка в быстрых настройках для подключения/отключения.
  - Автоподключение после перезагрузки устройства, если разрешение VPN уже выдано.
  - Периодическое обновление подписок через WorkManager (выключено, 6, 12 или 24 часа).
  - Энергосберегающая телеметрия: опрос трафика и памяти приостанавливается, когда приложение свёрнуто или экран выключен.
- **Серверы и подписки**
  - Серверы сгруппированы в сворачиваемые секции подписок; есть фильтры «Все», «Вручную» и по отдельным подпискам.
  - Карточки подписок показывают расход трафика, срок действия и кнопки обновления/удаления.
  - Переопределение маскировки устройства для отдельной подписки.
  - Проверка пинга одного сервера или всех серверов, сортировка по задержке и выбор метода: TCP, ICMP, HTTP HEAD или HTTP GET (с откатом на TCP при необходимости).
  - Импорт по URL подписки, из буфера обмена, через камеру (QR) или QR-изображение из галереи; парсеры поддерживают списки URI, Base64, Xray JSON и Clash YAML.
  - Запросы подписок поддерживают presets и свой User-Agent, автоматический перебор User-Agent, `X-HWID` и заголовки устройства.
- **Маршрутизация и Split Tunneling**
  - Те же три пресета: «Умный обход (РФ напрямую)», «Глобальный прокси» и «Точечный режим».
  - Пользовательские правила с действиями `Proxy`/`Direct`/`Block` и сопоставлением по домену, суффиксу, ключевому слову, IP/CIDR или rule-set.
  - Split Tunneling по установленным Android-пакетам: выключено, исключить выбранные приложения или пропускать через VPN только выбранные приложения.
  - Порты SOCKS5/HTTP, Allow LAN, IPv6, MTU для TUN (1500/1400/1280), remote/direct DNS и FakeIP.
  - Предпросмотр и копирование сгенерированной конфигурации Xray.
- **Интерфейс и маскировка устройства**
  - Четыре вкладки: «Главная», «Серверы», «Маршруты», «Настройки».
  - Динамические цвета Material You на Android 12+, стили Tonal Spot/Monochrome, собственные seed-цвета и системная/светлая/тёмная темы.
  - Главный экран со статусом подключения, активным сервером, таймером сессии, графиком трафика, проверкой внешнего IP и метриками памяти приложения и устройства.
  - Пресеты маскировки устройства: Windows 11 ПК, iPhone (iOS), macOS, реальный Android-девайс или свой профиль; настраиваются User-Agent, `X-HWID` (Android ID, свой или случайный), `X-Device-OS`, `X-Ver-OS` и `X-Device-Model`.

### Протоколы и транспорты

- **Генерация конфигурации:** VLESS, VMess, Trojan, Shadowsocks, WireGuard; опционально с Mux.
- **Транспорты:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, QUIC.
- **Безопасность и транспорт:** TLS и REALITY (SNI, ALPN, fingerprint, флаг insecure, публичный ключ и short ID REALITY).
- **Исходные Xray JSON-профили:** multi-outbound-конфигурации, секции `balancer` и `observatory` сохраняются.

> Ссылки Hysteria2 и TUIC распознаются парсером, но генератор конфигурации для Android пока их не поддерживает и сообщает об ошибке. Для подключения используйте VLESS, VMess, Trojan, Shadowsocks или WireGuard.

## Структура репозитория

- `src/`, `src-tauri/` — Windows-клиент (TypeScript-фронтенд и Rust/Tauri-бэкенд).
- `android/` — Android-клиент (проект Gradle).
- `docs/screenshots/` — ожидаемое расположение файлов `windows.png` и `android.png`, используемых в обоих README.

## Сборка из исходников

### Windows (x64)

#### Требования

- Windows 10/11 x64
- Node.js 20+ и npm
- Стабильный toolchain Rust MSVC (`stable-x86_64-pc-windows-msvc`)
- Visual Studio Build Tools с workload «Разработка классических приложений на C++» и Windows SDK
- Microsoft Edge WebView2 Runtime (обычно уже установлен в Windows 10/11)

В репозитории уже присутствуют x64-sidecar-файлы `src-tauri/binaries/xray-x86_64-pc-windows-msvc.exe` и `tun2socks-x86_64-pc-windows-msvc.exe`, а также `wintun.dll`, `geoip.dat` и `geosite.dat` в `src-tauri/resources/`.

#### Сборка и запуск

```powershell
npm install
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri build
```

NSIS-установщик появится в `src-tauri/target/release/bundle/nsis/`.

Режим разработки:

```powershell
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri dev
```

Unit-тесты Rust-бэкенда:

```powershell
cargo +stable-x86_64-pc-windows-msvc test --manifest-path src-tauri/Cargo.toml --lib
```

### Android

#### Требования

- JDK 17
- Android SDK Platform 37 (`compileSdk`/`targetSdk` 37)
- Android SDK, указанный через `ANDROID_HOME` или `android/local.properties` (`sdk.dir=...`)
- Минимальная поддерживаемая версия Android: 8.0 (API 26)

Библиотека Xray `android/app/libs/libv2ray.aar` уже включена в репозиторий. Gradle wrapper автоматически загрузит нужную версию Gradle.

#### Сборка

Из каталога `android/` в Windows:

```powershell
cd android
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

Для release-сборки:

```powershell
.\gradlew.bat assembleRelease
```

Результаты:

- Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- Release APK: `android/app/build/outputs/apk/release/app-release.apk`

> Примечание о подписи release-сборки: в `android/app/build.gradle.kts` release-сборка сейчас подписывается debug-конфигурацией. Перед распространением release APK настройте собственный keystore и release `signingConfig`.

## Примечания и ограничения

- Hysteria2 и TUIC распознаются из ссылок, но не могут использоваться для подключения: встроенные генераторы конфигурации Xray их не реализуют.
- TUN-режим в Windows требует прав администратора; для системного прокси повышение прав через UAC не требуется.
- Windows-сборка ориентирована на x64, поскольку встроенные sidecar-файлы Xray и `tun2socks` собраны как `x86_64-pc-windows-msvc`.

## Лицензия

Pixelflow распространяется по лицензии MIT. Подробности — в файле [LICENSE](LICENSE).
