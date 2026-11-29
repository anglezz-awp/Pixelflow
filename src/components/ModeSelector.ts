import type { ProxyMode } from "../api/types";

export function renderModeSelector(
  container: HTMLElement,
  activeMode: ProxyMode,
  onChange: (mode: ProxyMode) => void,
): void {
  container.innerHTML = `
    <div class="m3-segmented" role="group" aria-label="Режим работы">
      <button class="m3-segment-btn ${activeMode === "systemProxy" ? "active" : ""}" data-mode="systemProxy">
        <md-ripple></md-ripple>
        ${activeMode === "systemProxy" ? `<span class="m3-icon" style="font-size: 18px;">check</span>` : ""}
        <span>Системный прокси</span>
      </button>
      <button class="m3-segment-btn ${activeMode === "tun" ? "active" : ""}" data-mode="tun">
        <md-ripple></md-ripple>
        ${activeMode === "tun" ? `<span class="m3-icon" style="font-size: 18px;">check</span>` : ""}
        <span>TUN (весь трафик)</span>
      </button>
    </div>
  `;

  container.querySelectorAll<HTMLButtonElement>(".m3-segment-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const mode = btn.dataset.mode as ProxyMode | undefined;
      if (mode && mode !== activeMode) {
        onChange(mode);
      }
    });
  });
}
