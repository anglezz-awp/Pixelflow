import { writeText } from "@tauri-apps/plugin-clipboard-manager";
import { api } from "../api/commands";
import type {
  ProcessInfo,
  RoutingPreset,
  RoutingRule,
  RuleAction,
  RuleMatchType,
  SplitTunnelMode,
} from "../api/types";
import { showSnackBar } from "../components/SnackBar";
import { appStore, escapeHtml } from "../store/appStore";

let cachedProcesses: ProcessInfo[] = [];
let showProcessModal = false;
let processSearch = "";
let configPreview = "";

export function renderRoutingView(container: HTMLElement): void {
  const { config } = appStore.state;
  const presets: { id: RoutingPreset; label: string }[] = [
    { id: "smartRuDirect", label: "Умный обход (РФ напрямую)" },
    { id: "globalProxy", label: "Глобальный прокси" },
    { id: "targetedProxy", label: "Точечный режим" },
  ];

  const stModes: { id: SplitTunnelMode; label: string }[] = [
    { id: "disabled", label: "Выключено" },
    { id: "excludeSelected", label: "Исключить выбранные (Direct)" },
    { id: "includeOnlySelected", label: "Только выбранные (Proxy)" },
  ];

  container.innerHTML = `
    <div class="view-page">
      <div class="type-headline-small">Маршрутизация и сеть</div>

      <!-- Network, Ports & TUN Parameters -->
      <div class="m3-card col">
        <div class="space-between">
          <div class="type-title-medium">Сеть, порты и параметры TUN</div>
          <md-filled-tonal-button id="btn-save-net">Применить сеть</md-filled-tonal-button>
        </div>
        <div class="grid-2">
          <md-outlined-text-field id="net-socks-port" type="number" label="Порт SOCKS5" value="${config.mixedPort}"></md-outlined-text-field>
          <md-outlined-text-field id="net-http-port" type="number" label="Порт HTTP" value="${config.httpPort}"></md-outlined-text-field>
        </div>
        <div class="grid-2">
          <div class="space-between">
            <div>
              <div class="type-body-medium">Allow LAN (0.0.0.0)</div>
              <div class="type-body-small muted">Раздача прокси по локальной сети</div>
            </div>
            <md-switch icons id="net-allow-lan" ${config.allowLan ? "selected" : ""}></md-switch>
          </div>
          <div class="space-between">
            <div>
              <div class="type-body-medium">Поддержка IPv6</div>
              <div class="type-body-small muted">При выключении используется только IPv4</div>
            </div>
            <md-switch icons id="net-ipv6" ${config.enableIpv6 ? "selected" : ""}></md-switch>
          </div>
        </div>
        <div class="row" style="flex-wrap: wrap;">
          <span class="type-body-small muted">MTU для TUN:</span>
          ${[1500, 1400, 1280]
            .map(
              (mtu) =>
                `<md-filter-chip class="mtu-chip" label="${mtu}" data-mtu="${mtu}" ${config.tunMtu === mtu ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>
      </div>

      <!-- Presets -->
      <div class="m3-card col">
        <div class="type-title-medium">Пресеты маршрутизации</div>
        <div class="row" style="flex-wrap: wrap;">
          ${presets
            .map(
              (p) =>
                `<md-filter-chip class="preset-chip" label="${p.label}" data-preset="${p.id}" ${config.routingPreset === p.id ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>
        <div class="type-body-small muted">
          «Умный обход» направляет geoip-ru, geosite-category-ru, .ru/.рф/.su и российские банки/госсервисы напрямую, а рекламу блокирует.
        </div>
      </div>

      <!-- Split Tunneling -->
      <div class="m3-card col">
        <div class="space-between">
          <div>
            <div class="type-title-medium">Split Tunneling (по процессам .exe)</div>
            <div class="type-body-small muted">Выбрано процессов: ${config.splitTunneling.processes.length}</div>
          </div>
          <md-filled-tonal-button id="btn-pick-procs">Выбрать .exe процессы</md-filled-tonal-button>
        </div>
        <div class="row" style="flex-wrap: wrap;">
          ${stModes
            .map(
              (m) =>
                `<md-filter-chip class="st-chip" label="${m.label}" data-st="${m.id}" ${config.splitTunneling.mode === m.id ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>
        ${
          config.splitTunneling.processes.length > 0
            ? `<div class="row" style="flex-wrap: wrap; gap: 6px;">
                 ${config.splitTunneling.processes
                   .map(
                     (proc) =>
                       `<md-filter-chip selected label="${escapeHtml(proc)}" class="proc-remove-chip" data-proc="${escapeHtml(proc)}"></md-filter-chip>`,
                   )
                   .join("")}
               </div>`
            : ""
        }
      </div>

      <!-- Custom Rules -->
      <div class="m3-card col">
        <div class="type-title-medium">Пользовательские правила</div>
        <div class="row" style="flex-wrap: wrap;">
          <select id="rule-match-type" style="padding: 10px 12px; border-radius: 12px; border: 1px solid var(--md-sys-color-outline); background: var(--md-sys-color-surface-container-lowest); color: var(--md-sys-color-on-surface);">
            <option value="domainSuffix">Доменный суффикс</option>
            <option value="domain">Точный домен</option>
            <option value="domainKeyword">Ключевое слово</option>
            <option value="ipCidr">IP / CIDR</option>
          </select>
          <md-outlined-text-field id="rule-value" label="Например: example.com или 1.2.3.0/24" style="flex: 1; min-width: 220px;"></md-outlined-text-field>
          <select id="rule-action" style="padding: 10px 12px; border-radius: 12px; border: 1px solid var(--md-sys-color-outline); background: var(--md-sys-color-surface-container-lowest); color: var(--md-sys-color-on-surface);">
            <option value="proxy">Proxy</option>
            <option value="direct">Direct</option>
            <option value="block">Block</option>
          </select>
          <md-filled-button id="btn-add-rule">Добавить</md-filled-button>
        </div>

        <div class="col" style="gap: 8px;">
          ${
            config.customRules.length > 0
              ? config.customRules
                  .map(
                    (r) => `
                  <div class="space-between" style="padding: 8px 12px; border-radius: 12px; background: var(--md-sys-color-surface-container-lowest);">
                    <div class="row">
                      <md-switch icons class="rule-toggle" data-rule-id="${r.id}" ${r.enabled ? "selected" : ""}></md-switch>
                      <span class="type-label-medium mono">${r.matchType}</span>
                      <span class="type-body-medium mono">${escapeHtml(r.values.join(", "))}</span>
                      <span class="type-label-medium" style="padding: 2px 8px; border-radius: 999px; background: var(--md-sys-color-secondary-container); color: var(--md-sys-color-on-secondary-container);">${r.action.toUpperCase()}</span>
                    </div>
                    <button class="m3-win-btn btn-del-rule" data-rule-id="${r.id}">
                      <md-ripple></md-ripple>
                      <span class="m3-icon" style="font-size: 18px;">delete</span>
                    </button>
                  </div>
                `,
                  )
                  .join("")
              : `<div class="type-body-small muted">Пользовательских правил пока нет</div>`
          }
        </div>
      </div>

      <!-- DNS -->
      <div class="m3-card col">
        <div class="type-title-medium">Раздельный DNS (DoH / DoT / DoQ / FakeIP)</div>
        <div class="grid-2">
          <md-outlined-text-field id="dns-remote" label="Remote DNS (для Proxy)" value="${escapeHtml(config.dns.remoteDns)}"></md-outlined-text-field>
          <md-outlined-text-field id="dns-direct" label="Direct DNS (для РФ / Direct)" value="${escapeHtml(config.dns.directDns)}"></md-outlined-text-field>
        </div>
        <div class="space-between">
          <div class="row">
            <md-switch icons id="dns-fakeip" ${config.dns.enableFakeIp ? "selected" : ""}></md-switch>
            <div>
              <div class="type-body-medium">Включить FakeIP</div>
              <div class="type-body-small muted">Ускоряет резолв в TUN-режиме (198.18.0.0/15)</div>
            </div>
          </div>
          <md-filled-tonal-button id="btn-save-dns">Применить DNS</md-filled-tonal-button>
        </div>
      </div>

      <!-- Xray-core config.json preview -->
      <div class="m3-card col">
        <div class="space-between">
          <div class="type-title-medium">Итоговый config.json (Xray-core)</div>
          <div class="row">
            <md-outlined-button id="btn-preview-cfg">Сгенерировать</md-outlined-button>
            <md-filled-tonal-button id="btn-copy-cfg">Копировать</md-filled-tonal-button>
          </div>
        </div>
        ${
          configPreview
            ? `<pre class="mono type-body-small" style="max-height: 280px; overflow: auto; padding: 12px; border-radius: 12px; background: var(--md-sys-color-surface-container-lowest); margin: 0;">${escapeHtml(configPreview)}</pre>`
            : `<div class="type-body-small muted">Нажмите «Сгенерировать», чтобы просмотреть JSON-конфигурацию для активного сервера.</div>`
        }
      </div>
    </div>

    ${
      showProcessModal
        ? `
      <div style="position: fixed; inset: 0; background: rgba(0,0,0,0.45); display: flex; align-items: center; justify-content: center; z-index: 5000;">
        <div class="m3-card col" style="width: 560px; max-height: 75vh; background: var(--md-sys-color-surface-container-high);">
          <div class="space-between">
            <span class="type-title-medium">Выбор запущенных процессов (.exe)</span>
            <md-text-button id="btn-close-procs">Готово</md-text-button>
          </div>
          <md-outlined-text-field id="proc-search" label="Поиск процесса..." value="${escapeHtml(processSearch)}"></md-outlined-text-field>
          <div class="col" style="overflow-y: auto; max-height: 45vh; gap: 6px;">
            ${cachedProcesses
              .filter((p) => p.name.toLowerCase().includes(processSearch.toLowerCase()))
              .map((p) => {
                const selected = config.splitTunneling.processes.includes(p.name);
                return `
                  <div class="space-between" style="padding: 8px 12px; border-radius: 12px; background: var(--md-sys-color-surface-container-low);">
                    <div style="min-width: 0;">
                      <div class="type-body-medium mono">${escapeHtml(p.name)}</div>
                      <div class="type-body-small muted" style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">${escapeHtml(p.path || `PID ${p.pid}`)}</div>
                    </div>
                    <md-switch icons class="proc-pick-switch" data-proc="${escapeHtml(p.name)}" ${selected ? "selected" : ""}></md-switch>
                  </div>
                `;
              })
              .join("")}
          </div>
        </div>
      </div>
    `
        : ""
    }
  `;

  // Network & TUN MTU
  container.querySelectorAll<HTMLElement>(".mtu-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const mtu = Number(chip.dataset.mtu);
      if (!mtu) return;
      appStore.state.config = { ...appStore.state.config, tunMtu: mtu };
      await api.saveConfig(appStore.state.config);
      showSnackBar(`MTU для TUN установлен: ${mtu}`);
      appStore.notify();
    });
  });

  container.querySelector("#btn-save-net")?.addEventListener("click", async () => {
    const socks = Number(container.querySelector<HTMLInputElement>("#net-socks-port")?.value) || 2080;
    const http = Number(container.querySelector<HTMLInputElement>("#net-http-port")?.value) || 2081;
    const allowLan =
      container.querySelector<HTMLInputElement & { selected?: boolean }>("#net-allow-lan")
        ?.selected ?? false;
    const enableIpv6 =
      container.querySelector<HTMLInputElement & { selected?: boolean }>("#net-ipv6")?.selected ??
      true;

    appStore.state.config = {
      ...appStore.state.config,
      mixedPort: socks,
      httpPort: http,
      allowLan,
      enableIpv6,
    };
    await api.saveConfig(appStore.state.config);
    showSnackBar("Сетевые параметры сохранены");
    appStore.notify();
  });

  // Preset chips
  container.querySelectorAll<HTMLElement>(".preset-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const preset = chip.dataset.preset as RoutingPreset | undefined;
      if (!preset) return;
      appStore.state.config = { ...appStore.state.config, routingPreset: preset };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    });
  });

  // Split Tunneling mode chips
  container.querySelectorAll<HTMLElement>(".st-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const mode = chip.dataset.st as SplitTunnelMode | undefined;
      if (!mode) return;
      appStore.state.config = {
        ...appStore.state.config,
        splitTunneling: { ...appStore.state.config.splitTunneling, mode },
      };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    });
  });

  // Remove process chip
  container.querySelectorAll<HTMLElement>(".proc-remove-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const proc = chip.dataset.proc;
      if (!proc) return;
      const next = appStore.state.config.splitTunneling.processes.filter((p) => p !== proc);
      appStore.state.config = {
        ...appStore.state.config,
        splitTunneling: { ...appStore.state.config.splitTunneling, processes: next },
      };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    });
  });

  // Process picker modal
  container.querySelector("#btn-pick-procs")?.addEventListener("click", async () => {
    cachedProcesses = await api.listRunningProcesses();
    showProcessModal = true;
    appStore.notify();
  });

  container.querySelector("#btn-close-procs")?.addEventListener("click", () => {
    showProcessModal = false;
    appStore.notify();
  });

  container.querySelector<HTMLInputElement>("#proc-search")?.addEventListener("input", (e) => {
    processSearch = (e.target as HTMLInputElement).value;
    appStore.notify();
  });

  container.querySelectorAll<HTMLElement>(".proc-pick-switch").forEach((sw) => {
    sw.addEventListener("change", async () => {
      const proc = sw.dataset.proc;
      if (!proc) return;
      const current = new Set(appStore.state.config.splitTunneling.processes);
      if (current.has(proc)) current.delete(proc);
      else current.add(proc);
      appStore.state.config = {
        ...appStore.state.config,
        splitTunneling: {
          ...appStore.state.config.splitTunneling,
          processes: Array.from(current),
        },
      };
      await api.saveConfig(appStore.state.config);
    });
  });

  // Add custom rule
  container.querySelector("#btn-add-rule")?.addEventListener("click", async () => {
    const matchType = (container.querySelector<HTMLSelectElement>("#rule-match-type")?.value ??
      "domainSuffix") as RuleMatchType;
    const rawVal = container.querySelector<HTMLInputElement>("#rule-value")?.value.trim() ?? "";
    const action = (container.querySelector<HTMLSelectElement>("#rule-action")?.value ??
      "proxy") as RuleAction;
    if (!rawVal) return;

    const newRule: RoutingRule = {
      id: crypto.randomUUID(),
      enabled: true,
      matchType,
      values: rawVal.split(",").map((s) => s.trim()).filter(Boolean),
      action,
      comment: null,
    };

    appStore.state.config = {
      ...appStore.state.config,
      customRules: [...appStore.state.config.customRules, newRule],
    };
    await api.saveConfig(appStore.state.config);
    appStore.notify();
  });

  container.querySelectorAll<HTMLElement>(".rule-toggle").forEach((sw) => {
    sw.addEventListener("change", async () => {
      const id = sw.dataset.ruleId;
      appStore.state.config = {
        ...appStore.state.config,
        customRules: appStore.state.config.customRules.map((r) =>
          r.id === id ? { ...r, enabled: !r.enabled } : r,
        ),
      };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    });
  });

  container.querySelectorAll<HTMLElement>(".btn-del-rule").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const id = btn.dataset.ruleId;
      appStore.state.config = {
        ...appStore.state.config,
        customRules: appStore.state.config.customRules.filter((r) => r.id !== id),
      };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    });
  });

  // DNS
  container.querySelector("#btn-save-dns")?.addEventListener("click", async () => {
    const remoteDns =
      container.querySelector<HTMLInputElement>("#dns-remote")?.value.trim() ||
      "https://1.1.1.1/dns-query";
    const directDns =
      container.querySelector<HTMLInputElement>("#dns-direct")?.value.trim() ||
      "https://77.88.8.8/dns-query";
    const enableFakeIp =
      container.querySelector<HTMLInputElement & { selected?: boolean }>("#dns-fakeip")?.selected ??
      false;

    appStore.state.config = {
      ...appStore.state.config,
      dns: { ...appStore.state.config.dns, remoteDns, directDns, enableFakeIp },
    };
    await api.saveConfig(appStore.state.config);
    showSnackBar("Настройки DNS сохранены");
    appStore.notify();
  });

  // Config preview
  container.querySelector("#btn-preview-cfg")?.addEventListener("click", async () => {
    try {
      configPreview = await api.exportSingboxConfig();
      appStore.notify();
    } catch (e) {
      showSnackBar(String(e));
    }
  });

  container.querySelector("#btn-copy-cfg")?.addEventListener("click", async () => {
    try {
      const txt = configPreview || (await api.exportSingboxConfig());
      await writeText(txt);
      showSnackBar("config.json скопирован в буфер обмена");
    } catch (e) {
      showSnackBar(String(e));
    }
  });
}
