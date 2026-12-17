import { readText } from "@tauri-apps/plugin-clipboard-manager";
import { open } from "@tauri-apps/plugin-dialog";
import { api } from "../api/commands";
import type { ServerNode, SubscriptionGroup } from "../api/types";
import { extractCountryCode, renderCountryFlag, stripFlagEmoji } from "../components/CountryFlag";
import { showSnackBar } from "../components/SnackBar";
import { appStore, escapeHtml, formatBytes } from "../store/appStore";

function formatExpire(expire: number | null): string {
  if (!expire) return "Бессрочно";
  const d = new Date(expire * 1000);
  return d.toLocaleDateString("ru-RU");
}

function renderSubscriptionCard(sub: SubscriptionGroup): string {
  const ui = sub.userInfo;
  const used = ui ? ui.upload + ui.download : 0;
  const total = ui?.total ?? 0;
  const ratio = total > 0 ? Math.min(1, used / total) : 0;

  return `
    <div class="m3-card" style="background-color: var(--md-sys-color-surface-container-high);">
      <div class="space-between">
        <div>
          <div class="type-title-medium">${escapeHtml(sub.name)}</div>
          <div class="type-body-small muted">
            ${
              ui
                ? `Использовано: ${formatBytes(used)} из ${total > 0 ? formatBytes(total) : "∞"} • До: ${formatExpire(ui.expire)}`
                : `Узлов: ${sub.nodeIds.length}`
            }
          </div>
        </div>
        <div class="row">
          <md-filled-tonal-button class="btn-sub-update" data-sub-id="${sub.id}">
            Обновить
          </md-filled-tonal-button>
          <md-text-button class="btn-sub-delete" data-sub-id="${sub.id}">
            Удалить
          </md-text-button>
        </div>
      </div>
      ${
        total > 0
          ? `<md-linear-progress value="${ratio.toFixed(3)}" style="margin-top: 10px; width: 100%;"></md-linear-progress>`
          : ""
      }
    </div>
  `;
}

function renderServerCard(node: ServerNode, isActive: boolean): string {
  const hasFallback =
    Boolean(node.rawBalancer) || (Array.isArray(node.rawOutbounds) && node.rawOutbounds.length > 1);
  const isXhttp = node.transport.type === "xhttp";
  const countryCode = extractCountryCode(node.name);
  const cleanName = stripFlagEmoji(node.name) || node.name;

  return `
    <div class="m3-card interactive ${isActive ? "selected" : ""}" data-server-id="${node.id}">
      <md-ripple></md-ripple>
      <div class="space-between">
        <div class="col" style="gap: 4px; min-width: 0;">
          <div class="row" style="gap: 8px;">
            ${isActive ? `<span class="m3-icon filled" style="font-size: 18px;">check_circle</span>` : ""}
            ${renderCountryFlag(countryCode, 20)}
            <span class="type-title-medium" style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">
              ${escapeHtml(cleanName)}
            </span>
            ${
              hasFallback
                ? `<span class="type-label-medium" style="padding: 2px 8px; border-radius: 999px; background: var(--md-sys-color-tertiary-container); color: var(--md-sys-color-on-tertiary-container); font-size: 11px;">Fallback</span>`
                : ""
            }
            ${
              isXhttp
                ? `<span class="type-label-medium" style="padding: 2px 8px; border-radius: 999px; background: var(--md-sys-color-primary-container); color: var(--md-sys-color-on-primary-container); font-size: 11px;">XHTTP</span>`
                : ""
            }
          </div>
          <div class="type-body-small mono" style="opacity: 0.85;">
            ${node.protocol.toUpperCase()} • ${node.tls.security.toUpperCase()} • ${escapeHtml(node.address)}:${node.port}
          </div>
        </div>
        <div class="row" style="gap: 6px; flex-shrink: 0;">
          <span class="type-label-medium mono" style="padding: 4px 10px; border-radius: 999px; background: var(--md-sys-color-surface-container-highest); color: var(--md-sys-color-on-surface);">
            ${node.latencyMs != null ? `${node.latencyMs} ms` : "—"}
          </span>
          <button class="m3-win-btn btn-ping-one" data-ping-id="${node.id}" title="Пинг">
            <md-ripple></md-ripple>
            <span class="m3-icon" style="font-size: 18px;">speed</span>
          </button>
          <button class="m3-win-btn btn-del-one" data-del-id="${node.id}" title="Удалить">
            <md-ripple></md-ripple>
            <span class="m3-icon" style="font-size: 18px;">delete</span>
          </button>
        </div>
      </div>
    </div>
  `;
}

export function renderServersView(container: HTMLElement): void {
  const { servers, subscriptions, config, selectedSubFilter } = appStore.state;
  const filtered = servers.filter((s) => {
    if (selectedSubFilter === "all") return true;
    if (selectedSubFilter === "manual") return s.subscriptionId === null;
    return s.subscriptionId === selectedSubFilter;
  });

  const activeSub = subscriptions.find((s) => s.id === selectedSubFilter);

  container.innerHTML = `
    <div class="view-page">
      <div class="space-between" style="flex-wrap: wrap;">
        <div>
          <div class="type-headline-medium">Серверы и подписки</div>
          <div class="type-body-small muted">Нажмите Ctrl+V в любом месте для мгновенного импорта ссылки или подписки</div>
        </div>
        <div class="row" style="flex-wrap: wrap;">
          <md-filled-button id="btn-import-sub">Подписка URL</md-filled-button>
          <md-filled-tonal-button id="btn-import-clip">Из буфера (Ctrl+V)</md-filled-tonal-button>
          <md-outlined-button id="btn-import-qr-screen">QR с экрана</md-outlined-button>
          <md-outlined-button id="btn-import-qr-file">QR из файла</md-outlined-button>
        </div>
      </div>

      <!-- Subscription URL inline box (hidden by default) -->
      <div class="m3-card" id="sub-input-card" style="display: none; background-color: var(--md-sys-color-surface-container-high);">
        <div class="row" style="width: 100%;">
          <md-outlined-text-field id="input-sub-url" label="URL подписки (Clash / Base64 / VLESS)" style="flex: 1;"></md-outlined-text-field>
          <md-outlined-text-field id="input-sub-name" label="Название (опц.)" style="width: 200px;"></md-outlined-text-field>
          <md-filled-button id="btn-sub-confirm">Добавить</md-filled-button>
        </div>
      </div>

      <!-- Filter Chips + Mass actions -->
      <div class="space-between" style="flex-wrap: wrap;">
        <div class="row" style="flex-wrap: wrap; gap: 8px;">
          <md-filter-chip label="Все (${servers.length})" data-filter="all" ${selectedSubFilter === "all" ? "selected" : ""}></md-filter-chip>
          <md-filter-chip label="Вручную" data-filter="manual" ${selectedSubFilter === "manual" ? "selected" : ""}></md-filter-chip>
          ${subscriptions
            .map(
              (sub) =>
                `<md-filter-chip label="${escapeHtml(sub.name)} (${sub.nodeIds.length})" data-filter="${sub.id}" ${selectedSubFilter === sub.id ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>
        <div class="row">
          <md-filled-tonal-button id="btn-ping-all">Пинг всех</md-filled-tonal-button>
          <md-outlined-button id="btn-sort-ping">По пингу</md-outlined-button>
        </div>
      </div>

      ${activeSub ? renderSubscriptionCard(activeSub) : ""}

      <div class="col" style="gap: 10px;">
        ${
          filtered.length > 0
            ? filtered.map((s) => renderServerCard(s, s.id === config.activeServerId)).join("")
            : `<div class="m3-card muted" style="text-align: center; padding: 36px;">
                 Список серверов пуст. Вставьте ссылку (Ctrl+V), добавьте подписку или отсканируйте QR-код.
               </div>`
        }
      </div>
    </div>
  `;

  // Filter chips
  container.querySelectorAll<HTMLElement>("md-filter-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      appStore.state.selectedSubFilter = chip.dataset.filter ?? "all";
      appStore.notify();
    });
  });

  // Toggle sub input
  const subCard = container.querySelector<HTMLElement>("#sub-input-card");
  container.querySelector("#btn-import-sub")?.addEventListener("click", () => {
    if (subCard) {
      subCard.style.display = subCard.style.display === "none" ? "block" : "none";
    }
  });

  container.querySelector("#btn-sub-confirm")?.addEventListener("click", async () => {
    const urlEl = container.querySelector<HTMLInputElement>("#input-sub-url");
    const nameEl = container.querySelector<HTMLInputElement>("#input-sub-name");
    const url = urlEl?.value.trim() ?? "";
    if (!url) return;
    try {
      const group = await api.importSubscriptionUrl(url, nameEl?.value.trim() || null);
      const snap = await api.getAppState();
      appStore.state.servers = snap.servers;
      appStore.state.subscriptions = snap.subscriptions;
      appStore.state.config = snap.config;
      appStore.state.selectedSubFilter = group.id;
      showSnackBar(`Подписка «${group.name}» добавлена (${group.nodeIds.length} серверов)`);
      appStore.notify();
    } catch (e) {
      showSnackBar(`Ошибка подписки: ${String(e)}`);
    }
  });

  // Import from clipboard
  container.querySelector("#btn-import-clip")?.addEventListener("click", async () => {
    try {
      const txt = await readText();
      if (!txt?.trim()) {
        showSnackBar("Буфер обмена пуст");
        return;
      }
      await importTextOrUrl(txt.trim());
    } catch (e) {
      showSnackBar(`Ошибка импорта: ${String(e)}`);
    }
  });

  // QR from screen
  container.querySelector("#btn-import-qr-screen")?.addEventListener("click", async () => {
    try {
      const res = await api.importQrFromScreen();
      const snap = await api.getAppState();
      appStore.state.servers = snap.servers;
      appStore.state.config = snap.config;
      showSnackBar(`Импортировано с экрана: ${res.nodes.length}`);
      appStore.notify();
    } catch (e) {
      showSnackBar(String(e));
    }
  });

  // QR from file
  container.querySelector("#btn-import-qr-file")?.addEventListener("click", async () => {
    try {
      const path = await open({
        multiple: false,
        filters: [{ name: "Images", extensions: ["png", "jpg", "jpeg", "webp", "bmp"] }],
      });
      if (!path || typeof path !== "string") return;
      const res = await api.importQrFromFile(path);
      const snap = await api.getAppState();
      appStore.state.servers = snap.servers;
      appStore.state.config = snap.config;
      showSnackBar(`Импортировано из QR: ${res.nodes.length}`);
      appStore.notify();
    } catch (e) {
      showSnackBar(String(e));
    }
  });

  // Ping all & Sort
  container.querySelector("#btn-ping-all")?.addEventListener("click", async () => {
    const subId =
      selectedSubFilter !== "all" && selectedSubFilter !== "manual" ? selectedSubFilter : null;
    const res = await api.pingAllServers(subId);
    const map = new Map(res);
    appStore.state.servers = appStore.state.servers.map((s) =>
      map.has(s.id) ? { ...s, latencyMs: map.get(s.id) ?? null } : s,
    );
    showSnackBar("Тест задержки завершён");
    appStore.notify();
  });

  container.querySelector("#btn-sort-ping")?.addEventListener("click", () => {
    appStore.state.servers = [...appStore.state.servers].sort(
      (a, b) => (a.latencyMs ?? 99999) - (b.latencyMs ?? 99999),
    );
    appStore.notify();
  });

  // Subscription update/delete
  container.querySelectorAll<HTMLElement>(".btn-sub-update").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const id = btn.dataset.subId;
      if (!id) return;
      try {
        const updated = await api.updateSubscription(id);
        const snap = await api.getAppState();
        appStore.state.config = snap.config;
        appStore.state.servers = snap.servers;
        appStore.state.subscriptions = snap.subscriptions;
        showSnackBar(`Обновлено: ${updated.nodeIds.length} серверов`);
        appStore.notify();
      } catch (e) {
        showSnackBar(`Ошибка обновления: ${String(e)}`);
      }
    });
  });

  container.querySelectorAll<HTMLElement>(".btn-sub-delete").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const id = btn.dataset.subId;
      if (!id) return;
      await api.deleteSubscription(id);
      const snap = await api.getAppState();
      appStore.state.servers = snap.servers;
      appStore.state.subscriptions = snap.subscriptions;
      appStore.state.config = snap.config;
      appStore.state.selectedSubFilter = "all";
      showSnackBar("Подписка удалена");
      appStore.notify();
    });
  });

  // Server select / ping / delete
  container.querySelectorAll<HTMLElement>("[data-server-id]").forEach((card) => {
    card.addEventListener("click", async (ev) => {
      const target = ev.target as HTMLElement;
      if (target.closest(".btn-ping-one") || target.closest(".btn-del-one")) return;
      const id = card.dataset.serverId;
      if (!id) return;
      appStore.state.config = { ...appStore.state.config, activeServerId: id };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
      if (appStore.state.status.state === "connected") {
        appStore.state.status = await api.connectVpn(id);
        appStore.notify();
      }
    });
  });

  container.querySelectorAll<HTMLElement>(".btn-ping-one").forEach((btn) => {
    btn.addEventListener("click", async (e) => {
      e.stopPropagation();
      const id = btn.dataset.pingId;
      if (!id) return;
      try {
        const ms = await api.pingServer(id);
        appStore.state.servers = appStore.state.servers.map((s) =>
          s.id === id ? { ...s, latencyMs: ms } : s,
        );
      } catch {
        appStore.state.servers = appStore.state.servers.map((s) =>
          s.id === id ? { ...s, latencyMs: null } : s,
        );
        showSnackBar("Таймаут пинга");
      }
      appStore.notify();
    });
  });

  container.querySelectorAll<HTMLElement>(".btn-del-one").forEach((btn) => {
    btn.addEventListener("click", async (e) => {
      e.stopPropagation();
      const id = btn.dataset.delId;
      if (!id) return;
      await api.deleteServer(id);
      const snap = await api.getAppState();
      appStore.state.servers = snap.servers;
      appStore.state.config = snap.config;
      appStore.notify();
    });
  });
}

export async function importTextOrUrl(raw: string): Promise<void> {
  if (/^https?:\/\//i.test(raw)) {
    const group = await api.importSubscriptionUrl(raw, null);
    const snap = await api.getAppState();
    appStore.state.servers = snap.servers;
    appStore.state.subscriptions = snap.subscriptions;
    appStore.state.config = snap.config;
    showSnackBar(`Подписка «${group.name}» импортирована (${group.nodeIds.length})`);
  } else {
    const res = await api.importFromText(raw);
    const snap = await api.getAppState();
    appStore.state.servers = snap.servers;
    appStore.state.config = snap.config;
    showSnackBar(`Импортировано серверов: ${res.nodes.length}`);
  }
  appStore.notify();
}
