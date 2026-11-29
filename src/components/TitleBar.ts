import { getCurrentWindow } from "@tauri-apps/api/window";

export function renderTitleBar(container: HTMLElement, isElevated: boolean): void {
  const win = getCurrentWindow();

  container.innerHTML = `
    <header class="m3-titlebar" data-tauri-drag-region>
      <div class="m3-titlebar-left" data-tauri-drag-region>
        <span class="m3-icon filled" style="font-size: 20px; color: var(--md-sys-color-primary);">shield</span>
        <span class="type-title-medium" style="font-size: 14px; font-weight: 600;">Pixelflow</span>
        ${isElevated ? `<span class="m3-titlebar-badge">UAC Admin</span>` : ""}
      </div>
      <div class="m3-titlebar-controls">
        <button class="m3-win-btn" id="win-min" title="Свернуть">
          <md-ripple></md-ripple>
          <span class="m3-icon" style="font-size: 18px;">remove</span>
        </button>
        <button class="m3-win-btn" id="win-max" title="Развернуть">
          <md-ripple></md-ripple>
          <span class="m3-icon" style="font-size: 16px;">crop_square</span>
        </button>
        <button class="m3-win-btn close" id="win-close" title="Свернуть в трей">
          <md-ripple></md-ripple>
          <span class="m3-icon" style="font-size: 18px;">close</span>
        </button>
      </div>
    </header>
  `;

  container.querySelector("#win-min")?.addEventListener("click", () => {
    void win.minimize();
  });
  container.querySelector("#win-max")?.addEventListener("click", () => {
    void win.toggleMaximize();
  });
  container.querySelector("#win-close")?.addEventListener("click", () => {
    void win.close();
  });
}
