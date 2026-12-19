import type {
  AppConfig,
  CoreAssetsStatus,
  CoreDownloadProgress,
  CoreStatus,
  LogEntry,
  NavTab,
  ServerNode,
  SubscriptionGroup,
  TrafficStats,
} from "../api/types";
import type { TrafficPoint } from "../components/TrafficChart";

export interface StoreState {
  activeTab: NavTab;
  config: AppConfig;
  servers: ServerNode[];
  subscriptions: SubscriptionGroup[];
  status: CoreStatus;
  assets: CoreAssetsStatus;
  traffic: TrafficStats;
  trafficHistory: TrafficPoint[];
  logs: LogEntry[];
  downloadProgress: CoreDownloadProgress | null;
  selectedSubFilter: string; // "all" | "manual" | subscriptionId
}

const DEFAULT_CONFIG: AppConfig = {
  activeServerId: null,
  proxyMode: "systemProxy",
  routingPreset: "smartRuDirect",
  customRules: [],
  splitTunneling: { mode: "disabled", processes: [] },
  dns: {
    remoteDns: "https://1.1.1.1/dns-query",
    directDns: "https://77.88.8.8/dns-query",
    bootstrapDns: "77.88.8.8",
    enableFakeIp: false,
    fakeIpInet4Range: "198.18.0.0/15",
    fakeIpInet6Range: "fc00::/18",
    strategy: "prefer_ipv4",
  },
  theme: {
    mode: "system",
    style: "tonalSpot",
    useWindowsAccent: true,
    seedColorHex: "#6750A4",
  },
  mixedPort: 2080,
  httpPort: 2081,
  allowLan: false,
  enableIpv6: true,
  clashApiPort: 9090,
  tunMtu: 1500,
  tunStack: "mixed",
  strictRoute: true,
  autoConnectOnStart: false,
  startMinimized: false,
  closeToTray: true,
  autoStart: false,
  logLevel: "info",
  subscriptionUserAgent: "INCY/4.0.3",
  customHwid: "",
  autoUpdateSubHours: 0,
};

type Listener = () => void;
type TrafficListener = (stats: TrafficStats, history: TrafficPoint[]) => void;
type LogListener = (entry: LogEntry) => void;

class AppStore {
  public state: StoreState = {
    activeTab: "home",
    config: DEFAULT_CONFIG,
    servers: [],
    subscriptions: [],
    status: {
      state: "disconnected",
      activeServerId: null,
      proxyMode: "systemProxy",
      coreVersion: null,
      isElevated: false,
      startedAt: null,
      lastError: null,
    },
    assets: {
      xrayInstalled: false,
      xrayVersion: null,
      tun2socksInstalled: false,
      wintunInstalled: false,
      geoDatInstalled: false,
    },
    traffic: {
      upBytesPerSec: 0,
      downBytesPerSec: 0,
      totalUpBytes: 0,
      totalDownBytes: 0,
    },
    trafficHistory: Array.from({ length: 30 }, () => ({ up: 0, down: 0 })),
    logs: [],
    downloadProgress: null,
    selectedSubFilter: "all",
  };

  private listeners = new Set<Listener>();
  private trafficListeners = new Set<TrafficListener>();
  private logListeners = new Set<LogListener>();

  subscribe(fn: Listener): () => void {
    this.listeners.add(fn);
    return () => this.listeners.delete(fn);
  }

  subscribeTraffic(fn: TrafficListener): () => void {
    this.trafficListeners.add(fn);
    return () => this.trafficListeners.delete(fn);
  }

  subscribeLog(fn: LogListener): () => void {
    this.logListeners.add(fn);
    return () => this.logListeners.delete(fn);
  }

  notify(): void {
    for (const fn of this.listeners) {
      fn();
    }
  }

  getActiveServer(): ServerNode | undefined {
    const id = this.state.config.activeServerId;
    return this.state.servers.find((s) => s.id === id) ?? this.state.servers[0];
  }

  pushTraffic(stats: TrafficStats): void {
    this.state.traffic = stats;
    this.state.trafficHistory = [
      ...this.state.trafficHistory.slice(-29),
      { up: stats.upBytesPerSec, down: stats.downBytesPerSec },
    ];
    for (const fn of this.trafficListeners) {
      fn(this.state.traffic, this.state.trafficHistory);
    }
  }

  pushLog(entry: LogEntry): void {
    this.state.logs = [...this.state.logs.slice(-499), entry];
    for (const fn of this.logListeners) {
      fn(entry);
    }
  }
}

export const appStore = new AppStore();

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const units = ["KB", "MB", "GB", "TB"];
  let val = bytes / 1024;
  let idx = 0;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val.toFixed(val >= 100 ? 0 : 1)} ${units[idx]}`;
}

export function formatSpeed(bytesPerSec: number): string {
  return `${formatBytes(bytesPerSec)}/s`;
}

export function escapeHtml(str: string): string {
  return str
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}
