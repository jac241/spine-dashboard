@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param boolean mockPatientEnabled = false

@template.layout.main(
    title = page.i18n().lookup("dev.login.title"),
    page = page,
    content = @`
        <section class="max-w-md mx-auto mt-10 bg-light-surface border border-light-outline-variant rounded-md p-6 flex flex-col gap-4">
            <div class="flex flex-col gap-1">
                <h1 class="font-headline text-headline-lg text-light-primary">${page.i18n().lookup("dev.login.heading")}</h1>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("dev.login.notice")}</p>
            </div>

            <div class="flex flex-col gap-2.5">
                @if(mockPatientEnabled)
                    <form method="post" action="/dev/session">
                        @template.components.csrfHiddenInput(csrf = page.csrf())
                        <input type="hidden" name="persona" value="patient">
                        <button type="submit" class="w-full px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change">
                            ${page.i18n().lookup("dev.login.patient")}
                        </button>
                    </form>

                    <form method="post" action="/dev/session">
                        @template.components.csrfHiddenInput(csrf = page.csrf())
                        <input type="hidden" name="persona" value="patient-unscheduled">
                        <button type="submit" class="w-full px-4 py-2.5 rounded border border-light-secondary bg-light-surface text-light-secondary font-label text-label-lg hover:bg-light-tertiary-container transition-colors duration-state-change">
                            ${page.i18n().lookup("dev.login.patient.unscheduled")}
                        </button>
                    </form>
                @endif

                <form method="post" action="/dev/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="surgeon">
                    <button type="submit" class="w-full px-4 py-2.5 rounded bg-light-primary text-light-on-primary font-label text-label-lg hover:bg-light-tertiary transition-colors duration-state-change">
                        ${page.i18n().lookup("dev.login.surgeon")}
                    </button>
                </form>

                <form method="post" action="/dev/session">
                    @template.components.csrfHiddenInput(csrf = page.csrf())
                    <input type="hidden" name="persona" value="navigator">
                    <button type="submit" class="w-full px-4 py-2.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-lg hover:bg-light-surface-container transition-colors duration-state-change">
                        ${page.i18n().lookup("dev.login.navigator")}
                    </button>
                </form>
            </div>

            <a href="/login" class="font-label text-label-sm text-light-secondary hover:underline">Back to Sign In</a>
        </section>
    `
)
