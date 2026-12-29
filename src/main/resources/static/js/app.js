// Global HTMX integration kept in an external script to satisfy strict script-src 'self' CSP.
document.addEventListener("htmx:configRequest", (event) => {
  const token = document.querySelector('meta[name="_csrf"]')?.getAttribute("content");
  const header = document.querySelector('meta[name="_csrf_header"]')?.getAttribute("content");
  if (token && header) {
    event.detail.headers[header] = token;
  }
});

document.addEventListener("htmx:beforeSwap", (event) => {
  const status = event.detail.xhr.status;
  if (status === 403 || status === 422) {
    event.detail.shouldSwap = true;
    event.detail.isError = false;
  }
});

// Show spinner and disable submitter on standard non-HTMX form POSTs (e.g., Sign Out, Demo Login).
document.addEventListener("submit", (event) => {
  if (event.defaultPrevented) {
    return;
  }
  const form = event.target;
  if (!(form instanceof HTMLFormElement)) {
    return;
  }
  if (
    form.hasAttribute("hx-get") ||
    form.hasAttribute("hx-post") ||
    form.hasAttribute("hx-put") ||
    form.hasAttribute("hx-patch") ||
    form.hasAttribute("hx-delete")
  ) {
    return;
  }
  const submitter =
    event.submitter instanceof HTMLButtonElement
      ? event.submitter
      : form.querySelector('button[type="submit"]');
  if (submitter) {
    submitter.classList.add("is-submitting");
    submitter.disabled = true;
  }
});

// Reset native-form submitting state when restored from browser bfcache.
window.addEventListener("pageshow", () => {
  for (const btn of document.querySelectorAll("button.is-submitting")) {
    btn.classList.remove("is-submitting");
    btn.disabled = false;
  }
});

// Transient toast lifecycle kept external for strict script-src 'self' CSP.
const TOAST_AUTO_DISMISS_MS = 4000;
const TOAST_RESUME_DISMISS_MS = 2000;
const TOAST_EXIT_MS = 150;
const toastTimers = new WeakMap();
const initializedToasts = new WeakSet();

function clearToastTimer(toast) {
  const timerId = toastTimers.get(toast);
  if (timerId !== undefined) {
    window.clearTimeout(timerId);
    toastTimers.delete(toast);
  }
}

function dismissToast(toast) {
  if (!toast.isConnected || toast.classList.contains("toast-leaving")) {
    return;
  }
  clearToastTimer(toast);
  const reducedMotion =
    window.matchMedia &&
    window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (reducedMotion) {
    toast.remove();
    return;
  }
  toast.classList.add("toast-leaving");
  window.setTimeout(() => {
    toast.remove();
  }, TOAST_EXIT_MS);
}

function scheduleToastDismiss(toast, delayMs) {
  clearToastTimer(toast);
  const timerId = window.setTimeout(() => dismissToast(toast), delayMs);
  toastTimers.set(toast, timerId);
}

function initToasts(root) {
  const scope = root instanceof Element || root instanceof Document ? root : document;
  for (const toast of scope.querySelectorAll("[data-toast]")) {
    if (initializedToasts.has(toast)) {
      continue;
    }
    initializedToasts.add(toast);
    scheduleToastDismiss(toast, TOAST_AUTO_DISMISS_MS);
    toast.addEventListener("pointerenter", () => clearToastTimer(toast));
    toast.addEventListener("focusin", () => clearToastTimer(toast));
    toast.addEventListener("pointerleave", () => {
      if (!toast.contains(document.activeElement)) {
        scheduleToastDismiss(toast, TOAST_RESUME_DISMISS_MS);
      }
    });
    toast.addEventListener("focusout", (event) => {
      if (
        !(event.relatedTarget instanceof Node) ||
        !toast.contains(event.relatedTarget)
      ) {
        scheduleToastDismiss(toast, TOAST_RESUME_DISMISS_MS);
      }
    });
  }
}

document.addEventListener("click", (event) => {
  const target = event.target;
  if (!(target instanceof Element)) {
    return;
  }
  const dismissButton = target.closest("[data-toast-dismiss]");
  if (dismissButton) {
    const toast = dismissButton.closest("[data-toast]");
    if (toast) {
      dismissToast(toast);
    }
  }
});

document.addEventListener("htmx:oobAfterSwap", (event) => {
  initToasts(event.detail?.target || document);
});

document.addEventListener("htmx:afterSettle", () => {
  initToasts(document);
});

if (document.readyState === "loading") {
  document.addEventListener("DOMContentLoaded", () => initToasts(document));
} else {
  initToasts(document);
}
