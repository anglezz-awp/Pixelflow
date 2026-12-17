import { listen, type UnlistenFn } from "@tauri-apps/api/event";
import type {
  CoreDownloadProgress,
  CoreStatus,
  LogEntry,
  TrafficStats,
} from "./types";

export interface TrayActionPayload {
  action: "toggle_connect" | "set_mode_tun" | "set_mode_proxy" | "open_settings";
}

export async function subscribeCoreEvents(handlers: {
  onStatus?: (status: CoreStatus) => void;
  onTraffic?: (stats: TrafficStats) => void;
  onLog?: (entry: LogEntry) => void;
  onDownloadProgress?: (progress: CoreDownloadProgress) => void;
  onTrayAction?: (payload: TrayActionPayload) => void;
  onSubscriptionsUpdated?: () => void;
}): Promise<UnlistenFn[]> {
  const unlisteners: UnlistenFn[] = [];
  if (handlers.onStatus) {
    unlisteners.push(
      await listen<CoreStatus>("core-status-changed", (e) => handlers.onStatus?.(e.payload)),
    );
  }
  if (handlers.onTraffic) {
    unlisteners.push(
      await listen<TrafficStats>("core-traffic-stats", (e) => handlers.onTraffic?.(e.payload)),
    );
  }
  if (handlers.onLog) {
    unlisteners.push(
      await listen<LogEntry>("core-log-line", (e) => handlers.onLog?.(e.payload)),
    );
  }
  if (handlers.onDownloadProgress) {
    unlisteners.push(
      await listen<CoreDownloadProgress>("core-download-progress", (e) =>
        handlers.onDownloadProgress?.(e.payload),
      ),
    );
  }
  if (handlers.onTrayAction) {
    unlisteners.push(
      await listen<TrayActionPayload>("tray-action", (e) => handlers.onTrayAction?.(e.payload)),
    );
  }
  if (handlers.onSubscriptionsUpdated) {
    unlisteners.push(
      await listen("subscriptions-updated", () => handlers.onSubscriptionsUpdated?.()),
    );
  }
  return unlisteners;
}
