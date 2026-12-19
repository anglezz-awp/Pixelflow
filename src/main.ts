import "@material/web/button/filled-button.js";
import "@material/web/button/filled-tonal-button.js";
import "@material/web/button/outlined-button.js";
import "@material/web/button/text-button.js";
import "@material/web/chips/filter-chip.js";
import "@material/web/progress/circular-progress.js";
import "@material/web/progress/linear-progress.js";
import "@material/web/ripple/ripple.js";
import "@material/web/switch/switch.js";
import "@material/web/textfield/outlined-text-field.js";

import { getCurrentWindow } from "@tauri-apps/api/window";
import { readText } from "@tauri-apps/plugin-clipboard-manager";
import { ask } from "@tauri-apps/plugin-dialog";
import { open } from "@tauri-apps/plugin-shell";
import { check } from "@tauri-apps/plugin-updater";
import { api } from "./api/commands";
import { subscribeCoreEvents } from "./api/events";
import { renderNavRail } from "./components/NavRail";
import { showSnackBar, showSnackBarAction } from "./components/SnackBar";
import { renderTitleBar } from "./components/TitleBar";
import { appStore } from "./store/appStore";
import "./styles.css";
import { applyM3Theme } from "./theme/m3Theme";
import {
  observeHomeCoreStatus,
  renderHomeView,
  setHomeSystemMetrics,
  updateHomeTrafficDom,
} from "./views/HomeView";
import { appendLogLineDom, renderLogsView } from "./views/LogsView";
import { renderRoutingView } from "./views/RoutingView";
import { importTextOrUrl, renderServersView } from "./views/ServersView";
import { renderSettingsView } from "./views/SettingsView";

async function bootstrap(): Promise<void> {
  let startHidden = false;
  const root = document.getElementById("app");
  if (!root) return;

  root.innerHTML = `
    <div class="app-shell">
      <div id="titlebar-slot"></div>
      <div class="app-body">
        <div id="navrail-slot"></div>
        <main id="view-slot" class="view-container"></main>
      </div>
    </div>
  `;

  const titlebarSlot = document.getElementById("titlebar-slot")!;
  const navrailSlot = document.getElementById("navrail-slot")!;
  const viewSlot = document.getElementById("view-slot")!;

  let renderedElevated: boolean | null = null;
  let renderedTab: string | null = null;
  let isPortableMode = false;
  let pendingUpdatePrompt: (() => void) | null = null;

  window.addEventListener("focus", () => {
    pendingUpdatePrompt?.();
    pendingUpdatePrompt = null;
  });

  const renderAll = (): void => {
    if (renderedElevated !== appStore.state.status.isElevated) {
      renderedElevated = appStore.state.status.isElevated;
      renderTitleBar(titlebarSlot, appStore.state.status.isElevated);
    }

    if (renderedTab !== appStore.state.activeTab) {
      renderedTab = appStore.state.activeTab;
      renderNavRail(navrailSlot, appStore.state.activeTab, (tab) => {
        appStore.state.activeTab = tab;
        renderAll();
      });
    }

    switch (appStore.state.activeTab) {
      case "home":
        renderHomeView(viewSlot);
        break;
      case "servers":
        renderServersView(viewSlot);
        break;
      case "routing":
        renderRoutingView(viewSlot);
        break;
      case "logs":
        renderLogsView(viewSlot);
        break;
      case "settings":
        renderSettingsView(viewSlot);
        break;
    }
  };

  // Load initial state from Rust backend
  try {
    const [snap, assets] = await Promise.all([api.getAppState(), api.checkCoreAssets()]);
    isPortableMode = await api.isPortableMode().catch(() => false);
    appStore.state.config = snap.config;
    appStore.state.servers = snap.servers;
    appStore.state.subscriptions = snap.subscriptions;
    appStore.state.status = snap.status;
    appStore.state.assets = assets;

    let seed = snap.config.theme.seedColorHex;
    if (snap.config.theme.useWindowsAccent) {
      seed = await api.getWindowsAccentColor();
    }
    applyM3Theme(seed, snap.config.theme.mode, snap.config.theme.style);

    startHidden = snap.config.startMinimized && !snap.elevatedRelaunch;
    if (startHidden) {
      void getCurrentWindow().hide();
    }
  } catch (e) {
    applyM3Theme("#6750A4", "system", "tonalSpot");
    showSnackBar(`Ошибка инициализации: ${String(e)}`);
  }

  // Listen for OS light/dark changes when mode is "system"
  window.matchMedia?.("(prefers-color-scheme: dark)").addEventListener("change", async () => {
    if (appStore.state.config.theme.mode === "system") {
      const seed = appStore.state.config.theme.useWindowsAccent
        ? await api.getWindowsAccentColor()
        : appStore.state.config.theme.seedColorHex;
      applyM3Theme(seed, "system", appStore.state.config.theme.style);
    }
  });

  // Subscribe to Rust Tauri events
  await subscribeCoreEvents({
    onStatus: (status) => {
      appStore.state.status = status;
      observeHomeCoreStatus(status);
      appStore.notify();
    },
    onTraffic: (stats) => {
      appStore.pushTraffic(stats);
    },
    onLog: (entry) => {
      appStore.pushLog(entry);
    },
    onDownloadProgress: (progress) => {
      appStore.state.downloadProgress = progress.status === "done" ? null : progress;
      appStore.notify();
    },
    onSubscriptionsUpdated: async () => {
      const snap = await api.getAppState();
      appStore.state.config = snap.config;
      appStore.state.servers = snap.servers;
      appStore.state.subscriptions = snap.subscriptions;
      appStore.state.status = snap.status;
      appStore.notify();
    },
    onTrayAction: async ({ action }) => {
      if (action === "toggle_connect") {
        if (appStore.state.status.state === "connected") {
          appStore.state.status = await api.disconnectVpn();
        } else {
          appStore.state.status = await api.connectVpn(appStore.state.config.activeServerId);
        }
        appStore.notify();
      } else if (action === "set_mode_tun" || action === "set_mode_proxy") {
        appStore.state.config = {
          ...appStore.state.config,
          proxyMode: action === "set_mode_tun" ? "tun" : "systemProxy",
        };
        await api.saveConfig(appStore.state.config);
        appStore.notify();
      } else if (action === "open_settings") {
        appStore.state.activeTab = "settings";
        appStore.notify();
      }
    },
  });

  // Global Ctrl+V paste handler for instant URI / subscription import
  window.addEventListener("keydown", async (e) => {
    if (e.ctrlKey && e.key.toLowerCase() === "v") {
      const activeEl = document.activeElement;
      const isInput =
        activeEl instanceof HTMLInputElement ||
        activeEl instanceof HTMLTextAreaElement ||
        activeEl?.tagName.toLowerCase() === "md-outlined-text-field";
      if (isInput) return;

      try {
        const txt = await readText();
        if (txt?.trim()) {
          await importTextOrUrl(txt.trim());
        }
      } catch {
        // Ignore clipboard errors silently on global shortcut
      }
    }
  });

  // Poll system CPU/RAM every 2 seconds on Home tab without full re-render
  window.setInterval(async () => {
    if (appStore.state.activeTab === "home") {
      try {
        const metrics = await api.getSystemMetrics();
        setHomeSystemMetrics(metrics);
      } catch {
        // Ignore transient metric read error
      }
    }
  }, 2000);

  // Session timer tick every second while connected
  window.setInterval(() => {
    if (appStore.state.status.state === "connected" && appStore.state.activeTab === "home") {
      const timerEl = document.getElementById("session-timer");
      if (timerEl && appStore.state.status.startedAt) {
        const sec = Math.max(0, Math.floor(Date.now() / 1000) - appStore.state.status.startedAt);
        const h = String(Math.floor(sec / 3600)).padStart(2, "0");
        const m = String(Math.floor((sec % 3600) / 60)).padStart(2, "0");
        const s = String(sec % 60).padStart(2, "0");
        timerEl.textContent = `Сессия: ${h}:${m}:${s}`;
      }
    }
  }, 1000);

  appStore.subscribe(renderAll);
  appStore.subscribeTraffic((stats, history) => {
    if (appStore.state.activeTab === "home") {
      updateHomeTrafficDom(stats, history);
    }
  });
  appStore.subscribeLog((entry) => {
    if (appStore.state.activeTab === "logs") {
      appendLogLineDom(entry);
    }
  });
  renderAll();

  // Show window only after first M3 frame is rendered to prevent white/black startup flash
  if (!startHidden) {
    const win = getCurrentWindow();
    requestAnimationFrame(() => {
      void win.show();
      void win.setFocus();
    });
  }

  // Auto-connect on start if configured
  if (appStore.state.config.autoConnectOnStart && appStore.getActiveServer()) {
    try {
      appStore.state.status = await api.connectVpn(appStore.state.config.activeServerId);
      appStore.notify();
    } catch (e) {
      showSnackBar(`Автоподключение: ${String(e)}`);
    }
  }

  window.setTimeout(() => {
    void (async () => {
      try {
        const update = await check({ timeout: 12000 });
        if (!update) return;

        const prompt = (): void => {
          const version = update.version.replace(/^v/, "");
          showSnackBarAction(
            `Доступно обновление Pixelflow ${version}`,
            isPortableMode ? "Скачать ZIP" : "Обновить",
            () => {
              if (isPortableMode) {
                const url = `https://github.com/anglezz-awp/Pixelflow/releases/download/v${version}/Pixelflow_${version}_x64-portable.zip`;
                void open(url).then(
                  () => showSnackBar("ZIP загружается. Замените файлы приложения после закрытия."),
                  () => showSnackBar("Не удалось открыть загрузку. Попробуйте позже."),
                );
                return;
              }

              void (async () => {
                if (appStore.state.status.state === "connected") {
                  const accepted = await ask(
                    "Для установки приложение закроется, а VPN-туннель отключится. После установки подключитесь заново. Продолжить?",
                    {
                      title: "Перед обновлением",
                      kind: "warning",
                      okLabel: "Продолжить",
                      cancelLabel: "Позже",
                    },
                  );
                  if (!accepted) return;
                }

                showSnackBar("Скачиваем и устанавливаем обновление…", 60000);
                try {
                  await update.downloadAndInstall();
                } catch {
                  showSnackBar("Не удалось установить обновление. Попробуйте позже.", 6000);
                }
              })();
            },
          );
        };

        if (await getCurrentWindow().isVisible()) {
          prompt();
        } else {
          pendingUpdatePrompt = prompt;
        }
      } catch {
        // Update checks are best-effort; do not interrupt startup when offline.
      }
    })();
  }, 2500);
}

void bootstrap();
