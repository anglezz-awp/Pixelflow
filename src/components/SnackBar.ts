let snackEl: HTMLDivElement | null = null;
let hideTimer: number | undefined;

export function showSnackBar(message: string, durationMs = 3200): void {
  if (!snackEl) {
    snackEl = document.createElement("div");
    snackEl.className = "m3-snackbar";
    document.body.appendChild(snackEl);
  }
  snackEl.textContent = message;
  snackEl.classList.add("visible");

  if (hideTimer !== undefined) {
    window.clearTimeout(hideTimer);
  }
  hideTimer = window.setTimeout(() => {
    snackEl?.classList.remove("visible");
  }, durationMs);
}
