use serde::{Deserialize, Serialize};
use std::collections::HashMap;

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

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum TransportType {
    #[default]
    Tcp,
    Ws,
    Grpc,
    HttpUpgrade,
    Xhttp,
    Quic,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum TlsSecurity {
    #[default]
    None,
    Tls,
    Reality,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct TransportConfig {
    pub r#type: TransportType,
    pub path: Option<String>,
    pub host: Option<String>,
    pub service_name: Option<String>,
    pub headers: Option<HashMap<String, String>>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct TlsConfig {
    pub security: TlsSecurity,
    pub server_name: Option<String>,
    pub alpn: Option<Vec<String>>,
    pub fingerprint: Option<String>,
    pub insecure: bool,
    pub reality_public_key: Option<String>,
    pub reality_short_id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MuxConfig {
    pub enabled: bool,
    pub protocol: String,
    pub max_connections: Option<u16>,
    pub min_streams: Option<u16>,
    pub padding: bool,
}

impl Default for MuxConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            protocol: "h2mux".to_string(),
            max_connections: Some(4),
            min_streams: None,
            padding: false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerNode {
    pub id: String,
    pub subscription_id: Option<String>,
    pub name: String,
    pub protocol: ProtocolType,
    pub address: String,
    pub port: u16,
    pub uuid: Option<String>,
    pub password: Option<String>,
    pub method: Option<String>,
    pub alter_id: Option<u16>,
    pub flow: Option<String>,
    pub obfs: Option<String>,
    pub obfs_password: Option<String>,
    pub up_mbps: Option<u32>,
    pub down_mbps: Option<u32>,
    pub congestion_control: Option<String>,
    pub wg_private_key: Option<String>,
    pub wg_peer_public_key: Option<String>,
    pub wg_preshared_key: Option<String>,
    pub wg_local_address: Option<Vec<String>>,
    pub wg_reserved: Option<Vec<u8>>,
    pub wg_mtu: Option<u16>,
    pub transport: TransportConfig,
    pub tls: TlsConfig,
    pub mux: Option<MuxConfig>,
    pub raw_uri: Option<String>,
    pub latency_ms: Option<u32>,
    #[serde(default)]
    pub raw_outbounds: Option<Vec<serde_json::Value>>,
    #[serde(default)]
    pub raw_balancer: Option<serde_json::Value>,
    #[serde(default)]
    pub raw_observatory: Option<serde_json::Value>,
    #[serde(default)]
    pub primary_outbound_tag: Option<String>,
}

impl ServerNode {
    pub fn new(name: impl Into<String>, protocol: ProtocolType, address: impl Into<String>, port: u16) -> Self {
        Self {
            id: uuid::Uuid::new_v4().to_string(),
            subscription_id: None,
            name: name.into(),
            protocol,
            address: address.into(),
            port,
            uuid: None,
            password: None,
            method: None,
            alter_id: None,
            flow: None,
            obfs: None,
            obfs_password: None,
            up_mbps: None,
            down_mbps: None,
            congestion_control: None,
            wg_private_key: None,
            wg_peer_public_key: None,
            wg_preshared_key: None,
            wg_local_address: None,
            wg_reserved: None,
            wg_mtu: None,
            transport: TransportConfig::default(),
            tls: TlsConfig::default(),
            mux: None,
            raw_uri: None,
            latency_ms: None,
            raw_outbounds: None,
            raw_balancer: None,
            raw_observatory: None,
            primary_outbound_tag: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionUserInfo {
    pub upload: u64,
    pub download: u64,
    pub total: u64,
    pub expire: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubscriptionGroup {
    pub id: String,
    pub name: String,
    pub url: String,
    pub updated_at: i64,
    pub auto_update_hours: u32,
    pub user_info: Option<SubscriptionUserInfo>,
    pub node_ids: Vec<String>,
}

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

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RoutingRule {
    pub id: String,
    pub enabled: bool,
    pub match_type: RuleMatchType,
    pub values: Vec<String>,
    pub action: RuleAction,
    pub comment: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum RoutingPreset {
    #[default]
    SmartRuDirect,
    GlobalProxy,
    TargetedProxy,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum SplitTunnelMode {
    #[default]
    Disabled,
    ExcludeSelected,
    IncludeOnlySelected,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct SplitTunnelingConfig {
    pub mode: SplitTunnelMode,
    pub processes: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DnsConfig {
    pub remote_dns: String,
    pub direct_dns: String,
    pub bootstrap_dns: String,
    pub enable_fake_ip: bool,
    pub fake_ip_inet4_range: String,
    pub fake_ip_inet6_range: String,
    pub strategy: String,
}

impl Default for DnsConfig {
    fn default() -> Self {
        Self {
            remote_dns: "https://1.1.1.1/dns-query".to_string(),
            direct_dns: "https://77.88.8.8/dns-query".to_string(),
            bootstrap_dns: "77.88.8.8".to_string(),
            enable_fake_ip: false,
            fake_ip_inet4_range: "198.18.0.0/15".to_string(),
            fake_ip_inet6_range: "fc00::/18".to_string(),
            strategy: "prefer_ipv4".to_string(),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum ProxyMode {
    #[default]
    SystemProxy,
    Tun,
}

pub type InboundMode = ProxyMode;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum ThemeMode {
    #[default]
    System,
    Light,
    Dark,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum ThemeStyle {
    #[default]
    TonalSpot,
    Monochrome,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ThemeConfig {
    pub mode: ThemeMode,
    pub style: ThemeStyle,
    pub use_windows_accent: bool,
    pub seed_color_hex: String,
}

impl Default for ThemeConfig {
    fn default() -> Self {
        Self {
            mode: ThemeMode::System,
            style: ThemeStyle::TonalSpot,
            use_windows_accent: true,
            seed_color_hex: "#6750A4".to_string(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppConfig {
    pub active_server_id: Option<String>,
    pub proxy_mode: ProxyMode,
    pub routing_preset: RoutingPreset,
    pub custom_rules: Vec<RoutingRule>,
    pub split_tunneling: SplitTunnelingConfig,
    pub dns: DnsConfig,
    pub theme: ThemeConfig,
    pub mixed_port: u16,
    #[serde(default = "default_http_port")]
    pub http_port: u16,
    #[serde(default)]
    pub allow_lan: bool,
    #[serde(default = "default_true")]
    pub enable_ipv6: bool,
    pub clash_api_port: u16,
    pub tun_mtu: u16,
    pub tun_stack: String,
    pub strict_route: bool,
    pub auto_connect_on_start: bool,
    pub start_minimized: bool,
    #[serde(default = "default_true")]
    pub close_to_tray: bool,
    pub auto_start: bool,
    pub log_level: String,
    #[serde(default = "default_subscription_user_agent")]
    pub subscription_user_agent: String,
    #[serde(default)]
    pub custom_hwid: String,
    #[serde(default)]
    pub auto_update_sub_hours: u32,
}

fn default_http_port() -> u16 {
    2081
}

fn default_true() -> bool {
    true
}

fn default_subscription_user_agent() -> String {
    "INCY/4.0.3".to_string()
}

impl Default for AppConfig {
    fn default() -> Self {
        Self {
            active_server_id: None,
            proxy_mode: ProxyMode::SystemProxy,
            routing_preset: RoutingPreset::SmartRuDirect,
            custom_rules: Vec::new(),
            split_tunneling: SplitTunnelingConfig::default(),
            dns: DnsConfig::default(),
            theme: ThemeConfig::default(),
            mixed_port: 2080,
            http_port: 2081,
            allow_lan: false,
            enable_ipv6: true,
            clash_api_port: 9090,
            tun_mtu: 1500,
            tun_stack: "mixed".to_string(),
            strict_route: true,
            auto_connect_on_start: false,
            start_minimized: false,
            close_to_tray: true,
            auto_start: false,
            log_level: "info".to_string(),
            subscription_user_agent: default_subscription_user_agent(),
            custom_hwid: String::new(),
            auto_update_sub_hours: 0,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub enum CoreState {
    #[default]
    Disconnected,
    Connecting,
    Connected,
    Disconnecting,
    Error,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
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

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct TrafficStats {
    pub up_bytes_per_sec: u64,
    pub down_bytes_per_sec: u64,
    pub total_up_bytes: u64,
    pub total_down_bytes: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LogEntry {
    pub timestamp: String,
    pub level: String,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CoreDownloadProgress {
    pub component: String,
    pub downloaded_bytes: u64,
    pub total_bytes: Option<u64>,
    pub percent: f32,
    pub status: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ProcessInfo {
    pub name: String,
    pub path: String,
    pub pid: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct ImportResult {
    pub nodes: Vec<ServerNode>,
    pub subscription: Option<SubscriptionGroup>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct CoreAssetsStatus {
    pub xray_installed: bool,
    pub xray_version: Option<String>,
    pub tun2socks_installed: bool,
    pub wintun_installed: bool,
    pub geo_dat_installed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct AppSnapshot {
    pub elevated_relaunch: bool,
    pub config: AppConfig,
    pub servers: Vec<ServerNode>,
    pub subscriptions: Vec<SubscriptionGroup>,
    pub status: CoreStatus,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct SystemMetrics {
    pub cpu_percent: f32,
    pub ram_used_gb: f32,
    pub ram_total_gb: f32,
    pub app_cpu_percent: f32,
    pub app_ram_mb: f32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct IpCheckResult {
    pub ip: String,
    pub country: String,
    pub country_code: String,
}
