import { invoke } from "@tauri-apps/api/core";
import type {
  AppConfig,
  AppSnapshot,
  CoreAssetsStatus,
  CoreStatus,
  ImportResult,
  IpCheckResult,
  ProcessInfo,
  SubscriptionGroup,
  SystemMetrics,
} from "./types";

export const api = {
  isPortableMode: () => invoke<boolean>("is_portable_mode"),
  getAppState: () => invoke<AppSnapshot>("get_app_state"),
  saveConfig: (config: AppConfig) => invoke<AppConfig>("save_config", { config }),
  checkCoreAssets: () => invoke<CoreAssetsStatus>("check_core_assets"),
  downloadCoreAssets: (force = false) => invoke<void>("download_core_assets", { force }),
  connectVpn: (serverId?: string | null) =>
    invoke<CoreStatus>("connect_vpn", { serverId: serverId ?? null }),
  disconnectVpn: () => invoke<CoreStatus>("disconnect_vpn"),
  getCoreStatus: () => invoke<CoreStatus>("get_core_status"),
  importFromText: (raw: string) => invoke<ImportResult>("import_from_text", { raw }),
  importSubscriptionUrl: (url: string, name?: string | null) =>
    invoke<SubscriptionGroup>("import_subscription_url", { url, name: name ?? null }),
  updateSubscription: (subscriptionId: string) =>
    invoke<SubscriptionGroup>("update_subscription", { subscriptionId }),
  deleteSubscription: (subscriptionId: string) =>
    invoke<void>("delete_subscription", { subscriptionId }),
  deleteServer: (serverId: string) => invoke<void>("delete_server", { serverId }),
  importQrFromFile: (filePath: string) =>
    invoke<ImportResult>("import_qr_from_file", { filePath }),
  importQrFromScreen: () => invoke<ImportResult>("import_qr_from_screen"),
  pingServer: (serverId: string) => invoke<number>("ping_server", { serverId }),
  pingAllServers: (subscriptionId?: string | null) =>
    invoke<[string, number | null][]>("ping_all_servers", {
      subscriptionId: subscriptionId ?? null,
    }),
  listRunningProcesses: () => invoke<ProcessInfo[]>("list_running_processes"),
  getWindowsAccentColor: () => invoke<string>("get_windows_accent_color"),
  isElevated: () => invoke<boolean>("is_elevated"),
  relaunchAsAdmin: () => invoke<void>("relaunch_as_admin"),
  exportSingboxConfig: () => invoke<string>("export_singbox_config"),
  getSystemMetrics: () => invoke<SystemMetrics>("get_system_metrics"),
  getSystemHwid: () => invoke<string>("get_system_hwid"),
  checkExternalIp: () => invoke<IpCheckResult>("check_external_ip"),
};
