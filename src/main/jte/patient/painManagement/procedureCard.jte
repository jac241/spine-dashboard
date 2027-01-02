@import edu.jefferson.spine.painmanagement.PainReliefLevel
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PainProcedureCardView

@param PageContext page
@param PainProcedureCardView procedure

@if(procedure.manualSource())
    <article
        id="${procedure.domId()}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2.5"
        data-pain-procedure-card
        data-pain-source="MANUAL"
    >
        <header class="flex items-start justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                <h3 class="font-headline text-title-md text-light-primary">${procedure.title()}</h3>
                @if(procedure.performedDateFormatted() != null)
                    <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant" data-pain-procedure-date>${procedure.performedDateFormatted()}</p>
                @endif
            </div>
            <span class="px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0" data-pain-procedure-source>${page.i18n().lookup("patient.pain.procedures.source.manual")}</span>
        </header>

        @if(procedure.anatomySummary() != null)
            <p class="font-label text-label-sm text-light-on-surface-variant" data-pain-procedure-anatomy>${procedure.anatomySummary()}</p>
        @endif

        @if(procedure.reliefLabel() != null)
            <div class="flex flex-wrap items-center gap-1.5">
                !{String reliefClasses = procedure.reliefLevel() == PainReliefLevel.SIGNIFICANT ? "bg-light-success-container text-light-on-success-container" : (procedure.reliefLevel() == PainReliefLevel.PARTIAL ? "bg-light-tertiary-container text-light-on-tertiary-container" : (procedure.reliefLevel() == PainReliefLevel.MINIMAL ? "bg-light-warning-container text-light-on-warning-container" : "bg-light-surface-container text-light-on-surface-variant"));}
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full ${reliefClasses} font-label text-label-sm" data-pain-procedure-relief>${procedure.reliefLabel()}</span>
                @if(procedure.reliefDurationLabel() != null)
                    <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm" data-pain-procedure-duration>${procedure.reliefDurationLabel()}</span>
                @endif
            </div>
        @endif

        @if(procedure.performerName() != null || procedure.locationName() != null)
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
            </div>
        @endif

        @if(procedure.editUrl() != null && procedure.deleteUrl() != null)
            <footer class="pt-2 border-t border-light-outline-variant flex items-center justify-between gap-2">
                <button
                    type="button"
                    hx-get="${procedure.editUrl()}"
                    hx-target="#${procedure.domId()}"
                    hx-swap="outerHTML"
                    hx-disabled-elt="this"
                    data-pain-edit-trigger
                    class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container disabled:opacity-60 disabled:cursor-not-allowed"
                >
                    @template.components.buttonSpinner()
                    <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">edit</span>
                    <span>${page.i18n().lookup("patient.pain.action.edit")}</span>
                </button>

                <div data-pain-delete-container class="flex items-center gap-1.5">
                    <button
                        type="button"
                        data-pain-delete-trigger
                        class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-error/40 bg-light-surface text-light-error font-label text-label-sm hover:bg-light-error-container/30"
                    >
                        <span class="material-symbols-outlined text-body-md" aria-hidden="true">delete</span>
                        <span>${page.i18n().lookup("patient.pain.action.delete")}</span>
                    </button>
                    <div data-pain-delete-confirm-group class="hidden flex items-center gap-1.5">
                        <button
                            type="button"
                            hx-delete="${procedure.deleteUrl()}"
                            hx-target="#pain-procedures"
                            hx-swap="innerHTML"
                            hx-disabled-elt="this"
                            data-pain-delete-confirm
                            class="inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded bg-light-error text-light-on-error font-label text-label-sm disabled:opacity-60 disabled:cursor-not-allowed"
                        >
                            @template.components.buttonSpinner()
                            <span>${page.i18n().lookup("patient.pain.action.confirm_delete")}</span>
                        </button>
                        <button
                            type="button"
                            data-pain-delete-cancel
                            class="px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm"
                        >
                            ${page.i18n().lookup("patient.pain.form.cancel")}
                        </button>
                    </div>
                </div>
            </footer>
        @endif
    </article>
@else
    <article
        id="${procedure.domId()}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2"
        data-pain-procedure-card
        data-pain-source="EPIC"
    >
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
@endif
