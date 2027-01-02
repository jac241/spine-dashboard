@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PainManagementManualProcedureForm
@import edu.jefferson.spine.web.ValidationHelper
@import edu.jefferson.spine.web.presenter.PainClinicSuggestionView
@import edu.jefferson.spine.web.presenter.PainProcedureCardView
@import edu.jefferson.spine.web.presenter.PainProceduresView

@param PageContext page
@param PainProceduresView procedures = null
@param boolean loadError = false
@param PainManagementManualProcedureForm form = null
@param ValidationHelper validation = null
@param String minProcedureDateIso = ""
@param String maxProcedureDateIso = ""
@param boolean formExpanded = false
@param String toastMessageKey = null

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
@else
    !{PainManagementManualProcedureForm effectiveForm = form != null ? form : PainManagementManualProcedureForm.blankWithDate(java.time.LocalDate.parse(procedures.defaultProcedureDateIso()));}
    !{ValidationHelper effectiveValidation = validation != null ? validation : ValidationHelper.empty();}
    !{String effectiveMin = !minProcedureDateIso.isBlank() ? minProcedureDateIso : procedures.minProcedureDateIso();}
    !{String effectiveMax = !maxProcedureDateIso.isBlank() ? maxProcedureDateIso : procedures.maxProcedureDateIso();}

    <section class="flex flex-col gap-3" aria-labelledby="pain-procedures-heading" data-pain-procedures-section="${!procedures.isEmpty() ? "true" : null}" data-pain-procedures-empty="${procedures.isEmpty() ? "true" : null}">
        <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <h2 id="pain-procedures-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2 min-w-0">
                    <span class="material-symbols-outlined ${procedures.isEmpty() ? "text-light-on-surface-variant" : "text-light-secondary"} text-title-md shrink-0" aria-hidden="true">vaccines</span>
                    <span class="truncate">${page.i18n().lookup("patient.pain.procedures.title")}</span>
                </h2>
                @if(procedures.procedureCount() > 1)
                    <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm tabular-nums shrink-0" data-pain-procedures-count>
                        ${procedures.procedureCount()}
                    </span>
                @endif
            </div>
            <button
                type="button"
                data-pain-procedure-toggle
                aria-expanded="${formExpanded ? "true" : "false"}"
                aria-controls="new-pain-procedure-container"
                class="px-3 py-1.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm hover:bg-light-secondary-container transition-colors duration-state-change shrink-0"
            >
                ${page.i18n().lookup("patient.pain.procedures.add_outside_cta")}
            </button>
        </div>

        <!-- Decoupled hidden suggestion store kept outside #new-pain-procedure-form so 422 swaps and inline edits retain autocomplete -->
        <div id="pain-procedure-clinic-suggestions-store" class="hidden" aria-hidden="true">
            @for(PainClinicSuggestionView suggestion : procedures.clinicSuggestions())
                !{String subtitle = suggestion.lastSpecialistName() != null ? suggestion.lastSpecialistName() : "";}
                <button
                    type="button"
                    role="option"
                    data-pain-clinic-option
                    data-clinic="${suggestion.clinicName()}"
                    data-specialist="${subtitle}"
                    data-subtitle="${subtitle}"
                    data-source="${suggestion.source().name()}"
                    class="w-full text-left px-3 py-2 hover:bg-light-surface-container-low flex items-start justify-between gap-2"
                >
                    <span class="min-w-0 flex flex-col">
                        <span class="font-label text-label-md text-light-primary truncate">${suggestion.clinicName()}</span>
                        @if(!subtitle.isBlank())
                            <span class="font-body text-body-md text-light-on-surface-variant truncate">${subtitle}</span>
                        @endif
                    </span>
                    @if(suggestion.epicSource())
                        <span class="px-2 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pain.form.clinic_source.epic")}</span>
                    @elseif(suggestion.recentSource())
                        <span class="px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pain.form.clinic_source.recent")}</span>
                    @else
                        <span class="px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pain.form.clinic_source.suggested")}</span>
                    @endif
                </button>
            @endfor
        </div>

        <!-- Collapsed-by-default create form -->
        <div id="new-pain-procedure-container" class="${formExpanded ? "" : "hidden"}">
            @template.patient.painManagement.procedureForm(
                page = page,
                procedureId = null,
                form = effectiveForm,
                validation = effectiveValidation,
                minProcedureDateIso = effectiveMin,
                maxProcedureDateIso = effectiveMax
            )
        </div>

        @if(!procedures.isEmpty())
            @for(PainProcedureCardView procedure : procedures.procedures())
                @template.patient.painManagement.procedureCard(page = page, procedure = procedure)
            @endfor
        @else
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-1.5">
                <p class="font-label text-label-md text-light-primary">${page.i18n().lookup("patient.pain.procedures.empty.title")}</p>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.empty.body")}</p>
            </article>
        @endif
    </section>
@endif

@template.components.toastOob(page = page, messageKey = toastMessageKey)
