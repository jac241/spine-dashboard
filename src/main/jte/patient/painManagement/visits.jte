@import edu.jefferson.spine.painmanagement.PainVisitStatus
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PainManagementManualVisitForm
@import edu.jefferson.spine.web.ValidationHelper
@import edu.jefferson.spine.web.presenter.PainClinicSuggestionView
@import edu.jefferson.spine.web.presenter.PainReferralView
@import edu.jefferson.spine.web.presenter.PainVisitCardView
@import edu.jefferson.spine.web.presenter.PainVisitsView

@param PageContext page
@param PainVisitsView visits = null
@param boolean loadError = false
@param PainManagementManualVisitForm form = null
@param ValidationHelper validation = null
@param String minVisitDateIso = ""
@param String maxVisitDateIso = ""
@param boolean formExpanded = false
@param String toastMessageKey = null

@if(loadError || visits == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pain-visits-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pain.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pain.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/pain-management/visits"
            hx-target="#pain-visits"
            hx-swap="innerHTML"
            hx-disabled-elt="this"
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.pain.error.retry")}</span>
        </button>
    </section>
@else
    !{PainManagementManualVisitForm effectiveForm = form != null ? form : PainManagementManualVisitForm.blankWithDate(java.time.LocalDate.parse(visits.defaultVisitDateIso()));}
    !{ValidationHelper effectiveValidation = validation != null ? validation : ValidationHelper.empty();}
    !{String effectiveMin = !minVisitDateIso.isBlank() ? minVisitDateIso : visits.minVisitDateIso();}
    !{String effectiveMax = !maxVisitDateIso.isBlank() ? maxVisitDateIso : visits.maxVisitDateIso();}

    @if(visits.status() == PainVisitStatus.VISIT_SCHEDULED)
        <section class="flex flex-col gap-3" aria-labelledby="pain-visits-heading" data-pain-visits-section data-pain-status="${visits.status().name()}">
            <div class="flex items-center justify-between gap-2">
                <div class="flex items-center gap-2 min-w-0">
                    <h2 id="pain-visits-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2 min-w-0">
                        <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">event</span>
                        <span class="truncate">${visits.visitsHeading()}</span>
                    </h2>
                    @if(visits.upcomingCount() > 1)
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-success-container text-light-on-success-container font-label text-label-sm tabular-nums shrink-0" data-pain-visits-count>
                            ${visits.upcomingCount()}
                        </span>
                    @endif
                </div>
                <button
                    type="button"
                    data-pain-visit-toggle
                    aria-expanded="${formExpanded ? "true" : "false"}"
                    aria-controls="new-pain-visit-container"
                    class="px-3 py-1.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm hover:bg-light-secondary-container transition-colors duration-state-change shrink-0"
                >
                    ${page.i18n().lookup("patient.pain.add_outside_cta")}
                </button>
            </div>
            @for(PainVisitCardView visit : visits.upcomingVisits())
                @template.patient.painManagement.visitCard(page = page, visit = visit, past = false)
            @endfor
        </section>
    @elseif(visits.status() == PainVisitStatus.READY_TO_SCHEDULE && visits.activeReferral() != null)
        !{PainReferralView referral = visits.activeReferral();}
        <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pain-referral-card data-pain-status="${visits.status().name()}">
            <div class="flex items-center justify-between gap-2">
                <span class="inline-flex items-center gap-1.5 font-label text-label-md text-light-primary">
                    <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">assignment_turned_in</span>
                    <span>${page.i18n().lookup("patient.pain.referral.heading")}</span>
                </span>
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm shrink-0">
                    ${page.i18n().lookup("patient.pain.referral.badge")}
                </span>
            </div>

            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-1">
                @if(referral.description() != null)
                    <p class="font-label text-label-lg text-light-primary">${referral.description()}</p>
                @endif
                @if(referral.requesterDisplay() != null)
                    <p class="font-body text-body-md text-light-on-tertiary-container">Referred by ${referral.requesterDisplay()}</p>
                @endif
                @if(referral.targetDisplay() != null)
                    <p class="font-body text-body-md text-light-on-tertiary-container">Clinic / Provider: ${referral.targetDisplay()}</p>
                @endif
                @if(referral.authoredDateFormatted() != null)
                    <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant">Referral date: ${referral.authoredDateFormatted()}</p>
                @endif
            </div>

            <div class="flex flex-col gap-2">
                <a
                    href="tel:${referral.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.pain.referral.cta")} (${referral.schedulingPhone()})</span>
                </a>
                <button
                    type="button"
                    data-pain-visit-toggle
                    aria-expanded="${formExpanded ? "true" : "false"}"
                    aria-controls="new-pain-visit-container"
                    class="self-start px-3 py-1.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                >
                    ${page.i18n().lookup("patient.pain.add_outside_cta")}
                </button>
            </div>
        </article>
    @else
        <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pain-empty-card data-pain-status="${visits.status().name()}">
            <div class="flex items-center justify-between gap-2">
                <h2 class="font-headline text-title-md text-light-primary flex items-center gap-2">
                    <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">event_busy</span>
                    <span>${page.i18n().lookup("patient.pain.empty.heading")}</span>
                </h2>
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">
                    ${page.i18n().lookup("patient.pain.empty.badge")}
                </span>
            </div>

            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-1">
                <p class="font-label text-label-md text-light-primary">${page.i18n().lookup("patient.pain.empty.title")}</p>
                <p class="font-body text-body-md text-light-on-tertiary-container">${page.i18n().lookup("patient.pain.empty.body")}</p>
            </div>

            <div class="flex flex-col gap-2">
                <a
                    href="tel:${visits.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.pain.referral.cta")} (${visits.schedulingPhone()})</span>
                </a>
                <button
                    type="button"
                    data-pain-visit-toggle
                    aria-expanded="${formExpanded ? "true" : "false"}"
                    aria-controls="new-pain-visit-container"
                    class="self-start px-3 py-1.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                >
                    ${page.i18n().lookup("patient.pain.add_outside_cta")}
                </button>
            </div>
        </article>
    @endif

    <!-- Hidden suggestion store kept outside #new-pain-visit-form so 422 swaps and inline edits retain autocomplete -->
    <div id="pain-clinic-suggestions-store" class="hidden" aria-hidden="true">
        @for(PainClinicSuggestionView suggestion : visits.clinicSuggestions())
            !{String subtitle = suggestion.epicSource() && suggestion.streetAddress() != null ? suggestion.streetAddress() : (suggestion.lastSpecialistName() != null ? suggestion.lastSpecialistName() : "");}
            <button
                type="button"
                role="option"
                data-pain-clinic-option
                data-clinic="${suggestion.clinicName()}"
                data-specialist="${suggestion.lastSpecialistName() != null ? suggestion.lastSpecialistName() : ""}"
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

    <!-- Collapsible create form (collapsed by default so Procedures and Medications stay above the fold) -->
    <div id="new-pain-visit-container" class="${formExpanded ? "" : "hidden"}">
        @template.patient.painManagement.visitForm(
            page = page,
            visitId = null,
            form = effectiveForm,
            validation = effectiveValidation,
            minVisitDateIso = effectiveMin,
            maxVisitDateIso = effectiveMax
        )
    </div>

    <!-- Dedicated unpaginated Past Outside Visits list (shown only when >= 1 exists) -->
    @if(!visits.pastManualVisits().isEmpty())
        <section class="flex flex-col gap-3" aria-labelledby="pain-past-visits-heading" data-pain-past-visits-section>
            <div class="flex items-center justify-between gap-2">
                <h2 id="pain-past-visits-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
                    <span class="material-symbols-outlined text-light-on-surface-variant text-title-md" aria-hidden="true">history</span>
                    <span>${page.i18n().lookup("patient.pain.past.heading")}</span>
                </h2>
                <span class="font-label text-label-sm tabular-nums text-light-on-surface-variant">${visits.pastManualVisits().size()}</span>
            </div>
            @for(PainVisitCardView pastVisit : visits.pastManualVisits())
                @template.patient.painManagement.visitCard(page = page, visit = pastVisit, past = true)
            @endfor
        </section>
    @endif
@endif

@template.components.toastOob(page = page, messageKey = toastMessageKey)
