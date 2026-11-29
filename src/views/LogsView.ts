import type { LogEntry } from "../api/types";
import { appStore, escapeHtml } from "../store/appStore";

let levelFilter = "ALL";
let searchQuery = "";
let autoScroll = true;

function createLogRowElement(l: LogEntry): HTMLDivElement {
  const row = document.createElement("div");
  const color =
    l.level === "ERROR"
      ? "var(--md-sys-color-error)"
      : l.level === "WARN"
        ? "var(--md-sys-color-tertiary)"
        : "var(--md-sys-color-on-surface)";
  row.style.lineHeight = "1.55";
  row.style.color = color;
  row.innerHTML = `<span class="muted">[${escapeHtml(l.timestamp)}] [${escapeHtml(l.level)}]</span> ${escapeHtml(l.message)}`;
  return row;
}

function matchesLogFilter(entry: LogEntry): boolean {
  const levelOk = levelFilter === "ALL" || entry.level.toUpperCase() === levelFilter;
  const searchOk =
    !searchQuery || entry.message.toLowerCase().includes(searchQuery.toLowerCase());
  return levelOk && searchOk;
}

export function appendLogLineDom(entry: LogEntry): void {
  const term = document.getElementById("logs-terminal");
  if (!term || !matchesLogFilter(entry)) return;

  const emptyMsg = term.querySelector("[data-empty-logs]");
  if (emptyMsg) emptyMsg.remove();

  term.appendChild(createLogRowElement(entry));
  while (term.childElementCount > 500) {
    term.firstElementChild?.remove();
  }
  if (autoScroll) {
    term.scrollTop = term.scrollHeight;
  }
}

export function renderLogsView(container: HTMLElement): void {
  const { logs } = appStore.state;
  const filtered = logs.filter(matchesLogFilter);

  container.innerHTML = `
    <div class="view-page" style="gap: 14px; height: 100%;">
      <div class="space-between" style="flex-wrap: wrap;">
        <div class="type-headline-small">Логи ядра Xray-core</div>
        <div class="row">
          <div class="row" style="gap: 8px;">
            <md-switch icons id="logs-autoscroll" ${autoScroll ? "selected" : ""}></md-switch>
            <span class="type-body-small">Автоскролл</span>
          </div>
          <md-outlined-button id="btn-clear-logs">Очистить</md-outlined-button>
        </div>
      </div>

      <div class="space-between" style="flex-wrap: wrap;">
        <div class="row" style="gap: 8px;">
          ${["ALL", "INFO", "WARN", "ERROR"]
            .map(
              (lvl) =>
                `<md-filter-chip class="log-lvl-chip" label="${lvl}" data-lvl="${lvl}" ${levelFilter === lvl ? "selected" : ""}></md-filter-chip>`,
            )
            .join("")}
        </div>
        <md-outlined-text-field id="logs-search" label="Фильтр по тексту" value="${escapeHtml(searchQuery)}" style="width: 260px;"></md-outlined-text-field>
      </div>

      <div id="logs-terminal" class="m3-card mono type-body-small" style="flex: 1; min-height: 0; overflow-y: auto; background: var(--md-sys-color-surface-container-lowest); padding: 14px; user-select: text;">
        ${
          filtered.length > 0
            ? filtered
                .map((l) => {
                  const color =
                    l.level === "ERROR"
                      ? "var(--md-sys-color-error)"
                      : l.level === "WARN"
                        ? "var(--md-sys-color-tertiary)"
                        : "var(--md-sys-color-on-surface)";
                  return `<div style="line-height: 1.55; color: ${color};"><span class="muted">[${escapeHtml(l.timestamp)}] [${escapeHtml(l.level)}]</span> ${escapeHtml(l.message)}</div>`;
                })
                .join("")
            : `<div class="muted" data-empty-logs>Логов пока нет. Подключитесь к серверу, чтобы видеть события ядра в реальном времени.</div>`
        }
      </div>
    </div>
  `;

  if (autoScroll) {
    const term = container.querySelector<HTMLElement>("#logs-terminal");
    if (term) term.scrollTop = term.scrollHeight;
  }

  container.querySelectorAll<HTMLElement>(".log-lvl-chip").forEach((chip) => {
    chip.addEventListener("click", () => {
      levelFilter = chip.dataset.lvl ?? "ALL";
      renderLogsView(container);
    });
  });

  container.querySelector<HTMLInputElement>("#logs-search")?.addEventListener("input", (e) => {
    searchQuery = (e.target as HTMLInputElement).value;
    const term = container.querySelector<HTMLElement>("#logs-terminal");
    if (!term) return;
    const nextFiltered = appStore.state.logs.filter(matchesLogFilter);
    term.innerHTML = "";
    if (nextFiltered.length === 0) {
      term.innerHTML = `<div class="muted" data-empty-logs>Нет совпадений по фильтру.</div>`;
    } else {
      for (const item of nextFiltered) {
        term.appendChild(createLogRowElement(item));
      }
    }
  });

  container.querySelector("#logs-autoscroll")?.addEventListener("change", () => {
    autoScroll = !autoScroll;
  });

  container.querySelector("#btn-clear-logs")?.addEventListener("click", () => {
    appStore.state.logs = [];
    const term = container.querySelector<HTMLElement>("#logs-terminal");
    if (term) {
      term.innerHTML = `<div class="muted" data-empty-logs>Логи очищены.</div>`;
    }
  });
}
