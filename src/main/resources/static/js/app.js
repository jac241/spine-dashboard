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
