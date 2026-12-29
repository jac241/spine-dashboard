@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String messageKey = null

@if(messageKey != null && !messageKey.isBlank())
    <div id="toast-region" hx-swap-oob="innerHTML">
        <div
            role="status"
            data-toast
            class="toast-enter pointer-events-auto flex items-center justify-between gap-2.5 px-3.5 py-2.5 rounded-md bg-light-inverse-surface text-light-inverse-on-surface shadow-lg border border-light-tertiary font-label text-label-md"
        >
            <span class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-title-md text-dark-success shrink-0" aria-hidden="true">check_circle</span>
                <span>${page.i18n().lookup(messageKey)}</span>
            </span>
            <button
                type="button"
                data-toast-dismiss
                aria-label="${page.i18n().lookup("app.toast.dismiss")}"
                class="w-6 h-6 rounded hover:bg-light-tertiary flex items-center justify-center text-light-inverse-primary shrink-0 transition-colors duration-state-change"
            >
                <span class="material-symbols-outlined text-body-md" aria-hidden="true">close</span>
            </button>
        </div>
    </div>
@endif
