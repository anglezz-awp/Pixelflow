import { api } from "../api/commands";
import type { CoreState, CoreStatus, IpCheckResult, SystemMetrics } from "../api/types";
import { extractCountryCode, renderCountryFlag, stripFlagEmoji } from "../components/CountryFlag";
import { renderModeSelector } from "../components/ModeSelector";
import { showSnackBar } from "../components/SnackBar";
import { renderTrafficChart, type TrafficPoint } from "../components/TrafficChart";
import { appStore, escapeHtml, formatBytes, formatSpeed } from "../store/appStore";
import type { TrafficStats } from "../api/types";

let lastSysMetrics: SystemMetrics = {
  cpuPercent: 0,
  ramUsedGb: 0,
  ramTotalGb: 0,
  appCpuPercent: 0,
  appRamMb: 0,
};
let metricsScope: "system" | "app" = "system";
let lastIpInfo: IpCheckResult | null = null;
let ipChecking = false;
let ipCheckGeneration = 0;
let lastIpServerId: string | null = null;
let homePingGeneration = 0;
let homePingServerId: string | null = null;

async function runHomeNodePing(serverId: string): Promise<void> {
  const generation = ++homePingGeneration;
  homePingServerId = serverId;
  appStore.notify();

  try {
    const latencyMs = await api.pingServer(serverId);
    if (generation !== homePingGeneration || appStore.getActiveServer()?.id !== serverId) return;

    appStore.state.servers = appStore.state.servers.map((server) =>
      server.id === serverId ? { ...server, latencyMs } : server,
    );
    showSnackBar(`Пинг узла: ${latencyMs} мс`);
  } catch {
    if (generation !== homePingGeneration || appStore.getActiveServer()?.id !== serverId) return;

    appStore.state.servers = appStore.state.servers.map((server) =>
      server.id === serverId ? { ...server, latencyMs: null } : server,
    );
    showSnackBar("Узел не ответил на проверку пинга");
  } finally {
    if (generation === homePingGeneration) {
      homePingServerId = null;
      appStore.notify();
    }
  }
}

async function runIpCheck(expectedServerId: string | null): Promise<void> {
  const generation = ++ipCheckGeneration;
  ipChecking = true;
  appStore.notify();
  try {
    const result = await api.checkExternalIp();
    const status = appStore.state.status;
    if (
      generation === ipCheckGeneration &&
      (!expectedServerId ||
        (status.state === "connected" && status.activeServerId === expectedServerId))
    ) {
      lastIpInfo = result;
    }
  } catch (e) {
    if (generation === ipCheckGeneration) {
      showSnackBar(`Не удалось проверить IP: ${String(e)}`);
    }
  } finally {
    if (generation === ipCheckGeneration) {
      ipChecking = false;
      appStore.notify();
    }
  }
}

export function observeHomeCoreStatus(status: CoreStatus): void {
  if (status.state === "connecting") {
    ipCheckGeneration++;
    ipChecking = false;
    lastIpInfo = null;
    return;
  }
  if (status.state !== "connected") {
    ipCheckGeneration++;
    ipChecking = false;
    lastIpInfo = null;
    lastIpServerId = null;
    return;
  }
  if (!status.activeServerId || status.activeServerId === lastIpServerId) return;

  lastIpServerId = status.activeServerId;
  lastIpInfo = null;
  void runIpCheck(status.activeServerId);
}

function updateMetricsDisplay(): void {
  const cpuEl = document.getElementById("sys-cpu-val");
  const ramEl = document.getElementById("sys-ram-val");
  const badgeEl = document.getElementById("metrics-scope-badge");
  if (badgeEl) {
    badgeEl.textContent = metricsScope === "system" ? "Весь ПК" : "Pixelflow + Ядро";
  }
  if (metricsScope === "system") {
    if (cpuEl) cpuEl.textContent = `${lastSysMetrics.cpuPercent.toFixed(0)}%`;
    if (ramEl) {
      ramEl.textContent = `${lastSysMetrics.ramUsedGb.toFixed(1)} / ${lastSysMetrics.ramTotalGb.toFixed(1)} GB`;
    }
  } else {
    if (cpuEl) cpuEl.textContent = `${lastSysMetrics.appCpuPercent.toFixed(1)}%`;
    if (ramEl) ramEl.textContent = `${lastSysMetrics.appRamMb.toFixed(0)} MB`;
  }
}

export function setHomeSystemMetrics(m: SystemMetrics): void {
  lastSysMetrics = m;
  updateMetricsDisplay();
}

export function updateHomeTrafficDom(stats: TrafficStats, history: TrafficPoint[]): void {
  const downSpeed = document.getElementById("stat-down-speed");
  const upSpeed = document.getElementById("stat-up-speed");
  const totalDown = document.getElementById("stat-total-down");
  const totalUp = document.getElementById("stat-total-up");
  const chartSlot = document.getElementById("traffic-chart-slot");

  if (downSpeed) downSpeed.textContent = `↓ ${formatSpeed(stats.downBytesPerSec)}`;
  if (upSpeed) upSpeed.textContent = `↑ ${formatSpeed(stats.upBytesPerSec)}`;
  if (totalDown) totalDown.textContent = `↓ ${formatBytes(stats.totalDownBytes)}`;
  if (totalUp) totalUp.textContent = `↑ ${formatBytes(stats.totalUpBytes)}`;
  if (chartSlot) renderTrafficChart(chartSlot, history);
}

function formatElapsed(startedAt: number | null): string {
  if (!startedAt) return "00:00:00";
  const sec = Math.max(0, Math.floor(Date.now() / 1000) - startedAt);
  const h = String(Math.floor(sec / 3600)).padStart(2, "0");
  const m = String(Math.floor((sec % 3600) / 60)).padStart(2, "0");
  const s = String(sec % 60).padStart(2, "0");
  return `${h}:${m}:${s}`;
}

function stateLabel(state: CoreState): { title: string; subtitle: string } {
  switch (state) {
    case "connected":
      return { title: "Защищено", subtitle: "Трафик шифруется через Xray-core" };
    case "connecting":
      return { title: "Подключение...", subtitle: "Запуск Xray-core и проверка маршрутов" };
    case "disconnecting":
      return { title: "Отключение...", subtitle: "Остановка ядра и откат прокси" };
    case "error":
      return { title: "Ошибка запуска", subtitle: "Проверьте конфигурацию и логи" };
    default:
      return { title: "Не подключено", subtitle: "Готово к защищённому соединению" };
  }
}

export function renderHomeView(container: HTMLElement): void {
  const { status, config, traffic, trafficHistory, downloadProgress } = appStore.state;
  const activeServer = appStore.getActiveServer();
  const { title, subtitle } = stateLabel(status.state);
  const isBusy = status.state === "connecting" || status.state === "disconnecting";
  const isConnected = status.state === "connected";
  const isPingingActiveServer = activeServer != null && homePingServerId === activeServer.id;
  const serverCountry = activeServer ? extractCountryCode(activeServer.name) : null;
  const cleanServerName = activeServer ? stripFlagEmoji(activeServer.name) || activeServer.name : "";

  container.innerHTML = `
    <div class="view-page">
      ${
        downloadProgress
          ? `
        <div class="m3-card" style="background-color: var(--md-sys-color-tertiary-container); color: var(--md-sys-color-on-tertiary-container);">
          <div class="space-between">
            <div class="row">
              <span class="m3-icon">download</span>
              <div>
                <div class="type-title-medium">
                  Обновление ${escapeHtml(downloadProgress.component)} (${downloadProgress.status})...
                </div>
                <div class="type-body-small">
                  ${formatBytes(downloadProgress.downloadedBytes)} ${downloadProgress.totalBytes ? `/ ${formatBytes(downloadProgress.totalBytes)}` : ""}
                </div>
              </div>
            </div>
          </div>
          <md-linear-progress style="margin-top: 12px; width: 100%;" value="${(downloadProgress.percent / 100).toFixed(2)}"></md-linear-progress>
        </div>
      `
          : ""
      }

      ${
        config.proxyMode === "tun" && !status.isElevated
          ? `
        <div class="m3-card" style="background-color: var(--md-sys-color-error-container); color: var(--md-sys-color-on-error-container);">
          <div class="space-between">
            <div class="row">
              <span class="m3-icon">admin_panel_settings</span>
              <div>
                <div class="type-title-medium">Для TUN-режима требуются права администратора</div>
                <div class="type-body-small">Перезапустите Pixelflow с UAC-повышением прав для работы виртуального адаптера.</div>
              </div>
            </div>
            <md-filled-tonal-button id="btn-uac-relaunch">Перезапустить (UAC)</md-filled-tonal-button>
          </div>
        </div>
      `
          : ""
      }

      <!-- Expressive Hero Status Card -->
      <div class="m3-card hero-card ${isConnected ? "connected" : ""}">
        <div class="col" style="gap: 10px;">
          <div class="row">
            <span class="m3-icon filled" style="font-size: 28px; color: ${isConnected ? "var(--md-sys-color-on-primary-container)" : "var(--md-sys-color-primary)"};">
              ${isConnected ? "verified_user" : "gpp_maybe"}
            </span>
            <span class="type-headline-small">${title}</span>
          </div>
          <div class="type-body-medium" style="opacity: 0.85;">${escapeHtml(status.lastError ?? subtitle)}</div>
          <div id="mode-selector-slot" style="margin-top: 4px;"></div>
        </div>

        <div class="col" style="align-items: center; gap: 8px; flex-shrink: 0;">
          <button id="btn-connect-fab" class="connect-fab ${isBusy ? "connecting" : ""} ${isConnected ? "connected" : ""}" ${isBusy ? "disabled" : ""}>
            <md-ripple></md-ripple>
            ${
              isBusy
                ? `<md-circular-progress indeterminate style="--md-circular-progress-size: 32px;"></md-circular-progress>`
                : `<span class="m3-icon filled" style="font-size: 28px;">${isConnected ? "power_settings_new" : "bolt"}</span>
                   <span class="type-title-medium" style="font-weight: 600;">${isConnected ? "Отключить" : "Подключить"}</span>`
            }
          </button>
          <div class="type-label-medium mono" style="opacity: 0.8;" id="session-timer">
            ${isConnected ? `Сессия: ${formatElapsed(status.startedAt)}` : activeServer ? `${activeServer.protocol.toUpperCase()} • ${activeServer.address}` : "Сервер не выбран"}
          </div>
        </div>
      </div>

      <!-- Adaptive Grid: Active Server + Traffic Speed + System Monitor -->
      <div class="grid-2">
        <div class="m3-card interactive" id="card-active-server">
          <md-ripple></md-ripple>
          <div class="space-between">
            <div class="col" style="gap: 6px; min-width: 0;">
              <span class="type-label-medium muted">Активный сервер</span>
              <div class="row" style="gap: 10px; min-width: 0;">
                ${activeServer ? renderCountryFlag(serverCountry, 24) : ""}
                <span class="type-title-medium" style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">
                  ${activeServer ? escapeHtml(cleanServerName) : "Нажмите, чтобы добавить сервер"}
                </span>
              </div>
              <span class="type-body-small muted mono">
                ${activeServer ? `${activeServer.protocol.toUpperCase()} • ${activeServer.tls.security.toUpperCase()} • ${activeServer.address}:${activeServer.port}` : "Подписки, ссылки или QR-код"}
              </span>
            </div>
            <div class="row" style="gap: 8px; flex-shrink: 0;">
              ${
                activeServer?.latencyMs != null
                  ? `<span class="type-label-medium mono" style="padding: 4px 10px; border-radius: 999px; background: var(--md-sys-color-secondary-container); color: var(--md-sys-color-on-secondary-container);">${activeServer.latencyMs} ms</span>`
                  : ""
              }
              <span class="m3-icon muted">chevron_right</span>
            </div>
          </div>
        </div>

        <div class="m3-card">
          <div class="space-between" style="height: 100%;">
            <div class="col" style="gap: 4px;">
              <span class="type-label-medium muted">Скорость (↓ / ↑)</span>
              <span id="stat-down-speed" class="type-title-medium mono" style="color: var(--md-sys-color-primary);">
                ↓ ${formatSpeed(traffic.downBytesPerSec)}
              </span>
              <span id="stat-up-speed" class="type-body-medium mono" style="color: var(--md-sys-color-tertiary);">
                ↑ ${formatSpeed(traffic.upBytesPerSec)}
              </span>
            </div>
            <div class="col" style="gap: 4px; text-align: right;">
              <span class="type-label-medium muted">За сессию</span>
              <span id="stat-total-down" class="type-body-medium mono">↓ ${formatBytes(traffic.totalDownBytes)}</span>
              <span id="stat-total-up" class="type-body-medium mono">↑ ${formatBytes(traffic.totalUpBytes)}</span>
            </div>
          </div>
        </div>

        <!-- System & Network Monitor Tile -->
        <div class="m3-card" style="grid-column: 1 / -1;">
          <div class="space-between" style="flex-wrap: wrap; gap: 16px;">
            <div class="row" style="gap: 24px; flex-wrap: wrap;">
              <div id="btn-toggle-metrics-scope" class="row" style="gap: 20px; cursor: pointer; padding: 6px 12px; border-radius: 14px; background: var(--md-sys-color-surface-container-high);" title="Нажмите для переключения: Весь ПК / Pixelflow + Ядро">
                <div class="col" style="gap: 2px;">
                  <span class="type-label-medium muted">CPU</span>
                  <span class="type-title-medium mono" id="sys-cpu-val">${metricsScope === "system" ? `${lastSysMetrics.cpuPercent.toFixed(0)}%` : `${lastSysMetrics.appCpuPercent.toFixed(1)}%`}</span>
                </div>
                <div class="col" style="gap: 2px;">
                  <span class="type-label-medium muted">RAM</span>
                  <span class="type-title-medium mono" id="sys-ram-val">${metricsScope === "system" ? `${lastSysMetrics.ramUsedGb.toFixed(1)} / ${lastSysMetrics.ramTotalGb.toFixed(1)} GB` : `${lastSysMetrics.appRamMb.toFixed(0)} MB`}</span>
                </div>
                <span id="metrics-scope-badge" class="type-label-medium" style="padding: 3px 9px; border-radius: 999px; background: var(--md-sys-color-secondary-container); color: var(--md-sys-color-on-secondary-container); font-size: 11px;">
                  ${metricsScope === "system" ? "Весь ПК" : "Pixelflow + Ядро"}
                </span>
              </div>
              <div class="col" style="gap: 2px;">
                <span class="type-label-medium muted">Пинг узла</span>
                <div class="row" style="gap: 8px;">
                  <span class="type-title-medium mono">${isPingingActiveServer ? "Проверка…" : activeServer?.latencyMs != null ? `${activeServer.latencyMs} ms` : "—"}</span>
                  <md-filled-tonal-button id="btn-ping-node" ${!activeServer || isPingingActiveServer ? "disabled" : ""}>
                    ${isPingingActiveServer ? "Пингую…" : "Пинг"}
                  </md-filled-tonal-button>
                </div>
              </div>
            </div>

            <div class="row" style="gap: 12px;">
              ${
                lastIpInfo
                  ? `<div class="row" style="gap: 8px; padding: 6px 12px; border-radius: 999px; background: var(--md-sys-color-surface-container-high);">
                       ${renderCountryFlag(lastIpInfo.countryCode, 20)}
                       <span class="type-body-small mono">${escapeHtml(lastIpInfo.ip)}</span>
                       <span class="type-body-small muted">${escapeHtml(lastIpInfo.country)}</span>
                     </div>`
                  : ""
              }
              <md-filled-tonal-button id="btn-check-ip" ${ipChecking ? "disabled" : ""}>
                ${ipChecking ? "Проверка..." : "Проверить IP"}
              </md-filled-tonal-button>
            </div>
          </div>
        </div>
      </div>

      <!-- Live Traffic Chart (stretches vertically with window) -->
      <div class="m3-card grow" style="gap: 12px;">
        <div class="space-between">
          <span class="type-title-medium">Трафик в реальном времени</span>
          <div class="row type-label-medium muted">
            <span style="color: var(--md-sys-color-primary);">● Download</span>
            <span style="color: var(--md-sys-color-tertiary);">● Upload</span>
          </div>
        </div>
        <div id="traffic-chart-slot" style="flex: 1; min-height: 110px;"></div>
      </div>
    </div>
  `;

  const modeSlot = container.querySelector<HTMLElement>("#mode-selector-slot");
  if (modeSlot) {
    renderModeSelector(modeSlot, config.proxyMode, async (newMode) => {
      appStore.state.config = { ...appStore.state.config, proxyMode: newMode };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
      if (appStore.state.status.state === "connected") {
        showSnackBar("Режим изменён. Переподключитесь для применения.");
      }
    });
  }

  const chartSlot = container.querySelector<HTMLElement>("#traffic-chart-slot");
  if (chartSlot) {
    renderTrafficChart(chartSlot, trafficHistory);
  }

  container.querySelector("#card-active-server")?.addEventListener("click", () => {
    appStore.state.activeTab = "servers";
    appStore.notify();
  });

  container.querySelector("#btn-toggle-metrics-scope")?.addEventListener("click", () => {
    metricsScope = metricsScope === "system" ? "app" : "system";
    updateMetricsDisplay();
  });

  container.querySelector("#btn-check-ip")?.addEventListener("click", async () => {
    const status = appStore.state.status;
    await runIpCheck(status.state === "connected" ? status.activeServerId : null);
  });

  container.querySelector("#btn-ping-node")?.addEventListener("click", () => {
    if (activeServer) void runHomeNodePing(activeServer.id);
  });

  container.querySelector("#btn-uac-relaunch")?.addEventListener("click", async () => {
    try {
      await api.relaunchAsAdmin();
    } catch (e) {
      showSnackBar(String(e));
    }
  });

  container.querySelector("#btn-connect-fab")?.addEventListener("click", async () => {
    const st = appStore.state.status.state;
    if (st === "connected" || st === "connecting") {
      try {
        appStore.state.status = await api.disconnectVpn();
      } catch (e) {
        showSnackBar(`Ошибка отключения: ${String(e)}`);
      }
      appStore.notify();
      return;
    }

    if (!appStore.getActiveServer()) {
      showSnackBar("Сначала добавьте хотя бы один сервер");
      appStore.state.activeTab = "servers";
      appStore.notify();
      return;
    }

    try {
      appStore.state.status = await api.connectVpn(appStore.state.config.activeServerId);
    } catch (e) {
      const msg = String(e);
      if (msg.includes("ELEVATION_REQUIRED")) {
        showSnackBar("Для TUN-режима требуются права администратора (UAC)");
      } else {
        showSnackBar(`Ошибка подключения: ${msg}`);
      }
    }
    appStore.notify();
  });
}
