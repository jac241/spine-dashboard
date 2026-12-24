@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String errorKey = null
@param boolean loggedOut = false

@template.layout.main(
    title = page.i18n().lookup("login.title"),
    page = page,
    content = @`
        <section class="max-w-md mx-auto mt-10 bg-light-surface border border-light-outline-variant rounded-md p-6 flex flex-col gap-5">
            <div class="flex flex-col gap-1">
                <h1 class="font-headline text-headline-lg text-light-primary">${page.i18n().lookup("login.heading")}</h1>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("login.subheading")}</p>
            </div>

            @if(errorKey != null)
                <div role="alert" class="rounded border border-light-error/30 bg-light-error-container px-4 py-3 text-body-md text-light-on-error-container">
                    ${page.i18n().lookup(errorKey)}
                </div>
            @endif

            @if(loggedOut)
                <div role="status" class="rounded border border-light-success/30 bg-light-success-container px-4 py-3 text-body-md text-light-on-success-container">
                    ${page.i18n().lookup("login.loggedOut")}
                </div>
            @endif

            <a href="/oauth2/authorization/epic-patient"
               class="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change">
                <span class="material-symbols-outlined text-title-md" aria-hidden="true">verified_user</span>
                <span>${page.i18n().lookup("login.epic.cta")}</span>
            </a>

            @if(page.devProfileActive())
                <div class="pt-4 border-t border-light-outline-variant flex flex-col gap-2">
                    <a href="/dev/login"
                       class="w-full inline-flex items-center justify-center gap-2 px-4 py-2 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-md hover:bg-light-surface-container transition-colors duration-state-change">
                        <span class="material-symbols-outlined text-title-md" aria-hidden="true">engineering</span>
                        <span>${page.i18n().lookup("login.dev.link")}</span>
                    </a>
                </div>
            @endif
        </section>
    `
)
