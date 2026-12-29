@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName
@param boolean demoPhaseSwitcherEnabled = false

@template.layout.patient(
    title = page.i18n().lookup("patient.home.title"),
    page = page,
    demoPhaseSwitcherEnabled = demoPhaseSwitcherEnabled,
    content = @`
        @template.patient.components.statusBanner(
            page = page,
            displayName = displayName,
            loading = true,
            oob = false
        )

        <div
            id="spine-visits"
            hx-get="/patient/spine-visits"
            hx-trigger="load"
            hx-swap="innerHTML"
            class="flex flex-col gap-3"
        >
            <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 animate-pulse" aria-hidden="true">
                <div class="h-4 w-1/3 rounded bg-light-surface-container"></div>
                <div class="h-5 w-2/3 rounded bg-light-surface-container-high"></div>
                <div class="h-4 w-5/6 rounded bg-light-surface-container"></div>
                <div class="h-8 w-1/2 rounded bg-light-surface-container"></div>
            </div>

            <noscript>
                <a href="/patient/spine-visits" class="inline-flex items-center justify-center px-4 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md">
                    ${page.i18n().lookup("patient.outpatient.noscript")}
                </a>
            </noscript>
        </div>

        <div
            id="pt-summary"
            hx-get="/patient/physical-therapy/summary"
            hx-trigger="load"
            hx-swap="innerHTML"
            class="flex flex-col gap-3"
        >
            <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 animate-pulse" aria-hidden="true">
                <div class="h-4 w-1/3 rounded bg-light-surface-container"></div>
                <div class="h-5 w-2/3 rounded bg-light-surface-container-high"></div>
                <div class="h-4 w-1/2 rounded bg-light-surface-container"></div>
            </div>

            <noscript>
                <a href="/patient/physical-therapy/sessions" class="inline-flex items-center justify-center px-4 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md">
                    ${page.i18n().lookup("patient.pt.noscript")}
                </a>
            </noscript>
        </div>

        <div
            id="pain-management-summary"
            hx-get="/patient/pain-management/summary"
            hx-trigger="load"
            hx-swap="innerHTML"
            class="flex flex-col gap-3"
        >
            <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 animate-pulse" aria-hidden="true">
                <div class="h-4 w-1/3 rounded bg-light-surface-container"></div>
                <div class="h-5 w-2/3 rounded bg-light-surface-container-high"></div>
                <div class="h-4 w-1/2 rounded bg-light-surface-container"></div>
            </div>

            <noscript>
                <a href="/patient/pain-management" class="inline-flex items-center justify-center px-4 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md">
                    ${page.i18n().lookup("patient.pain.summary.noscript")}
                </a>
            </noscript>
        </div>

        @template.patient.components.comingSoonCards(page = page)
    `
)
