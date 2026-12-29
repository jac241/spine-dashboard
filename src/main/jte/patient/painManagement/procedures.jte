@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PainProcedureCardView
@import edu.jefferson.spine.web.presenter.PainProceduresView

@param PageContext page
@param PainProceduresView procedures = null
@param boolean loadError = false

@if(loadError || procedures == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pain-procedures-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pain.procedures.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pain.procedures.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/pain-management/procedures"
            hx-target="#pain-procedures"
            hx-swap="innerHTML"
            hx-disabled-elt="this"
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.pain.procedures.error.retry")}</span>
        </button>
    </section>
@elseif(!procedures.isEmpty())
    <section class="flex flex-col gap-3" aria-labelledby="pain-procedures-heading" data-pain-procedures-section>
        <div class="flex items-center justify-between gap-2">
            <h2 id="pain-procedures-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
                <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">vaccines</span>
                <span>${page.i18n().lookup("patient.pain.procedures.title")}</span>
            </h2>
            @if(procedures.procedureCount() > 1)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm tabular-nums shrink-0" data-pain-procedures-count>
                    ${procedures.procedureCount()}
                </span>
            @endif
        </div>
        @for(PainProcedureCardView procedure : procedures.procedures())
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2" data-pain-procedure-card>
                <header class="flex items-start justify-between gap-2">
                    <div class="flex flex-col gap-0.5 min-w-0">
                        <h3 class="font-headline text-title-md text-light-primary">${procedure.title()}</h3>
                        @if(procedure.performedDateFormatted() != null)
                            <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant" data-pain-procedure-date>${procedure.performedDateFormatted()}</p>
                        @endif
                    </div>
                    <span class="px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm shrink-0" data-pain-procedure-source>${page.i18n().lookup("patient.pain.epic_synced")}</span>
                </header>
                @if(procedure.performerName() != null || procedure.locationName() != null || procedure.bodySite() != null)
                    <div class="flex flex-col gap-1 pt-2 border-t border-light-outline-variant">
                        @if(procedure.performerName() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant flex items-center gap-1.5">
                                <span class="material-symbols-outlined text-body-md shrink-0" aria-hidden="true">person</span>
                                <span>${procedure.performerName()}</span>
                            </p>
                        @endif
                        @if(procedure.locationName() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant flex items-center gap-1.5">
                                <span class="material-symbols-outlined text-body-md shrink-0" aria-hidden="true">location_on</span>
                                <span>${procedure.locationName()}</span>
                            </p>
                        @endif
                        @if(procedure.bodySite() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant flex items-center gap-1.5">
                                <span class="material-symbols-outlined text-body-md shrink-0" aria-hidden="true">clinical_notes</span>
                                <span>${procedure.bodySite()}</span>
                            </p>
                        @endif
                    </div>
                @endif
            </article>
        @endfor
    </section>
@else
    <section class="flex flex-col gap-3" aria-labelledby="pain-procedures-heading" data-pain-procedures-empty>
        <h2 id="pain-procedures-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
            <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">vaccines</span>
            <span>${page.i18n().lookup("patient.pain.procedures.title")}</span>
        </h2>
        <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5">
            <p class="font-label text-label-md text-light-primary">${page.i18n().lookup("patient.pain.procedures.empty.title")}</p>
            <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.empty.body")}</p>
        </article>
    </section>
@endif
