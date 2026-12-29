@import edu.jefferson.spine.web.PageContext
@import gg.jte.Content

@param String title
@param PageContext page
@param Content content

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
</head>
<body class="min-h-screen bg-light-background text-light-on-background font-body antialiased flex flex-col">
    <header class="bg-light-primary text-light-on-primary border-b border-light-tertiary">
        <div class="max-w-[1440px] mx-auto px-page-margin h-16 flex items-center justify-between gap-gutter-md">
            <div class="flex items-center gap-3">
                <div class="w-9 h-9 rounded bg-light-secondary flex items-center justify-center text-light-on-secondary" aria-hidden="true">
                    <span class="material-symbols-outlined text-title-md">medical_services</span>
                </div>
                <div class="flex flex-col">
                    <span class="font-headline text-title-md leading-tight">${page.i18n().lookup("app.name")}</span>
                    <span class="font-label text-label-sm text-light-inverse-primary">${page.i18n().lookup("app.subtitle")}</span>
                </div>
            </div>
            @if(page.currentUser() != null)
                <form method="post" action="/logout" class="flex items-center gap-3">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <span class="font-label text-label-md text-light-inverse-primary hidden sm:inline">${page.currentUser().displayName()}</span>
                    <button type="submit" class="inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded border border-light-tertiary bg-light-primary-container/15 text-light-on-primary font-label text-label-sm hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("app.logout")}</span>
                    </button>
                </form>
            @endif
        </div>
    </header>

    <div id="global-alert" class="max-w-[1440px] w-full mx-auto px-page-margin pt-4 empty:pt-0" aria-live="polite"></div>

    <main class="flex-1 max-w-[1440px] w-full mx-auto px-page-margin py-gutter-lg">
        ${content}
    </main>
    <div id="toast-region" class="fixed bottom-4 left-1/2 -translate-x-1/2 z-50 w-[calc(100%-2rem)] max-w-sm pointer-events-none flex flex-col gap-2" aria-live="polite" aria-atomic="true"></div>
</body>
</html>
