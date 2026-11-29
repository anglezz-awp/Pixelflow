# PixelVPN — Спецификация бэкенда и ядра (`SPEC_BACKEND.md`)

Данный документ описывает внутреннюю логику Rust-бэкенда (`src-tauri/src/`) для Windows 10 и Windows 11.

---

## 1. Менеджер ядра `sing-box` (`core_manager.rs`)

### 1.1. Расположение файлов и автопроверка
Рабочая директория ядра: `%LOCALAPPDATA%\PixelVPN\bin\` (через `app.path().app_local_data_dir()`).
Обязательные бинарные артефакты:
- `sing-box.exe` (Windows `amd64`)
- `wintun.dll` (требуется для `TUN` режима на Windows)
- `geosite-ru.srs`, `geoip-ru.srs`, `geosite-ads.srs` (в подкаталоге `rulesets/`)

При запуске приложения вызывается `check_core_assets`:
- Проверяет наличие `sing-box.exe` и `wintun.dll`.
- Запускает `sing-box.exe version` (с `CREATE_NO_WINDOW`) для чтения текущей версии.
- Если файлы отсутствуют, UI получает статус и инициирует `download_core_assets`.

### 1.2. Загрузка с GitHub API и проверка SHA256
1. Запрос к `https://api.github.com/repos/SagerNet/sing-box/releases/latest` (с `User-Agent: PixelVPN/0.1.0`).
2. Поиск ассета, содержащего `windows-amd64.zip`, и файла контрольных сумм (`.sha256` / `checksums.txt`, если доступен в релизе).
3. Потоковая загрузка через `reqwest` (`bytes_stream()`) с регулярным эмиттингом события `core-download-progress`:
   - `status: "downloading"` с текущим `downloadedBytes`, `totalBytes`, `percent`.
4. Проверка SHA256 загруженного `.zip` (через `sha2::Sha256` + `hex::encode`). При несовпадении — удаление временного файла и возврат ошибки.
5. Распаковка `sing-box.exe` во временную папку и атомарная замена.
6. Загрузка `wintun.dll` (x64) с официального зеркала `wintun.net` / встроенного манифеста с проверкой SHA256.

### 1.3. Запуск процесса на Windows (`CREATE_NO_WINDOW`)
- `tokio::process::Command` с флагом `creation_flags(0x08000000)` (`CREATE_NO_WINDOW` из `windows` / `std::os::windows::process::CommandExt`), чтобы исключить появление чёрного окна консоли.
- Аргументы запуска: `run -c <app_data_dir>/config.json -D <app_data_dir>`.
- `stdout` и `stderr` перенаправляются через `Stdio::piped()` и читаются асинхронно построчно в фоновой задаче с отправкой в `core-log-line`.
- Перед запуском выполняется валидация конфигурации: `sing-box.exe check -c config.json`.

### 1.4. Повышение прав (UAC) для TUN-режима
- Перед стартом в режиме `ProxyMode::Tun` вызывается `network_win::is_elevated()` (проверка `TokenElevation` через `OpenProcessToken` + `GetTokenInformation`).
- Если процесс запущен без прав администратора:
  - Если пользователь выбрал запуск TUN — бэкенд не падает с ошибкой, а предлагает/выполняет `relaunch_as_admin()` через `ShellExecuteW` с глаголом `"runas"` и текущим путём к `.exe`, после чего корректно завершает текущий экземпляр.
  - Перед перезапуском сохраняется текущее состояние `AppConfig` (включая `proxyMode: "tun"` и `autoConnectOnStart` / флаг отложенного подключения).

### 1.5. Live-метрики и логи через Clash API
В `config.json` активируется `experimental.clash_api`:
```json
{
  "experimental": {
    "clash_api": {
      "external_controller": "127.0.0.1:9090"
    }
  }
}
```
После старта `sing-box`:
- WebSocket-подключение (`tokio-tungstenite`) к `ws://127.0.0.1:9090/traffic` → парсинг `{ "up": u64, "down": u64 }` каждую секунду, накопление `total_up_bytes` / `total_down_bytes` и отправка события `core-traffic-stats`.
- WebSocket-подключение к `ws://127.0.0.1:9090/logs?level=<log_level>` → отправка событий `core-log-line`.

### 1.6. Гарантированный Graceful Shutdown
Остановка ядра и откат системного прокси **гарантируются** во всех сценариях:
1. **Явное отключение (`disconnect_vpn`)**: закрытие WS-стримов, `child.kill()` / `TerminateProcess`, ожидание завершения, откат системного прокси в реестре.
2. **Закрытие окна (`tauri::WindowEvent::CloseRequested`)**: если включено сворачивание в трей — скрытие окна; при реальном выходе (`ExitRequested` / кнопка «Выход» в трее) — синхронная остановка `sing-box` и откат прокси до завершения процесса.
3. **Краш / паника (`std::panic::set_hook`)**: аварийный откат ключей реестра системного прокси и попытка завершения дочернего PID.
4. **Выключение / перезагрузка ПК (Windows)**: регистрация обработчика `SetConsoleCtrlHandler` / скрытого окна для `WM_QUERYENDSESSION` и `WM_ENDSESSION` → немедленный откат системного прокси и остановка `sing-box`.

---

## 2. Универсальный парсер и конвертер (`parser.rs`, `converter.rs`)

### 2.1. Поддерживаемые URI-схемы (`parser.rs`)
- `vless://uuid@host:port?type=tcp|ws|grpc|httpupgrade&security=tls|reality|none&sni=...&fp=...&pbk=...&sid=...&flow=xtls-rprx-vision&path=...&host=...&serviceName=...#name`
- `vmess://base64(json)` (стандартный формат v2rayN: `add`, `port`, `id`, `aid`, `scy`, `net`, `type`, `host`, `path`, `tls`, `sni`, `alpn`, `fp`, `ps`)
- `trojan://password@host:port?security=tls|reality&sni=...&type=...&alpn=...&fp=...#name`
- `ss://base64(method:password)@host:port#name` и `ss://base64(method:password@host:port)#name` (SIP002)
- `hysteria2://password@host:port?sni=...&insecure=1&obfs=salamander&obfs-password=...&upmbps=...&downmbps=...#name` (также алиас `hy2://`)
- `tuic://uuid:password@host:port?congestion_control=bbr&alpn=h3&sni=...#name`
- `wireguard://private_key@host:port?address=10.0.0.2/32&publickey=...&presharedkey=...&mtu=1420&reserved=0,0,0#name`

### 2.2. Подписки и Clash YAML
- Запрос по HTTP(S) с таймаутом 15 сек.
- Чтение HTTP-заголовков ответа:
  - `Subscription-Userinfo`: парсинг `upload=...; download=...; total=...; expire=...` в `SubscriptionUserInfo`.
  - `Profile-Title`: поддержка обычной строки и `base64:<encoded>` (UTF-8).
- Автоопределение формата тела ответа:
  1. Если валидный YAML с ключом `proxies:` → парсинг Clash/Mihomo профиля (`serde_yaml`) с маппингом типов `vless`, `vmess`, `trojan`, `ss`, `hysteria2`, `tuic`, `wireguard`.
  2. Иначе попытка Base64-декодирования (standard / URL-safe, с padding и без) → построчный разбор URI.
  3. Иначе построчный разбор как plain-text списка URI.

### 2.3. Декодирование QR-кодов
- **Из файла (`import_qr_from_file`)**: загрузка через `image::open()`, перевод в grayscale (`to_luma8()`), подготовка `rqrr::PreparedImage::prepare()`, декодирование всех найденных QR-кодов и передача содержимого в `import_from_text`.
- **С экрана (`import_qr_from_screen`)**: перечисление всех мониторов через `screenshots::Screen::all()`, захват изображения каждого монитора, конвертация в `image::GrayImage` и поиск QR-кодов через `rqrr`.

### 2.4. Конвертер в `sing-box` JSON (версия 1.11+ / 1.12+)
**Строгое требование**: конфигурация генерируется **без deprecated-полей** `sing-box` 1.11+ / 1.12+:
- В `inbounds`:
  - `mixed` (`127.0.0.1:<mixed_port>`) — всегда активен.
  - `tun` (`interface_name: "pixelvpn-tun"`, `address: ["172.19.0.1/30", "fdfe:dcba:9876::1/126"]`, `mtu`, `auto_route: true`, `strict_route`, `stack`) — активен только в `ProxyMode::Tun`. Без устаревших `sniff` / `sniff_override_destination` внутри `inbound` (сниффинг выполняется через правило маршрутизации `action: "sniff"`).
- В `outbounds`:
  - Выбранный прокси-узел с тегом `"proxy"` (поддержка `tls.utls` с `fingerprint`, `tls.reality` с `public_key` и `short_id`, `transport` для `ws`/`grpc`/`httpupgrade`, `multiplex` для `h2mux`/`smux`/`yamux`).
  - `{ "type": "direct", "tag": "direct" }`.
  - В `1.11+` вместо устаревших outbound `block` и `dns` используются действия правил маршрутизации `action: "reject"` и `action: "hijack-dns"`.
- В `route`:
  - Первые правила: `{ "action": "sniff" }` и `{ "protocol": "dns", "action": "hijack-dns" }`.
  - Использование `route.rule_set` (локальные бинарные `.srs` файлы) вместо удалённых полей `geosite` / `geoip`.
  - `default_domain_resolver` / `final`: `"proxy"` или `"direct"` в зависимости от пресета.
- В `dns`:
  - Формат серверов `1.11+`/`1.12+` (типизированные `https` / `tls` / `quic` / `udp` / `local` / `fakeip`), правила с `action: "route"` и `server`.

---

## 3. Маршрутизация, пресеты РФ и Split Tunneling (`routing.rs`)

### 3.1. Автозагрузка и обновление Rule-Set (`.srs`)
Используются скомпилированные бинарные `.srs` базы (формат SagerNet `sing-geosite` / `sing-geoip`):
- `geosite-ru.srs` (`geosite-category-ru`)
- `geoip-ru.srs` (`geoip-ru`)
- `geosite-ads.srs` (`geosite-category-ads-all`)

Хранятся в `%LOCALAPPDATA%\PixelVPN\rulesets\`. При отсутствии скачиваются автоматически при первом подключении или по кнопке обновления.

### 3.2. Пресеты маршрутизации
1. **«Умный обход (РФ напрямую)» (`SmartRuDirect`)**:
   - `ip_is_private: true` → `direct`
   - `rule_set: ["geosite-ads"]` → `reject`
   - `rule_set: ["geosite-ru", "geoip-ru"]` → `direct`
   - `domain_suffix: [".ru", ".xn--p1ai", ".su"]` (включая `.рф` в Punycode) → `direct`
   - Домены российских банков и госсервисов (`gosuslugi.ru`, `sberbank.ru`, `tbank.ru`, `vtb.ru`, `alfabank.ru`, `nalog.gov.ru`, `cbr.ru`, `mos.ru` и др.) → `direct`
   - Пользовательские правила (`custom_rules`)
   - `final`: `"proxy"`
2. **«Глобальный прокси» (`GlobalProxy`)**:
   - `ip_is_private: true` → `direct`
   - Пользовательские правила (`custom_rules`)
   - `final`: `"proxy"`
3. **«Точечный режим» (`TargetedProxy`)**:
   - `ip_is_private: true` → `direct`
   - Пользовательские правила (`custom_rules`) и правила Split Tunneling (`IncludeOnlySelected`) → `proxy`
   - `final`: `"direct"`

### 3.3. Split Tunneling по `.exe`
- Список процессов получается через Windows ToolHelp API (`CreateToolhelp32Snapshot`, `Process32FirstW`, `Process32NextW`) + `QueryFullProcessImageNameW` в `network_win.rs`.
- В `route.rules` добавляются правила с `process_name` (например `["chrome.exe", "discord.exe"]`) или `process_path`:
  - Режим `ExcludeSelected`: выбранные `.exe` → `action: "route", outbound: "direct"`.
  - Режим `IncludeOnlySelected`: выбранные `.exe` → `action: "route", outbound: "proxy"` (в сочетании с `final: "direct"`).

### 3.4. Раздельный DNS
- **Remote DNS** (по умолчанию `https://1.1.1.1/dns-query`, поддержка DoH/DoT/DoQ) — для трафика через `proxy`.
- **Direct DNS** (по умолчанию `https://77.88.8.8/dns-query` или локальный провайдерский) — для доменов, попадающих под `direct` правила (РФ-сегмент), чтобы российские сервисы резолвились на ближайшие CDN в РФ без утечек зарубежных запросов.
- **Bootstrap DNS** (`77.88.8.8`) — для резолва домена самого DoH/DoT-сервера.
- **Опциональный FakeIP**: при включении `enable_fake_ip` создаётся `fakeip` DNS-сервер (`198.18.0.0/15`, `fc00::/18`) для ускорения TUN-режима, при этом `direct`-домены исключаются из FakeIP-ответов.

---

## 4. Системный прокси Windows (`network_win.rs`)

Работа с ключом реестра:
`HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Internet Settings`

### Бекап и гарантированный откат
1. Перед включением прокси (`enable_system_proxy(port: u16)`):
   - Считываются текущие значения `ProxyEnable` (`DWORD`), `ProxyServer` (`String`), `ProxyOverride` (`String`).
   - Бекап сохраняется в память (`AppState`) и в файл `%LOCALAPPDATA%\PixelVPN\proxy_backup.json` (на случай краша и последующего восстановления при следующем запуске).
2. Запись новых значений:
   - `ProxyEnable = 1`
   - `ProxyServer = "127.0.0.1:<mixed_port>"`
   - `ProxyOverride = "localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.20.*;172.21.*;172.22.*;172.23.*;172.24.*;172.25.*;172.26.*;172.27.*;172.28.*;172.29.*;172.30.*;172.31.*;192.168.*;*.ru;*.su;*.xn--p1ai;<local>"`
3. Уведомление Windows/браузеров без перезагрузки: вызов `InternetSetOptionW(None, INTERNET_OPTION_SETTINGS_CHANGED, None, 0)` и `InternetSetOptionW(None, INTERNET_OPTION_REFRESH, None, 0)` (или через WinINet).
4. При отключении (`disable_system_proxy()`) или аварийном восстановлении при старте (если найден `proxy_backup.json` от некорректного завершения):
   - Восстанавливаются точные исходные значения `ProxyEnable`, `ProxyServer`, `ProxyOverride` (или удаляются, если их не было) и удаляется `proxy_backup.json`.
   - Повторный вызов `InternetSetOptionW`.
