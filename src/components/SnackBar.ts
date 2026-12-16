let snackEl: HTMLDivElement | null = null;
let hideTimer: number | undefined;

function getSnackElement(): HTMLDivElement {
  if (!snackEl) {
    snackEl = document.createElement("div");
    snackEl.className = "m3-snackbar";
    document.body.appendChild(snackEl);
  }
  return snackEl;
}

export function showSnackBar(message: string, durationMs = 3200): void {
  const element = getSnackElement();
  element.replaceChildren(document.createTextNode(message));
  element.classList.add("visible");

  if (hideTimer !== undefined) {
    window.clearTimeout(hideTimer);
  }
  hideTimer = window.setTimeout(() => {
    snackEl?.classList.remove("visible");
  }, durationMs);
}

export function showSnackBarAction(
  message: string,
  actionLabel: string,
  onAction: () => void,
  durationMs = 15000,
): void {
  const element = getSnackElement();
  const action = document.createElement("button");
  action.className = "m3-snackbar-action";
  action.type = "button";
  action.textContent = actionLabel;
  action.addEventListener("click", () => {
    element.classList.remove("visible");
    onAction();
  });
  element.replaceChildren(document.createTextNode(message), action);
  element.classList.add("visible");

  if (hideTimer !== undefined) {
    window.clearTimeout(hideTimer);
  }
  hideTimer = window.setTimeout(() => {
    snackEl?.classList.remove("visible");
  }, durationMs);
}
