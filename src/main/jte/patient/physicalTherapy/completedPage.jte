@import edu.jefferson.spine.web.presenter.PhysicalTherapyCompletedPageView
@import edu.jefferson.spine.web.presenter.PhysicalTherapySessionCardView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PhysicalTherapyCompletedPageView completedPage = null
@param int requestedPage = 1
@param boolean loadError = false

@if(loadError || completedPage == null)
    <div data-pt-completed-pager class="flex flex-col gap-2">
        <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pt-completed-error>
            <div class="flex items-start gap-2.5">
                <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
                <div class="flex flex-col gap-1">
                    <h3 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.heading")}</h3>
                    <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.body")}</p>
                </div>
            </div>
            <button
                type="button"
                hx-get="/patient/physical-therapy/sessions?completed=true&page=${requestedPage}"
                hx-target="closest [data-pt-completed-pager]"
                hx-swap="outerHTML"
                hx-disabled-elt="this"
                class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
            >
                @template.components.buttonSpinner()
                <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
                <span>${page.i18n().lookup("patient.pt.error.retry")}</span>
            </button>
        </section>
    </div>
@else
    @for(PhysicalTherapySessionCardView session : completedPage.sessions())
        @template.patient.physicalTherapy.sessionCard(page = page, session = session)
    @endfor

    @if(completedPage.hasMore())
        <div data-pt-completed-pager>
            <button
                type="button"
                data-pt-show-more
                hx-get="/patient/physical-therapy/sessions?completed=true&page=${completedPage.nextPage()}"
                hx-target="closest [data-pt-completed-pager]"
                hx-swap="outerHTML"
                hx-disabled-elt="this"
                class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-md tabular-nums hover:bg-light-surface-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
            >
                @template.components.buttonSpinner()
                <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">expand_more</span>
                <span>${page.i18n().lookup("patient.pt.completed.show_more")} (${completedPage.remainingCount()} ${page.i18n().lookup("patient.pt.completed.remaining")})</span>
            </button>
        </div>
    @endif
@endif
