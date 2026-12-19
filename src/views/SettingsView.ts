import { writeText } from "@tauri-apps/plugin-clipboard-manager";
import { disable, enable } from "@tauri-apps/plugin-autostart";
import { api } from "../api/commands";
import type { ThemeMode, ThemeStyle } from "../api/types";
import { showSnackBar } from "../components/SnackBar";
import { appStore, escapeHtml } from "../store/appStore";
import { applyM3Theme } from "../theme/m3Theme";

const SEED_PRESETS = [
  "#6750A4", // Material Purple
  "#0B57D0", // Google Blue
  "#006A6A", // Teal
  "#146C2E", // Pixel Green
  "#B3261E", // Crimson
  "#984061", // Rose
];

const SETTINGS_CATEGORIES = [
  ["appearance", "palette", "Внешний вид"],
  ["subscription", "vpn_key", "Подписки"],
  ["behavior", "tune", "Поведение"],
  ["system", "settings_suggest", "Система"],
] as const;
let selectedSettingsCategory = "appearance";

export function renderSettingsView(container: HTMLElement): void {
  const { config, assets } = appStore.state;

  const themeModes: { id: ThemeMode; label: string }[] = [
    { id: "system", label: "Системная" },
    { id: "light", label: "Светлая" },
    { id: "dark", label: "Тёмная" },
  ];

  const themeStyles: { id: ThemeStyle; label: string }[] = [
    { id: "tonalSpot", label: "Цветная палитра" },
    { id: "monochrome", label: "Монохромная" },
  ];

  container.innerHTML = `
    <div class="view-page">
      <div class="settings-heading">
        <div><div class="type-headline-small">Настройки</div><div class="type-body-medium muted">Параметры приложения по категориям</div></div>
      </div>
      <div class="settings-layout">
        <nav class="settings-nav" aria-label="Категории настроек">
          ${SETTINGS_CATEGORIES.map(([id, icon, label]) => `<button class="settings-nav-button ${selectedSettingsCategory === id ? "selected" : ""}" data-settings-category="${id}" ${selectedSettingsCategory === id ? 'aria-current="page"' : ""}><span class="m3-icon">${icon}</span><span>${label}</span></button>`).join("")}
        </nav>
        <div class="settings-content">

      <!-- Material You Theme -->
      <section class="settings-section" data-settings-section="appearance"><div class="m3-card col">
        <div class="type-title-medium">Оформление Material You (HCT)</div>

        <div class="row" style="flex-wrap: wrap;">
          ${themeModes
            .map(
              (m) =>
                `<md-filter-chip class="theme-mode-chip" label="${m.label}" data-theme-mode="${m.id}" ${config.theme.mode === m.id ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>

        <div class="row" style="flex-wrap: wrap;">
          ${themeStyles
            .map(
              (s) =>
                `<md-filter-chip class="theme-style-chip" label="${s.label}" data-theme-style="${s.id}" ${config.theme.style === s.id ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>

        <div class="space-between">
          <div>
            <div class="type-body-medium">Синхронизация с акцентом Windows</div>
            <div class="type-body-small muted">Автоматически считывать цвет из реестра Windows DWM</div>
          </div>
          <md-switch icons id="sw-win-accent" ${config.theme.useWindowsAccent ? "selected" : ""}></md-switch>
        </div>

        ${
          config.theme.style !== "monochrome"
            ? `
          <div class="row" style="flex-wrap: wrap; gap: 10px;">
            <span class="type-body-small muted">Seed-цвет палитры:</span>
            ${SEED_PRESETS.map(
              (hex) => `
                <button class="seed-dot" data-seed="${hex}"
                  style="width: 30px; height: 30px; border-radius: 999px; border: 2px solid ${config.theme.seedColorHex.toUpperCase() === hex ? "var(--md-sys-color-on-surface)" : "transparent"}; background: ${hex}; cursor: pointer;">
                </button>
              `,
            ).join("")}
            <input type="color" id="input-seed-color" value="${escapeHtml(config.theme.seedColorHex)}"
                   style="width: 36px; height: 30px; border: none; background: transparent; cursor: pointer;" />
          </div>
        `
            : `<div class="type-body-small muted">В монохромном режиме используется строгая графитовая/бело-серая палитра без цветных акцентов.</div>`
        }
      </div></section>

      <!-- Bundled Core & Geo-dat -->
      <section class="settings-section" data-settings-section="system"><div class="m3-card col">
        <div class="space-between">
          <div>
            <div class="type-title-medium">Ядро Xray-core и базы маршрутизации</div>
            <div class="type-body-small muted mono">
              Xray-core: ${assets.xrayInstalled ? `v${assets.xrayVersion ?? "bundled"}` : "не найден"} •
              tun2socks: ${assets.tun2socksInstalled ? "OK" : "нет"} •
              wintun.dll: ${assets.wintunInstalled ? "OK" : "нет"} •
              geo .dat: ${assets.geoDatInstalled ? "OK" : "нет"}
            </div>
          </div>
          <md-filled-tonal-button id="btn-update-core">Обновить гео-базы (.dat)</md-filled-tonal-button>
        </div>
      </div></section>

      <!-- Behavior & Autostart -->
      <section class="settings-section" data-settings-section="subscription"><div class="m3-card col">
        <div class="type-title-medium">Подписки и поведение</div>

        <div class="col" style="gap: 10px;">
          <div class="type-body-medium">User-Agent для загрузки подписок</div>
          <div class="row" style="flex-wrap: wrap;">
            ${[
              { label: "INCY", ua: "INCY/4.0.3" },
              { label: "Happ", ua: "Happ/2.4.1" },
              { label: "Karing", ua: "Karing/1.0.34" },
              { label: "v2rayNG", ua: "v2rayNG/1.9.16" },
              { label: "HiddifyNext", ua: "HiddifyNext/2.5.7" },
              { label: "FlClash", ua: "FlClash/0.8.80" },
              { label: "ClashMeta", ua: "ClashMetaForAndroid/2.11.5" },
              { label: "v2rayN", ua: "v2rayN/7.10.5" },
            ]
              .map(
                (item) =>
                  `<md-filter-chip class="ua-chip" label="${item.label}" data-ua="${item.ua}" ${config.subscriptionUserAgent === item.ua ? "selected" : ""}></md-filter-chip>`,
              )
              .join("")}
          </div>
          <div class="row">
            <md-outlined-text-field id="input-custom-ua" label="Кастомный User-Agent" value="${escapeHtml(config.subscriptionUserAgent)}" style="flex: 1;"></md-outlined-text-field>
            <md-filled-tonal-button id="btn-save-ua">Сохранить</md-filled-tonal-button>
          </div>
        </div>

        <div class="col" style="gap: 10px;">
          <div class="type-body-medium">Идентификатор устройства (X-HWID)</div>
          <div class="row" style="flex-wrap: wrap;">
            <md-outlined-text-field id="input-custom-hwid" label="Кастомный X-HWID (пусто = системный MachineGuid)" value="${escapeHtml(config.customHwid)}" style="flex: 1; min-width: 240px;"></md-outlined-text-field>
            <md-filled-tonal-button id="btn-save-hwid">Сохранить</md-filled-tonal-button>
            <md-outlined-button id="btn-copy-sys-hwid">Скопировать системный HWID</md-outlined-button>
          </div>
        </div>

        <div class="col" style="gap: 8px;">
          <div class="type-body-medium">Автообновление подписок</div>
          <div class="row" style="flex-wrap: wrap;">
            ${[
              { label: "Выкл", hours: 0 },
              { label: "6 ч", hours: 6 },
              { label: "12 ч", hours: 12 },
              { label: "24 ч", hours: 24 },
            ]
              .map(
                (item) =>
                  `<md-filter-chip class="autoupdate-chip" label="${item.label}" data-hours="${item.hours}" ${config.autoUpdateSubHours === item.hours ? "selected" : ""}></md-filter-chip>`,
              )
              .join("")}
          </div>
        </div>

      </div></section>

      <section class="settings-section" data-settings-section="behavior"><div class="m3-card col">
        <div class="type-title-medium">Запуск и автоматизация</div>
        <div class="space-between">
          <div>
            <div class="type-body-medium">Запускать вместе с Windows</div>
            <div class="type-body-small muted">Регистрация автозапуска в системе</div>
          </div>
          <md-switch icons id="sw-autostart" ${config.autoStart ? "selected" : ""}></md-switch>
        </div>

        <div class="space-between">
          <div>
            <div class="type-body-medium">Запускать свёрнутым в трей</div>
            <div class="type-body-small muted">Скрывать главное окно при старте</div>
          </div>
          <md-switch icons id="sw-start-min" ${config.startMinimized ? "selected" : ""}></md-switch>
        </div>

        <div class="space-between">
          <div>
            <div class="type-body-medium">Закрывать в трей</div>
            <div class="type-body-small muted">При закрытии окна VPN продолжит работать. Если выключить, Pixelflow отключит VPN и завершит работу.</div>
          </div>
          <md-switch icons id="sw-close-to-tray" aria-label="Закрывать в трей" ${config.closeToTray ? "selected" : ""}></md-switch>
        </div>

        <div class="space-between">
          <div>
            <div class="type-body-medium">Автоподключение при запуске</div>
            <div class="type-body-small muted">Подключаться к последнему активному серверу</div>
          </div>
          <md-switch icons id="sw-autoconnect" ${config.autoConnectOnStart ? "selected" : ""}></md-switch>
        </div>
      </div></section>
        </div>
      </div>
    </div>
  `;

  container.querySelectorAll<HTMLButtonElement>(".settings-nav-button").forEach((button) => {
    button.addEventListener("click", () => {
      selectedSettingsCategory = button.dataset.settingsCategory ?? "appearance";
      container.querySelectorAll<HTMLButtonElement>(".settings-nav-button").forEach((item) => {
        item.classList.toggle("selected", item === button);
        if (item === button) item.setAttribute("aria-current", "page");
        else item.removeAttribute("aria-current");
      });
      container.querySelectorAll<HTMLElement>(".settings-section").forEach((section) => {
        section.hidden = section.dataset.settingsSection !== selectedSettingsCategory;
      });
    });
  });
  container.querySelectorAll<HTMLElement>(".settings-section").forEach((section) => {
    section.hidden = section.dataset.settingsSection !== selectedSettingsCategory;
  });

  // Theme mode
  container.querySelectorAll<HTMLElement>(".theme-mode-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const mode = chip.dataset.themeMode as ThemeMode | undefined;
      if (!mode) return;
      appStore.state.config = {
        ...appStore.state.config,
        theme: { ...appStore.state.config.theme, mode },
      };
      await syncAndSaveTheme();
    });
  });

  // Theme style (TonalSpot vs Monochrome)
  container.querySelectorAll<HTMLElement>(".theme-style-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const style = chip.dataset.themeStyle as ThemeStyle | undefined;
      if (!style) return;
      appStore.state.config = {
        ...appStore.state.config,
        theme: { ...appStore.state.config.theme, style },
      };
      await syncAndSaveTheme();
    });
  });

  // Windows accent toggle
  container.querySelector("#sw-win-accent")?.addEventListener("change", async () => {
    const next = !appStore.state.config.theme.useWindowsAccent;
    appStore.state.config = {
      ...appStore.state.config,
      theme: { ...appStore.state.config.theme, useWindowsAccent: next },
    };
    await syncAndSaveTheme();
  });

  // Seed preset dots
  container.querySelectorAll<HTMLElement>(".seed-dot").forEach((dot) => {
    dot.addEventListener("click", async () => {
      const hex = dot.dataset.seed;
      if (!hex) return;
      appStore.state.config = {
        ...appStore.state.config,
        theme: { ...appStore.state.config.theme, useWindowsAccent: false, seedColorHex: hex },
      };
      await syncAndSaveTheme();
    });
  });

  container.querySelector<HTMLInputElement>("#input-seed-color")?.addEventListener("change", async (e) => {
    const hex = (e.target as HTMLInputElement).value;
    appStore.state.config = {
      ...appStore.state.config,
      theme: { ...appStore.state.config.theme, useWindowsAccent: false, seedColorHex: hex },
    };
    await syncAndSaveTheme();
  });

  // Optional geo-dat update
  container.querySelector("#btn-update-core")?.addEventListener("click", async () => {
    try {
      showSnackBar("Обновление geoip.dat и geosite.dat...");
      await api.downloadCoreAssets(true);
      appStore.state.downloadProgress = null;
      appStore.state.assets = await api.checkCoreAssets();
      showSnackBar("Гео-базы успешно обновлены");
      appStore.notify();
    } catch (e) {
      appStore.state.downloadProgress = null;
      showSnackBar(`Ошибка обновления: ${String(e)}`);
      appStore.notify();
    }
  });

  // User-Agent chips & custom input
  container.querySelectorAll<HTMLElement>(".ua-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const ua = chip.dataset.ua;
      if (!ua) return;
      appStore.state.config = { ...appStore.state.config, subscriptionUserAgent: ua };
      await api.saveConfig(appStore.state.config);
      showSnackBar(`User-Agent изменён на ${ua}`);
      appStore.notify();
    });
  });

  container.querySelector("#btn-save-ua")?.addEventListener("click", async () => {
    const ua =
      container.querySelector<HTMLInputElement>("#input-custom-ua")?.value.trim() ||
      "INCY/4.0.3";
    appStore.state.config = { ...appStore.state.config, subscriptionUserAgent: ua };
    await api.saveConfig(appStore.state.config);
    showSnackBar(`User-Agent сохранён: ${ua}`);
    appStore.notify();
  });

  // Custom HWID & Copy System HWID
  container.querySelector("#btn-save-hwid")?.addEventListener("click", async () => {
    const hwid = container.querySelector<HTMLInputElement>("#input-custom-hwid")?.value.trim() ?? "";
    appStore.state.config = { ...appStore.state.config, customHwid: hwid };
    await api.saveConfig(appStore.state.config);
    showSnackBar(hwid ? "Кастомный X-HWID сохранён" : "Используется системный X-HWID");
    appStore.notify();
  });

  container.querySelector("#btn-copy-sys-hwid")?.addEventListener("click", async () => {
    try {
      const sysHwid = await api.getSystemHwid();
      await writeText(sysHwid);
      showSnackBar(`Системный HWID скопирован: ${sysHwid}`);
    } catch (e) {
      showSnackBar(String(e));
    }
  });

  // Auto-update subscriptions interval
  container.querySelectorAll<HTMLElement>(".autoupdate-chip").forEach((chip) => {
    chip.addEventListener("click", async () => {
      const hours = Number(chip.dataset.hours ?? 0);
      appStore.state.config = { ...appStore.state.config, autoUpdateSubHours: hours };
      await api.saveConfig(appStore.state.config);
      showSnackBar(hours === 0 ? "Автообновление подписок выключено" : `Автообновление: каждые ${hours} ч`);
      appStore.notify();
    });
  });

  // Autostart
  container.querySelector("#sw-autostart")?.addEventListener("change", async () => {
    const next = !appStore.state.config.autoStart;
    try {
      if (next) await enable();
      else await disable();
      appStore.state.config = { ...appStore.state.config, autoStart: next };
      await api.saveConfig(appStore.state.config);
      appStore.notify();
    } catch (e) {
      showSnackBar(`Ошибка автозапуска: ${String(e)}`);
    }
  });

  container.querySelector("#sw-start-min")?.addEventListener("change", async () => {
    appStore.state.config = {
      ...appStore.state.config,
      startMinimized: !appStore.state.config.startMinimized,
    };
    await api.saveConfig(appStore.state.config);
    appStore.notify();
  });

  container.querySelector("#sw-close-to-tray")?.addEventListener("change", async () => {
    appStore.state.config = {
      ...appStore.state.config,
      closeToTray: !appStore.state.config.closeToTray,
    };
    await api.saveConfig(appStore.state.config);
    appStore.notify();
  });

  container.querySelector("#sw-autoconnect")?.addEventListener("change", async () => {
    appStore.state.config = {
      ...appStore.state.config,
      autoConnectOnStart: !appStore.state.config.autoConnectOnStart,
    };
    await api.saveConfig(appStore.state.config);
    appStore.notify();
  });
}

async function syncAndSaveTheme(): Promise<void> {
  const theme = appStore.state.config.theme;
  let seed = theme.seedColorHex;
  if (theme.useWindowsAccent) {
    seed = await api.getWindowsAccentColor();
  }
  applyM3Theme(seed, theme.mode, theme.style);
  await api.saveConfig(appStore.state.config);
  appStore.notify();
}
