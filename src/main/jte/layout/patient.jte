@import edu.jefferson.spine.web.PageContext
@import gg.jte.Content

@param String title
@param PageContext page
@param boolean demoPhaseSwitcherEnabled = false
@param boolean contextualHeader = false
@param String backUrl = "/patient"
@param String headerSubtitle = null
@param String extraScript = null
@param Content content

!{boolean isEpicSession = page.currentUser() != null && page.currentUser().isEpicAuthenticated();}
!{String syncPillLabel = isEpicSession ? page.i18n().lookup("patient.header.sync.epic") : page.i18n().lookup("patient.header.sync.mock");}

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>${title} — ${page.i18n().lookup("app.name")}</title>
    <link rel="stylesheet" href="${page.assets().url("/css/app.css")}">
    <link rel="icon" type="image/svg+xml" href="${page.assets().url("/favicon.svg")}">
    <meta name="htmx-config" content='{"includeIndicatorStyles": false, "allowEval": false}'>
    @if(page.csrf() != null)
        <meta name="_csrf" content="${page.csrf().getToken()}">
        <meta name="_csrf_header" content="${page.csrf().getHeaderName()}">
    @endif
    <script src="${page.assets().url("/js/htmx.min.js")}" defer></script>
    <script src="${page.assets().url("/js/app.js")}" defer></script>
    @if(extraScript != null && !extraScript.isBlank())
        <script src="${page.assets().url(extraScript)}" defer></script>
    @endif
</head>
<body class="min-h-screen bg-light-background text-light-on-background font-body antialiased">
    <div class="min-h-screen flex flex-col max-w-md mx-auto bg-light-background">
        <header class="bg-light-primary text-light-on-primary border-b border-light-tertiary sticky top-0 z-30">
            <div class="px-4 pt-3 pb-2.5 flex items-center justify-between gap-2">
                @if(contextualHeader)
                    <div class="flex items-center gap-2.5 min-w-0">
                        <a
                            href="${backUrl}"
                            data-back-link
                            aria-label="${page.i18n().lookup("patient.pt.back.label")}"
                            class="w-8 h-8 rounded bg-light-tertiary/70 hover:bg-light-tertiary flex items-center justify-center text-light-on-primary transition-colors duration-state-change shrink-0"
                        >
                            <span class="material-symbols-outlined text-title-md" aria-hidden="true">arrow_back</span>
                        </a>
                        <div class="flex flex-col min-w-0">
                            <h1 class="font-headline text-title-md text-light-on-primary leading-tight truncate">${title}</h1>
                            @if(headerSubtitle != null && !headerSubtitle.isBlank())
                                <span class="font-label text-label-sm text-light-inverse-primary truncate">${headerSubtitle}</span>
                            @endif
                        </div>
                    </div>
                @else
                    <div class="flex items-center gap-2.5 min-w-0">
                        <div class="w-8 h-8 rounded bg-light-secondary flex items-center justify-center text-light-on-secondary shrink-0" aria-hidden="true">
                            <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
                                <path d="M12 2v20" />
                                <rect x="8" y="4" width="8" height="3" rx="1" />
                                <rect x="7" y="10.5" width="10" height="3" rx="1" />
                                <rect x="8" y="17" width="8" height="3" rx="1" />
                            </svg>
                        </div>
                        <div class="flex flex-col min-w-0">
                            <span class="font-headline text-title-md text-light-on-primary leading-tight truncate">${page.i18n().lookup("app.name")}</span>
                            <span class="font-label text-label-sm text-light-inverse-primary truncate">${page.i18n().lookup("patient.header.subtitle")}</span>
                        </div>
                    </div>
                @endif

                <div class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-light-tertiary text-light-on-tertiary shrink-0" data-sync-pill>
                    <span class="w-2 h-2 rounded-full ${isEpicSession ? "bg-light-success-container" : "bg-light-secondary-container"}" aria-hidden="true"></span>
                    <span class="font-label text-label-sm whitespace-nowrap">${syncPillLabel}</span>
                </div>
            </div>

            @if(page.currentUser() != null)
                <div class="px-4 pb-2.5 flex items-center justify-end gap-2">
                    <form method="post" action="/logout" class="shrink-0">
                        @template.components.csrfHiddenInput(csrf = page.csrf())
                        <button type="submit" class="inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded border border-light-tertiary bg-light-primary-container/15 text-light-on-primary font-label text-label-sm hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                            @template.components.buttonSpinner()
                            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">logout</span>
                            <span>${page.i18n().lookup("app.logout")}</span>
                        </button>
                    </form>
                </div>
            @endif

            @if(demoPhaseSwitcherEnabled && !contextualHeader)
                <nav aria-label="${page.i18n().lookup("patient.header.demo.label")}" class="px-4 pb-3" data-demo-phase-switcher>
                    <p class="font-label text-label-sm text-light-inverse-primary mb-1.5">${page.i18n().lookup("patient.header.demo.label")}</p>
                    <div class="grid grid-cols-3 gap-1 p-1 rounded bg-light-tertiary/60 border border-light-tertiary">
                        <span
                            aria-current="page"
                            class="text-center py-1.5 px-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm"
                        >
                            ${page.i18n().lookup("patient.header.phase.outpatient")}
                        </span>
                        <button
                            type="button"
                            disabled
                            class="text-center py-1.5 px-1 rounded text-light-inverse-primary/70 font-label text-label-sm cursor-not-allowed flex items-center justify-center gap-1"
                        >
                            <span>${page.i18n().lookup("patient.header.phase.preop")}</span>
                            <span class="px-1 py-0.5 rounded bg-light-primary text-light-inverse-primary text-[10px] leading-none">${page.i18n().lookup("patient.header.phase.soon")}</span>
                        </button>
                        <button
                            type="button"
                            disabled
                            class="text-center py-1.5 px-1 rounded text-light-inverse-primary/70 font-label text-label-sm cursor-not-allowed flex items-center justify-center gap-1"
                        >
                            <span>${page.i18n().lookup("patient.header.phase.postop")}</span>
                            <span class="px-1 py-0.5 rounded bg-light-primary text-light-inverse-primary text-[10px] leading-none">${page.i18n().lookup("patient.header.phase.soon")}</span>
                        </button>
                    </div>
                </nav>
            @endif
        </header>

        <div id="global-alert" class="px-4 pt-3 empty:pt-0" aria-live="polite"></div>

        <main class="flex-1 px-4 py-4 flex flex-col gap-4">
            ${content}
        </main>
    </div>
    <div id="toast-region" class="fixed bottom-4 left-1/2 -translate-x-1/2 z-50 w-[calc(100%-2rem)] max-w-sm pointer-events-none flex flex-col gap-2" aria-live="polite" aria-atomic="true"></div>
</body>
</html>
