@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName

@template.layout.patient(
    title = page.i18n().lookup("patient.pt.title"),
    page = page,
    demoPhaseSwitcherEnabled = false,
    contextualHeader = true,
    backUrl = "/patient",
    headerSubtitle = displayName,
    extraScript = "/js/pt-logging.js",
    content = @`
        <div
            id="pt-sessions"
            hx-get="/patient/physical-therapy/sessions"
            hx-trigger="load"
            hx-swap="innerHTML"
            aria-live="polite"
            class="flex flex-col gap-4"
        >
            <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 animate-pulse" aria-hidden="true" data-pt-skeleton>
                <div class="h-4 w-1/3 rounded bg-light-surface-container"></div>
                <div class="h-6 w-2/3 rounded bg-light-surface-container-high"></div>
                <div class="h-4 w-5/6 rounded bg-light-surface-container"></div>
                <div class="h-9 w-full rounded bg-light-surface-container"></div>
            </div>
            <p class="sr-only">${page.i18n().lookup("patient.pt.loading")}</p>

            <noscript>
                <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2">
                    <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.noscript")}</p>
                    <a href="/patient" class="inline-flex items-center justify-center px-4 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md">
                        ${page.i18n().lookup("patient.pt.back.label")}
                    </a>
                </div>
            </noscript>
        </div>
    `
)
