@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName

@template.layout.patient(
    title = page.i18n().lookup("patient.pain.title"),
    page = page,
    demoPhaseSwitcherEnabled = false,
    contextualHeader = true,
    backUrl = "/patient",
    headerSubtitle = displayName,
    content = @`
        <div
            id="pain-visits"
            hx-get="/patient/pain-management/visits"
            hx-trigger="load"
            hx-swap="innerHTML"
            aria-live="polite"
            class="flex flex-col gap-3"
        >
            <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 animate-pulse" aria-hidden="true" data-pain-visits-skeleton>
                <div class="h-4 w-1/3 rounded bg-light-surface-container"></div>
                <div class="h-5 w-2/3 rounded bg-light-surface-container-high"></div>
                <div class="h-4 w-5/6 rounded bg-light-surface-container"></div>
                <div class="h-8 w-1/2 rounded bg-light-surface-container"></div>
            </div>
            <p class="sr-only">${page.i18n().lookup("patient.pain.loading")}</p>

            <noscript>
                <div class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2">
                    <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.noscript")}</p>
                    <a href="/patient" class="inline-flex items-center justify-center px-4 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md">
                        ${page.i18n().lookup("patient.pain.back.label")}
                    </a>
                </div>
            </noscript>
        </div>

        <section class="flex flex-col gap-3" aria-label="Upcoming Pain Management Features" data-pain-coming-soon-section>
            <article class="bg-light-surface-container-low border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5 opacity-80" data-pain-coming-soon-card="procedures">
                <div class="flex items-center justify-between gap-2">
                    <div class="flex items-center gap-2 min-w-0">
                        <span class="material-symbols-outlined text-light-on-surface-variant text-title-md shrink-0" aria-hidden="true">vaccines</span>
                        <h2 class="font-headline text-title-md text-light-on-surface-variant truncate">${page.i18n().lookup("patient.pain.procedures.title")}</h2>
                    </div>
                    <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
                </div>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.body")}</p>
            </article>

            <article class="bg-light-surface-container-low border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5 opacity-80" data-pain-coming-soon-card="medications">
                <div class="flex items-center justify-between gap-2">
                    <div class="flex items-center gap-2 min-w-0">
                        <span class="material-symbols-outlined text-light-on-surface-variant text-title-md shrink-0" aria-hidden="true">medication</span>
                        <h2 class="font-headline text-title-md text-light-on-surface-variant truncate">${page.i18n().lookup("patient.pain.medications.title")}</h2>
                    </div>
                    <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
                </div>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.medications.body")}</p>
            </article>
        </section>
    `
)
