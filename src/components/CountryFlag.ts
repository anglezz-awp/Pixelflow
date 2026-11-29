import { escapeHtml } from "../store/appStore";

/** Extracts ISO-3166-1 alpha-2 code from Regional Indicator emoji flags (e.g. 🇺🇸 -> "US"). */
export function extractCountryCode(text: string): string | null {
  const chars = Array.from(text);
  for (let i = 0; i < chars.length - 1; i++) {
    const c1 = chars[i].codePointAt(0) ?? 0;
    const c2 = chars[i + 1].codePointAt(0) ?? 0;
    if (c1 >= 0x1f1e6 && c1 <= 0x1f1ff && c2 >= 0x1f1e6 && c2 <= 0x1f1ff) {
      const l1 = String.fromCharCode(65 + (c1 - 0x1f1e6));
      const l2 = String.fromCharCode(65 + (c2 - 0x1f1e6));
      return `${l1}${l2}`;
    }
  }
  return null;
}

/** Strips Regional Indicator flag emojis so Windows doesn't render fallback "US"/"DE" letters. */
export function stripFlagEmoji(text: string): string {
  return text.replace(/[\u{1F1E6}-\u{1F1FF}]{2}\s*/gu, "").trim();
}

function renderFlagSvgInner(code: string): string {
  switch (code) {
    case "RU":
      return `<rect width="24" height="6" y="0" fill="#FFFFFF"/><rect width="24" height="6" y="6" fill="#0039A6"/><rect width="24" height="6" y="12" fill="#D52B1E"/>`;
    case "DE":
      return `<rect width="24" height="6" y="0" fill="#111111"/><rect width="24" height="6" y="6" fill="#DD0000"/><rect width="24" height="6" y="12" fill="#FFCE00"/>`;
    case "NL":
      return `<rect width="24" height="6" y="0" fill="#AE1C28"/><rect width="24" height="6" y="6" fill="#FFFFFF"/><rect width="24" height="6" y="12" fill="#21468B"/>`;
    case "FR":
      return `<rect width="8" height="18" x="0" fill="#002395"/><rect width="8" height="18" x="8" fill="#FFFFFF"/><rect width="8" height="18" x="16" fill="#ED2939"/>`;
    case "IT":
      return `<rect width="8" height="18" x="0" fill="#009246"/><rect width="8" height="18" x="8" fill="#FFFFFF"/><rect width="8" height="18" x="16" fill="#CE2B37"/>`;
    case "EE":
      return `<rect width="24" height="6" y="0" fill="#0072CE"/><rect width="24" height="6" y="6" fill="#111111"/><rect width="24" height="6" y="12" fill="#FFFFFF"/>`;
    case "LT":
      return `<rect width="24" height="6" y="0" fill="#FDB913"/><rect width="24" height="6" y="6" fill="#006A44"/><rect width="24" height="6" y="12" fill="#C1272D"/>`;
    case "LV":
      return `<rect width="24" height="18" fill="#9E3039"/><rect width="24" height="3.6" y="7.2" fill="#FFFFFF"/>`;
    case "AT":
      return `<rect width="24" height="6" y="0" fill="#ED2939"/><rect width="24" height="6" y="6" fill="#FFFFFF"/><rect width="24" height="6" y="12" fill="#ED2939"/>`;
    case "PL":
      return `<rect width="24" height="9" y="0" fill="#FFFFFF"/><rect width="24" height="9" y="9" fill="#DC143C"/>`;
    case "UA":
      return `<rect width="24" height="9" y="0" fill="#0057B7"/><rect width="24" height="9" y="9" fill="#FFD700"/>`;
    case "FI":
      return `<rect width="24" height="18" fill="#FFFFFF"/><rect width="4" height="18" x="7" fill="#003580"/><rect width="24" height="4" y="7" fill="#003580"/>`;
    case "SE":
      return `<rect width="24" height="18" fill="#006AA7"/><rect width="4" height="18" x="7" fill="#FECC00"/><rect width="24" height="4" y="7" fill="#FECC00"/>`;
    case "CH":
      return `<rect width="24" height="18" fill="#D52B1E"/><rect width="4" height="10" x="10" y="4" fill="#FFFFFF"/><rect width="10" height="4" x="7" y="7" fill="#FFFFFF"/>`;
    case "JP":
      return `<rect width="24" height="18" fill="#FFFFFF"/><circle cx="12" cy="9" r="4.5" fill="#BC002D"/>`;
    case "TR":
      return `<rect width="24" height="18" fill="#E30A17"/><circle cx="10" cy="9" r="4.5" fill="#FFFFFF"/><circle cx="11.5" cy="9" r="3.6" fill="#E30A17"/>`;
    case "US":
      return `<rect width="24" height="18" fill="#B22234"/><rect width="24" height="2.2" y="2.6" fill="#FFFFFF"/><rect width="24" height="2.2" y="7.6" fill="#FFFFFF"/><rect width="24" height="2.2" y="12.6" fill="#FFFFFF"/><rect width="11" height="9.8" fill="#3C3B6E"/>`;
    case "GB":
      return `<rect width="24" height="18" fill="#012169"/><path d="M0 0 L24 18 M24 0 L0 18" stroke="#FFFFFF" stroke-width="3"/><path d="M0 0 L24 18 M24 0 L0 18" stroke="#C8102E" stroke-width="1.5"/><rect width="4" height="18" x="10" fill="#FFFFFF"/><rect width="24" height="4" y="7" fill="#FFFFFF"/><rect width="2.4" height="18" x="10.8" fill="#C8102E"/><rect width="24" height="2.4" y="7.8" fill="#C8102E"/>`;
    case "SG":
      return `<rect width="24" height="9" y="0" fill="#EF3340"/><rect width="24" height="9" y="9" fill="#FFFFFF"/><circle cx="6.5" cy="4.5" r="2.6" fill="#FFFFFF"/><circle cx="7.4" cy="4.5" r="2.2" fill="#EF3340"/>`;
    case "KZ":
      return `<rect width="24" height="18" fill="#00AFCA"/><circle cx="12" cy="9" r="3.8" fill="#FEC50C"/>`;
    case "AE":
      return `<rect width="24" height="6" y="0" fill="#00732F"/><rect width="24" height="6" y="6" fill="#FFFFFF"/><rect width="24" height="6" y="12" fill="#111111"/><rect width="6.5" height="18" x="0" fill="#FF0000"/>`;
    case "CA":
      return `<rect width="6" height="18" x="0" fill="#FF0000"/><rect width="12" height="18" x="6" fill="#FFFFFF"/><rect width="6" height="18" x="18" fill="#FF0000"/><circle cx="12" cy="9" r="3" fill="#FF0000"/>`;
    case "ES":
      return `<rect width="24" height="4.5" y="0" fill="#AA151B"/><rect width="24" height="9" y="4.5" fill="#F1BF00"/><rect width="24" height="4.5" y="13.5" fill="#AA151B"/>`;
    default:
      return `<rect width="24" height="18" fill="var(--md-sys-color-secondary-container)"/><text x="12" y="12.5" text-anchor="middle" font-size="9" font-weight="600" fill="var(--md-sys-color-on-secondary-container)" font-family="Roboto, sans-serif">${escapeHtml(code)}</text>`;
  }
}

export function renderCountryFlag(code: string | null | undefined, size = 22): string {
  const norm = code?.trim().toUpperCase();
  if (!norm) {
    return `<span class="m3-icon muted" style="font-size: ${size}px;">public</span>`;
  }
  const h = Math.round((size * 18) / 24);
  const clipId = `flag_${norm}_${size}`;
  return `
    <svg width="${size}" height="${h}" viewBox="0 0 24 18" style="border-radius: 4px; flex-shrink: 0; display: inline-block; vertical-align: middle; box-shadow: inset 0 0 0 1px rgba(128,128,128,0.2);">
      <defs>
        <clipPath id="${clipId}"><rect width="24" height="18" rx="3" /></clipPath>
      </defs>
      <g clip-path="url(#${clipId})">
        ${renderFlagSvgInner(norm)}
      </g>
    </svg>
  `;
}
