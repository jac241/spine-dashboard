@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName

@template.layout.main(
    title = page.i18n().lookup("navigator.home.title"),
    page = page,
    content = @`
        <section class="bg-light-surface border border-light-outline-variant rounded-md p-6 flex flex-col gap-2">
            <h1 class="font-headline text-headline-lg text-light-primary">${page.i18n().lookup("navigator.home.title")}</h1>
            <p class="font-body text-body-md text-light-on-surface-variant">Signed in as <strong class="text-light-primary">${displayName}</strong></p>
        </section>
    `
)
