export type ProtocolType =
  | "vless"
  | "vmess"
  | "trojan"
  | "shadowsocks"
  | "hysteria2"
  | "tuic"
  | "wireguard";

export type TransportType = "tcp" | "ws" | "grpc" | "httpUpgrade" | "xhttp" | "quic";
export type TlsSecurity = "none" | "tls" | "reality";

export interface TransportConfig {
  type: TransportType;
  path: string | null;
  host: string | null;
  serviceName: string | null;
  headers: Record<string, string> | null;
}

export interface TlsConfig {
  security: TlsSecurity;
  serverName: string | null;
  alpn: string[] | null;
  fingerprint: string | null;
  insecure: boolean;
  realityPublicKey: string | null;
  realityShortId: string | null;
}

export interface MuxConfig {
  enabled: boolean;
  protocol: string;
  maxConnections: number | null;
  minStreams: number | null;
  padding: boolean;
}

export interface ServerNode {
  id: string;
  subscriptionId: string | null;
  name: string;
  protocol: ProtocolType;
  address: string;
  port: number;
  uuid: string | null;
  password: string | null;
  method: string | null;
  alterId: number | null;
  flow: string | null;
  obfs: string | null;
  obfsPassword: string | null;
  upMbps: number | null;
  downMbps: number | null;
  congestionControl: string | null;
  wgPrivateKey: string | null;
  wgPeerPublicKey: string | null;
  wgPresharedKey: string | null;
  wgLocalAddress: string[] | null;
  wgReserved: number[] | null;
  wgMtu: number | null;
  transport: TransportConfig;
  tls: TlsConfig;
  mux: MuxConfig | null;
  rawUri: string | null;
  latencyMs: number | null;
  rawOutbounds?: unknown[] | null;
  rawBalancer?: unknown | null;
  rawObservatory?: unknown | null;
  primaryOutboundTag?: string | null;
}

export interface SubscriptionUserInfo {
  upload: number;
  download: number;
  total: number;
  expire: number | null;
}

export interface SubscriptionGroup {
  id: string;
  name: string;
  url: string;
  updatedAt: number;
  autoUpdateHours: number;
  userInfo: SubscriptionUserInfo | null;
  nodeIds: string[];
}

export type RuleMatchType =
  | "domain"
  | "domainSuffix"
  | "domainKeyword"
  | "ipCidr"
  | "ruleSet"
  | "processName"
  | "processPath";

export type RuleAction = "proxy" | "direct" | "block";

export interface RoutingRule {
  id: string;
  enabled: boolean;
  matchType: RuleMatchType;
  values: string[];
  action: RuleAction;
  comment: string | null;
}

export type RoutingPreset = "smartRuDirect" | "globalProxy" | "targetedProxy";
export type SplitTunnelMode = "disabled" | "excludeSelected" | "includeOnlySelected";

export interface SplitTunnelingConfig {
  mode: SplitTunnelMode;
  processes: string[];
}

export interface DnsConfig {
  remoteDns: string;
  directDns: string;
  bootstrapDns: string;
  enableFakeIp: boolean;
  fakeIpInet4Range: string;
  fakeIpInet6Range: string;
  strategy: string;
}

export type ProxyMode = "systemProxy" | "tun";
export type ThemeMode = "system" | "light" | "dark";
export type ThemeStyle = "tonalSpot" | "monochrome";

export interface ThemeConfig {
  mode: ThemeMode;
  style: ThemeStyle;
  useWindowsAccent: boolean;
  seedColorHex: string;
}

export interface AppConfig {
  activeServerId: string | null;
  proxyMode: ProxyMode;
  routingPreset: RoutingPreset;
  customRules: RoutingRule[];
  splitTunneling: SplitTunnelingConfig;
  dns: DnsConfig;
  theme: ThemeConfig;
  mixedPort: number;
  httpPort: number;
  allowLan: boolean;
  enableIpv6: boolean;
  clashApiPort: number;
  tunMtu: number;
  tunStack: string;
  strictRoute: boolean;
  autoConnectOnStart: boolean;
  startMinimized: boolean;
  closeToTray: boolean;
  autoStart: boolean;
  logLevel: string;
  subscriptionUserAgent: string;
  customHwid: string;
  autoUpdateSubHours: number;
}

export type CoreState =
  | "disconnected"
  | "connecting"
  | "connected"
  | "disconnecting"
  | "error";

export interface CoreStatus {
  state: CoreState;
  activeServerId: string | null;
  proxyMode: ProxyMode;
  coreVersion: string | null;
  isElevated: boolean;
  startedAt: number | null;
  lastError: string | null;
}

export interface TrafficStats {
  upBytesPerSec: number;
  downBytesPerSec: number;
  totalUpBytes: number;
  totalDownBytes: number;
}

export interface LogEntry {
  timestamp: string;
  level: string;
  message: string;
}

export interface CoreDownloadProgress {
  component: string;
  downloadedBytes: number;
  totalBytes: number | null;
  percent: number;
  status: string;
}

export interface ProcessInfo {
  name: string;
  path: string;
  pid: number;
}

export interface ImportResult {
  nodes: ServerNode[];
  subscription: SubscriptionGroup | null;
}

export interface CoreAssetsStatus {
  xrayInstalled: boolean;
  xrayVersion: string | null;
  tun2socksInstalled: boolean;
  wintunInstalled: boolean;
  geoDatInstalled: boolean;
}

export interface AppSnapshot {
  elevatedRelaunch: boolean;
  config: AppConfig;
  servers: ServerNode[];
  subscriptions: SubscriptionGroup[];
  status: CoreStatus;
}

export interface SystemMetrics {
  cpuPercent: number;
  ramUsedGb: number;
  ramTotalGb: number;
  appCpuPercent: number;
  appRamMb: number;
}

export interface IpCheckResult {
  ip: string;
  country: string;
  countryCode: string;
}

export type NavTab = "home" | "servers" | "routing" | "logs" | "settings";
