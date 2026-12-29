@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param boolean demoFhirReady = true
@param String errorKey = null

@template.layout.main(
    title = page.i18n().lookup("demo.login.title"),
    page = page,
    content = @`
        <section class="max-w-md mx-auto mt-10 bg-light-surface border border-light-outline-variant rounded-md p-6 flex flex-col gap-4">
            <div class="flex flex-col gap-1">
                <h1 class="font-headline text-headline-lg text-light-primary">${page.i18n().lookup("demo.login.heading")}</h1>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("demo.login.notice")}</p>
            </div>

            @if(errorKey != null)
                <div role="alert" class="rounded border border-light-error/30 bg-light-error-container px-4 py-3 text-body-md text-light-on-error-container">
                    ${page.i18n().lookup(errorKey)}
                </div>
            @endif

            @if(!demoFhirReady)
                <div role="status" data-demo-fhir-waiting="true" class="rounded border border-light-outline-variant bg-light-surface-container-low px-4 py-3 text-body-md text-light-on-surface-variant">
                    ${page.i18n().lookup("demo.login.waiting")}
                </div>
            @endif

            <div class="flex flex-col gap-2.5">
                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="patient">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.patient")}</span>
                    </button>
                </form>

                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="patient-unscheduled">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded border border-light-secondary bg-light-surface text-light-secondary font-label text-label-lg hover:bg-light-tertiary-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.patient.unscheduled")}</span>
                    </button>
                </form>

                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="patient-surgery">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded border border-light-secondary bg-light-surface text-light-secondary font-label text-label-lg hover:bg-light-tertiary-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.patient.surgery")}</span>
                    </button>
                </form>

                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="patient-no-pt">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded border border-light-secondary bg-light-surface text-light-secondary font-label text-label-lg hover:bg-light-tertiary-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.patient.nopt")}</span>
                    </button>
                </form>

                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="surgeon">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded bg-light-primary text-light-on-primary font-label text-label-lg hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.surgeon")}</span>
                    </button>
                </form>

                <form method="post" action="/demo/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="navigator">
                    <button type="submit" class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-lg hover:bg-light-surface-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed">
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("demo.login.navigator")}</span>
                    </button>
                </form>
            </div>

            <a href="/login" class="font-label text-label-sm text-light-secondary hover:underline">Back to Sign In</a>
        </section>
    `
)