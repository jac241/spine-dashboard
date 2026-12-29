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
