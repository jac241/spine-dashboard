@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PainMedicationCardView
@import edu.jefferson.spine.web.presenter.PainMedicationsView

@param PageContext page
@param PainMedicationsView medications = null
@param boolean loadError = false

@if(loadError || medications == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pain-medications-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pain.medications.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pain.medications.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/pain-management/medications"
            hx-target="#pain-medications"
            hx-swap="innerHTML"
            hx-disabled-elt="this"
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.pain.medications.error.retry")}</span>
        </button>
    </section>
@elseif(!medications.isEmpty())
    <section class="flex flex-col gap-3" aria-labelledby="pain-medications-heading" data-pain-medications-section>
        <div class="flex items-center justify-between gap-2">
            <h2 id="pain-medications-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
                <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">medication</span>
                <span>${page.i18n().lookup("patient.pain.medications.title")}</span>
            </h2>
            @if(medications.medicationCount() > 1)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm tabular-nums shrink-0" data-pain-medications-count>
                    ${medications.medicationCount()}
                </span>
            @endif
        </div>
        @for(PainMedicationCardView medication : medications.medications())
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2" data-pain-medication-card>
                <div class="flex flex-col gap-1 min-w-0">
                    <h3 class="font-headline text-title-md text-light-primary">${medication.title()}</h3>
                    @if(medication.dosageInstruction() != null)
                        <p class="font-body text-body-md text-light-on-surface-variant" data-pain-medication-dosage>${medication.dosageInstruction()}</p>
                    @endif
                </div>
                @if(medication.authoredDateFormatted() != null || medication.requesterDisplay() != null)
                    <div class="flex flex-wrap items-center gap-x-4 gap-y-1 pt-2 border-t border-light-outline-variant">
                        @if(medication.authoredDateFormatted() != null)
                            <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant flex items-center gap-1" data-pain-medication-date>
                                <span class="material-symbols-outlined text-body-md shrink-0" aria-hidden="true">calendar_today</span>
                                <span>${medication.authoredDateFormatted()}</span>
                            </p>
                        @endif
                        @if(medication.requesterDisplay() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant flex items-center gap-1" data-pain-medication-requester>
                                <span class="material-symbols-outlined text-body-md shrink-0" aria-hidden="true">person</span>
                                <span>${medication.requesterDisplay()}</span>
                            </p>
                        @endif
                    </div>
                @endif
            </article>
        @endfor
    </section>
@else
    <section class="flex flex-col gap-3" aria-labelledby="pain-medications-heading" data-pain-medications-empty>
        <h2 id="pain-medications-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
            <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">medication</span>
            <span>${page.i18n().lookup("patient.pain.medications.title")}</span>
        </h2>
        <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5">
            <p class="font-label text-label-md text-light-primary">${page.i18n().lookup("patient.pain.medications.empty.title")}</p>
            <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.medications.empty.body")}</p>
        </article>
    </section>
@endif
