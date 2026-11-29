# PixelVPN — Архитектура и контракты типов (`ARCHITECTURE.md`)

Данный документ является единым источником истины (Single Source of Truth) для архитектуры модулей, структур данных (Rust ↔ TypeScript), Tauri Commands и Tauri Events в проекте **PixelVPN**.

---

## 1. Дерево файлов проекта

```text
PixelVPN/
├── ARCHITECTURE.md
├── SPEC_BACKEND.md
├── SPEC_UI_M3.md
├── package.json
├── tsconfig.json
├── vite.config.ts
├── index.html
├── src/                                  # Frontend (Vite + TypeScript + Material Web 3)
│   ├── main.ts                           # Инициализация темы, store, роутера, подписок на Tauri Events
│   ├── styles.css                        # Глобальные стили, шрифты, токены M3, анимации
│   ├── api/
│   │   ├── types.ts                      # Строгие TS-типы, 1:1 зеркалящие models.rs
│   │   ├── commands.ts                   # Типизированные обёртки над invoke(...)
│   │   └── events.ts                     # Типизированные подписки на listen(...)
│   ├── store/
│   │   └── appStore.ts                   # Реактивный стор состояния (серверы, подписки, статус, трафик, логи, настройки)
│   ├── theme/
│   │   ├── m3Theme.ts                    # Генерация HCT-палитры через @material/material-color-utilities и применение CSS-переменных
│   │   └── motion.ts                     # Кривые Безье M3 и утилиты ripple / morph-анимаций
│   ├── components/
│   │   ├── TitleBar.ts                   # Кастомный frameless titlebar (drag-region + M3 кнопки окна)
│   │   ├── NavRail.ts                    # Левый Navigation Rail с pill-индикатором secondaryContainer
│   │   ├── ConnectButton.ts              # Центральная M3 Expressive / Extended FAB кнопка с morph-анимацией
│   │   ├── ServerCard.ts                 # Карточка сервера (tonal elevation, пинг, протокол, меню)
│   │   ├── TrafficChart.ts               # Live-график Upload/Download и счётчики сессии
│   │   ├── ModeSelector.ts               # Segmented Buttons (TUN / System Proxy) + чипы пресетов РФ
│   │   ├── QrImportDialog.ts             # M3-диалог импорта (буфер обмена, файл, захват экрана)
│   │   └── ProcessPickerDialog.ts        # M3-диалог выбора .exe процессов для Split Tunneling
│   └── views/
│       ├── HomeView.ts                   # Главный экран: статус, ConnectButton, активный сервер, трафик, режимы
│       ├── ServersView.ts                # Подписки, группы серверов, пинг, импорт ссылок/QR/Clash YAML
│       ├── RoutingView.ts                # Пресеты РФ, кастомные правила, Split Tunneling, управление rule-set
│       ├── LogsView.ts                   # Live-стрим логов sing-box с фильтрацией по уровню и поиску
│       └── SettingsView.ts               # Тема M3 (seed-цвет, системный акцент, Dark/Light/System), DNS, автозапуск, ядро
└── src-tauri/
    ├── Cargo.toml
    ├── build.rs
    ├── tauri.conf.json
    ├── capabilities/
    │   └── default.json
    └── src/
        ├── main.rs                       # Точка входа Windows binary
        ├── lib.rs                        # Инициализация Tauri Builder, плагинов, AppState, tray, shutdown-хуков
        ├── models.rs                     # Все сериализуемые структуры данных (ServerNode, AppConfig и др.)
        ├── commands.rs                   # Все #[tauri::command] обработчики
        ├── core_manager.rs               # Скачивание sing-box/wintun, SHA256, запуск CREATE_NO_WINDOW, Clash API WS, graceful shutdown
        ├── parser.rs                     # Парсинг URI (vless, vmess, trojan, ss, hy2, tuic, wg), Base64, Clash YAML, QR-кодов
        ├── converter.rs                  # Конвертация ServerNode + Routing + DNS в JSON-конфиг sing-box 1.11+/1.12+
        ├── routing.rs                    # Загрузка/обновление geosite.srs / geoip.srs, пресеты РФ, Split Tunneling
        ├── network_win.rs                # Системный прокси (WinReg + бекап/откат), UAC проверка/перезапуск, список .exe, акцентный цвет
        └── tray.rs                       # Системный трей (иконка, контекстное меню, синхронизация состояния)
```

---

## 2. Схема данных (Rust `models.rs` ↔ TypeScript `src/api/types.ts`)

Все структуры в Rust аннотируются `#[derive(Debug, Clone, Serialize, Deserialize)]` и `#[serde(rename_all = "camelCase")]`. Enum-ы с вариантами в `camelCase` (`#[serde(rename_all = "camelCase")]`).

### 2.1. Перечисления и вспомогательные структуры

#### Rust (`src-tauri/src/models.rs`)
```rust
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ProtocolType {
    Vless,
    Vmess,
    Trojan,
    Shadowsocks,
    Hysteria2,
    Tuic,
    Wireguard,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum TransportType {
    Tcp,
    Ws,
    Grpc,
    HttpUpgrade,
    Quic,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum TlsSecurity {
    None,
    Tls,
    Reality,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TransportConfig {
    pub r#type: TransportType,
    pub path: Option<String>,
    pub host: Option<String>,
    pub service_name: Option<String>,
    pub headers: Option<std::collections::HashMap<String, String>>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TlsConfig {
    pub security: TlsSecurity,
    pub server_name: Option<String>,
    pub alpn: Option<Vec<String>>,
    pub fingerprint: Option<String>,      // uTLS: chrome, firefox, safari, ios, android, random
    pub insecure: bool,
    pub reality_public_key: Option<String>,
    pub reality_short_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MuxConfig {
    pub enabled: bool,
    pub protocol: String,                 // "h2mux" | "smux" | "yamux"
    pub max_connections: Option<u16>,
    pub min_streams: Option<u16>,
    pub padding: bool,
}
```

### 2.2. Основные модели

#### `ServerNode`
```rust
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerNode {
    pub id: String,                       // UUID v4
    pub subscription_id: Option<String>,  // None для вручную добавленных серверов
    pub name: String,
    pub protocol: ProtocolType,
    pub address: String,
    pub port: u16,
    // Аутентификация / специфичные поля протоколов
    pub uuid: Option<String>,             // VLESS / VMess / TUIC
    pub password: Option<String>,         // Trojan / Shadowsocks / Hysteria2 / TUIC
    pub method: Option<String>,           // Shadowsocks cipher / VMess security
    pub alter_id: Option<u16>,            // VMess
    pub flow: Option<String>,             // VLESS: xtls-rprx-vision
    pub obfs: Option<String>,             // Hysteria2: salamander
    pub obfs_password: Option<String>,    // Hysteria2
    pub up_mbps: Option<u32>,             // Hysteria2
    pub down_mbps: Option<u32>,           // Hysteria2
    pub congestion_control: Option<String>, // TUIC: bbr / cubic
    // WireGuard
    pub wg_private_key: Option<String>,
    pub wg_peer_public_key: Option<String>,
    pub wg_preshared_key: Option<String>,
    pub wg_local_address: Option<Vec<String>>,
    pub wg_reserved: Option<Vec<u8>>,
    pub wg_mtu: Option<u16>,
    // Транспорт, TLS, Mux
    pub transport: TransportConfig,
    pub tls: TlsConfig,
    pub mux: Option<MuxConfig>,
    pub raw_uri: Option<String>,
    pub latency_ms: Option<u32>,          // Последний измеренный пинг
}
```

#### `SubscriptionGroup`
```rust
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionUserInfo {
    pub upload: u64,
    pub download: u64,
    pub total: u64,
    pub expire: Option<i64>,              // Unix timestamp (секунды)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionGroup {
    pub id: String,                       // UUID v4
    pub name: String,                     // Из Profile-Title или заданное пользователем
    pub url: String,
    pub updated_at: i64,                  // Unix timestamp
    pub auto_update_hours: u32,           // 0 = выключено
    pub user_info: Option<SubscriptionUserInfo>,
    pub node_ids: Vec<String>,
}
```

#### `RoutingRule` и пресеты
```rust
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RuleMatchType {
    Domain,
    DomainSuffix,
    DomainKeyword,
    IpCidr,
    RuleSet,
    ProcessName,
    ProcessPath,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RuleAction {
    Proxy,
    Direct,
    Block,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RoutingRule {
    pub id: String,
    pub enabled: bool,
    pub match_type: RuleMatchType,
    pub values: Vec<String>,
    pub action: RuleAction,
    pub comment: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RoutingPreset {
    SmartRuDirect,                        // «Умный обход (РФ напрямую)»
    GlobalProxy,                          // «Глобальный прокси»
    TargetedProxy,                        // «Точечный режим»
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SplitTunnelMode {
    Disabled,
    ExcludeSelected,                      // Выбранные .exe идут напрямую (direct)
    IncludeOnlySelected,                  // Только выбранные .exe идут через VPN (proxy)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SplitTunnelingConfig {
    pub mode: SplitTunnelMode,
    pub processes: Vec<String>,           // Имена .exe или полные пути
}
```

#### `DnsConfig`
```rust
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DnsConfig {
    pub remote_dns: String,               // По умолчанию "https://1.1.1.1/dns-query" (или DoT/DoQ)
    pub direct_dns: String,               // По умолчанию "https://77.88.8.8/dns-query" (Яндекс/РФ DNS)
    pub bootstrap_dns: String,            // По умолчанию "77.88.8.8"
    pub enable_fake_ip: bool,
    pub fake_ip_inet4_range: String,      // "198.18.0.0/15"
    pub fake_ip_inet6_range: String,      // "fc00::/18"
    pub strategy: String,                 // "prefer_ipv4" | "ipv4_only" | "prefer_ipv6"
}
```

#### `AppConfig`
```rust
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ProxyMode {
    SystemProxy,
    Tun,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ThemeMode {
    System,
    Light,
    Dark,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ThemeConfig {
    pub mode: ThemeMode,
    pub use_windows_accent: bool,
    pub seed_color_hex: String,           // Напр. "#6750A4" или "#0B57D0"
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppConfig {
    pub active_server_id: Option<String>,
    pub proxy_mode: ProxyMode,
    pub routing_preset: RoutingPreset,
    pub custom_rules: Vec<RoutingRule>,
    pub split_tunneling: SplitTunnelingConfig,
    pub dns: DnsConfig,
    pub theme: ThemeConfig,
    pub mixed_port: u16,                  // По умолчанию 2080
    pub clash_api_port: u16,              // По умолчанию 9090
    pub tun_mtu: u16,                     // По умолчанию 9000
    pub tun_stack: String,                // "system" | "gvisor" | "mixed"
    pub strict_route: bool,
    pub auto_connect_on_start: bool,
    pub start_minimized: bool,
    pub auto_start: bool,
    pub log_level: String,                // "info" | "warn" | "error" | "debug"
}
```

#### `TrafficStats`, `CoreStatus` и сопутствующие события
```rust
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum CoreState {
    Disconnected,
    Connecting,
    Connected,
    Disconnecting,
    Error,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreStatus {
    pub state: CoreState,
    pub active_server_id: Option<String>,
    pub proxy_mode: ProxyMode,
    pub core_version: Option<String>,
    pub is_elevated: bool,
    pub started_at: Option<i64>,
    pub last_error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TrafficStats {
    pub up_bytes_per_sec: u64,
    pub down_bytes_per_sec: u64,
    pub total_up_bytes: u64,
    pub total_down_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LogEntry {
    pub timestamp: String,
    pub level: String,                    // "INFO" | "WARN" | "ERROR" | "DEBUG"
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreDownloadProgress {
    pub component: String,                // "sing-box" | "geosite" | "geoip"
    pub downloaded_bytes: u64,
    pub total_bytes: Option<u64>,
    pub percent: f32,
    pub status: String,                   // "downloading" | "verifying" | "extracting" | "done"
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProcessInfo {
    pub name: String,                     // Напр. "chrome.exe"
    pub path: String,                     // Полный путь к .exe
    pub pid: u32,
}
```

### 2.3. TypeScript зеркало (`src/api/types.ts`)
Каждая структура выше экспортируется в `src/api/types.ts` с идентичными именами полей в `camelCase`, `string | null` для `Option<T>`, `number` для числовых типов, `boolean` для `bool` и строковыми union-типами для enum-ов.

---

## 3. Список Tauri Commands (`#[tauri::command]`)

| Команда | Аргументы | Возвращаемый тип | Описание |
|---|---|---|---|
| `get_app_state` | — | `AppSnapshot` (`config`, `servers`, `subscriptions`, `status`) | Первичная загрузка состояния при старте UI |
| `save_config` | `config: AppConfig` | `AppConfig` | Сохранение конфигурации на диск и обновление настроек |
| `check_core_assets` | — | `CoreAssetsStatus` | Проверка наличия `sing-box.exe`, `wintun.dll`, `geosite.srs`, `geoip.srs` |
| `download_core_assets` | `force: bool` | `()` | Загрузка/обновление `sing-box.exe`, `wintun.dll` и `.srs` баз с SHA256-проверкой |
| `connect_vpn` | `server_id: Option<String>` | `CoreStatus` | Генерация `config.json`, запуск `sing-box`, настройка System Proxy или UAC для TUN |
| `disconnect_vpn` | — | `CoreStatus` | Graceful shutdown `sing-box`, откат системного прокси |
| `get_core_status` | — | `CoreStatus` | Получение текущего статуса ядра и прав администратора |
| `import_from_text` | `raw: String` | `ImportResult` (`nodes`, `subscription?`) | Парсинг одиночных URI, Base64-подписок или Clash YAML |
| `import_subscription_url` | `url: String, name: Option<String>` | `SubscriptionGroup` | Загрузка подписки по HTTP(S), чтение заголовков, сохранение узлов |
| `update_subscription` | `subscription_id: String` | `SubscriptionGroup` | Повторная загрузка и обновление узлов подписки |
| `delete_subscription` | `subscription_id: String` | `()` | Удаление подписки и её узлов |
| `delete_server` | `server_id: String` | `()` | Удаление отдельного сервера |
| `import_qr_from_file` | `file_path: String` | `ImportResult` | Декодирование QR-кода из изображения через `rqrr` + `image` |
| `import_qr_from_screen` | — | `ImportResult` | Захват экранов через `screenshots` и поиск QR-кодов |
| `ping_server` | `server_id: String` | `u32` | TCP/TLS latency тест до узла (мс) |
| `ping_all_servers` | `subscription_id: Option<String>` | `Vec<(String, Option<u32>)>` | Параллельный пинг группы серверов |
| `list_running_processes` | — | `Vec<ProcessInfo>` | Получение списка запущенных `.exe` процессов Windows для Split Tunneling |
| `get_windows_accent_color` | — | `String` | Чтение системного акцентного цвета Windows из реестра в формате `#RRGGBB` |
| `is_elevated` | — | `bool` | Проверка прав администратора текущего процесса |
| `relaunch_as_admin` | — | `()` | Перезапуск приложения с UAC-повышением прав (`runas`) |
| `export_singbox_config` | — | `String` | Возврат сгенерированного `sing-box` JSON для отладки/экспорта |

---

## 4. Список Tauri Events

| Имя события | Направление | Payload | Описание |
|---|---|---|---|
| `core-status-changed` | Rust → UI | `CoreStatus` | Смена состояния подключения (`disconnected`, `connecting`, `connected`, `error`) |
| `core-traffic-stats` | Rust → UI | `TrafficStats` | Поток метрик Upload/Download (1 раз/сек из Clash API `/traffic`) |
| `core-log-line` | Rust → UI | `LogEntry` | Live-строка лога из Clash API `/logs` и stdout/stderr ядра |
| `core-download-progress` | Rust → UI | `CoreDownloadProgress` | Прогресс скачивания `sing-box`, `wintun.dll`, `geosite.srs`, `geoip.srs` |
| `tray-action` | Rust → UI | `{ action: "toggle_connect" \| "set_mode_tun" \| "set_mode_proxy" \| "open_settings" }` | Триггер действия из контекстного меню системного трея |
| `system-accent-changed` | Rust → UI | `String` (`#RRGGBB`) | Уведомление об изменении акцентного цвета Windows |
