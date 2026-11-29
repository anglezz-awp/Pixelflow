import type { NavTab } from "../api/types";

interface NavItem {
  id: NavTab;
  label: string;
  icon: string;
}

const NAV_ITEMS: NavItem[] = [
  { id: "home", label: "Главная", icon: "shield" },
  { id: "servers", label: "Серверы", icon: "dns" },
  { id: "routing", label: "Маршруты", icon: "alt_route" },
  { id: "logs", label: "Логи", icon: "terminal" },
  { id: "settings", label: "Настройки", icon: "settings" },
];

export function renderNavRail(
  container: HTMLElement,
  activeTab: NavTab,
  onSelect: (tab: NavTab) => void,
): void {
  container.innerHTML = `
    <nav class="m3-nav-rail" aria-label="Основная навигация">
      ${NAV_ITEMS.map((item) => {
        const active = item.id === activeTab;
        return `
          <button class="m3-nav-item ${active ? "active" : ""}" data-tab="${item.id}">
            <div class="m3-nav-pill">
              <md-ripple></md-ripple>
              <span class="m3-icon ${active ? "filled" : ""}">${item.icon}</span>
            </div>
            <span class="m3-nav-label type-label-medium">${item.label}</span>
          </button>
        `;
      }).join("")}
    </nav>
  `;

  container.querySelectorAll<HTMLButtonElement>(".m3-nav-item").forEach((btn) => {
    btn.addEventListener("click", () => {
      const tab = btn.dataset.tab as NavTab | undefined;
      if (tab) onSelect(tab);
    });
  });
}
