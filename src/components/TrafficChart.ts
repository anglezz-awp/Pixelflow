import { formatSpeed } from "../store/appStore";

export interface TrafficPoint {
  up: number;
  down: number;
}

export function renderTrafficChart(container: HTMLElement, history: TrafficPoint[]): void {
  const width = 600;
  const height = 110;
  const pts = history.length >= 2 ? history : [{ up: 0, down: 0 }, { up: 0, down: 0 }];
  const maxVal = Math.max(1024, ...pts.map((p) => Math.max(p.up, p.down)));

  const buildPath = (getter: (p: TrafficPoint) => number): string => {
    return pts
      .map((p, idx) => {
        const x = (idx / (pts.length - 1)) * width;
        const y = height - 8 - (getter(p) / maxVal) * (height - 20);
        return `${idx === 0 ? "M" : "L"} ${x.toFixed(1)} ${y.toFixed(1)}`;
      })
      .join(" ");
  };

  const downLine = buildPath((p) => p.down);
  const upLine = buildPath((p) => p.up);
  const downArea = `${downLine} L ${width} ${height} L 0 ${height} Z`;

  const midY = (height / 2).toFixed(1);
  const topY = 14;

  container.innerHTML = `
    <div style="position: relative; width: 100%; height: 100%; min-height: 110px; border-radius: 16px; overflow: hidden; background: var(--md-sys-color-surface-container-low);">
      <svg viewBox="0 0 ${width} ${height}" preserveAspectRatio="none"
           style="width: 100%; height: 100%; min-height: 110px; display: block;">
        <defs>
          <linearGradient id="downGrad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="var(--md-sys-color-primary)" stop-opacity="0.32" />
            <stop offset="100%" stop-color="var(--md-sys-color-primary)" stop-opacity="0.02" />
          </linearGradient>
        </defs>
        <!-- Subtle M3 Grid Lines -->
        <line x1="0" y1="${topY}" x2="${width}" y2="${topY}" stroke="var(--md-sys-color-outline-variant)" stroke-opacity="0.35" stroke-width="1" stroke-dasharray="3 4" />
        <line x1="0" y1="${midY}" x2="${width}" y2="${midY}" stroke="var(--md-sys-color-outline-variant)" stroke-opacity="0.35" stroke-width="1" stroke-dasharray="3 4" />
        <path d="${downArea}" fill="url(#downGrad)" />
        <path d="${downLine}" fill="none" stroke="var(--md-sys-color-primary)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" />
        <path d="${upLine}" fill="none" stroke="var(--md-sys-color-tertiary)" stroke-width="2" stroke-dasharray="4 3" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
      <span class="mono type-body-small muted" style="position: absolute; top: 6px; left: 10px; font-size: 11px;">
        ${formatSpeed(maxVal)}
      </span>
      <span class="mono type-body-small muted" style="position: absolute; top: 48px; left: 10px; font-size: 11px;">
        ${formatSpeed(Math.round(maxVal / 2))}
      </span>
    </div>
  `;
}
