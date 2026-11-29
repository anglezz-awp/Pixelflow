# Pixelflow

Современный десктопный VPN-клиент для **Windows 10 / 11** на **Rust + Tauri v2 + TypeScript** с интерфейсом в стиле **Google Material Design 3 (Material You)** и ядром **Xray-core**.

## Основные возможности

- **Material Design 3 (Material You)**:
  - Генерация динамической палитры в пространстве **HCT** (`@material/material-color-utilities`), поддержка **Tonal Spot** и **Monochrome** (Pixel-стиль), синхронизация с акцентом Windows и светлая/тёмная/системная темы.
  - Кастомный frameless titlebar, полноразмерный Navigation Rail, Expressive FAB с morph-анимацией, тональные поверхности без грубых теней, векторные SVG-флаги стран.
- **Ядро Xray-core v26+ (встроено как sidecar)**:
  - Полная поддержка **VLESS** (`XTLS-Reality`, `xtls-rprx-vision`), **VMess**, **Trojan**, **Shadowsocks**, **WireGuard**, транспортов `raw/tcp`, `ws`, `grpc`, `httpupgrade`, `xhttp` (`extra` / `xmux`), балансировщиков (`balancers` / `observatory`) и `Mux`.
  - Режимы работы: **Системный прокси** (с бекапом и откатом реестра) и **TUN** (`tun2socks` + `wintun.dll` с UAC, привязкой `sockopt.interface` к физическому адаптеру и исключением серверных IP).
- **Умная маршрутизация (РФ) и Split Tunneling**:
  - Встроенные пресеты: *«Умный обход (РФ напрямую)»* (`geoip:ru`, `geosite:category-ru`, `.ru`/`.рф`/`.su`, блокировка рекламы и NetBIOS UDP), *«Глобальный прокси»*, *«Точечный режим»*.
  - Split Tunneling по `.exe` процессам Windows, настройка портов `SOCKS5`/`HTTP`, `Allow LAN`, `IPv6`, `MTU`, раздельный DNS и `FakeDNS`.
- **Импорт и подписки**:
  - Поддержка ссылок, Base64-подписок, Clash/Mihomo YAML, JSON-массивов Xray-профилей, вставки по `Ctrl+V`, QR-кодов с экрана и из файлов.
  - Передача `X-HWID` (системный `MachineGuid` или кастомный) и перебор `User-Agent`, фоновое автообновление подписок.
- **Anti-Dead-Net и мониторинг**:
  - Автоматический сброс прокси и маршрутов при выходе, краше, закрытии или выключении/перезагрузке Windows (`WM_QUERYENDSESSION`, `SetConsoleCtrlHandler`, `active_session.lock`).
  - Live-график трафика (`StatsService`), мониторинг CPU/RAM (Весь ПК ↔ Pixelflow + Ядро) и проверка внешнего IP.

## Сборка из исходников (Windows x64)

### Требования
- **Node.js** 20+
- **Rust** (`stable-x86_64-pc-windows-msvc`) + Visual Studio Build Tools (C++)

### Команды
```powershell
npm install
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri build
```

Для запуска в режиме разработки:
```powershell
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri dev
```

Для прогона unit-тестов бэкенда:
```powershell
cargo +stable-x86_64-pc-windows-msvc test --manifest-path src-tauri/Cargo.toml --lib
```
