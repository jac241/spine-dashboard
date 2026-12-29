@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality
@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PhysicalTherapyManualSessionForm
@import edu.jefferson.spine.web.ValidationHelper
@import edu.jefferson.spine.web.presenter.PhysicalTherapyLocationSuggestionView
@import edu.jefferson.spine.web.presenter.PhysicalTherapyReferralView
@import edu.jefferson.spine.web.presenter.PhysicalTherapySessionCardView
@import edu.jefferson.spine.web.presenter.PhysicalTherapySessionsView
@import java.util.List

@param PageContext page
@param PhysicalTherapySessionsView sessions = null
@param boolean loadError = false
@param PhysicalTherapyManualSessionForm logForm = null
@param ValidationHelper logValidation = null
@param String minVisitDateIso = ""
@param String maxVisitDateIso = ""
@param List<PhysicalTherapyModality> modalities = null
@param String toastMessageKey = null

@if(loadError || sessions == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pt-sessions-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/physical-therapy/sessions"
            hx-target="#pt-sessions"
            hx-swap="innerHTML"
            hx-disabled-elt="this"
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.pt.error.retry")}</span>
        </button>
    </section>
@else
    !{PhysicalTherapyManualSessionForm effectiveLogForm = logForm != null ? logForm : PhysicalTherapyManualSessionForm.blankWithDate(java.time.LocalDate.parse(sessions.maxVisitDateIso()));}
    !{ValidationHelper effectiveValidation = logValidation != null ? logValidation : ValidationHelper.empty();}
    !{String effectiveMin = !minVisitDateIso.isBlank() ? minVisitDateIso : sessions.minVisitDateIso();}
    !{String effectiveMax = !maxVisitDateIso.isBlank() ? maxVisitDateIso : sessions.maxVisitDateIso();}
    !{List<PhysicalTherapyModality> effectiveModalities = modalities != null ? modalities : sessions.modalities();}

    <!-- PT Overview Summary Card -->
    <section class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-overview data-pt-status="${sessions.status().name()}">
        <div class="flex items-center justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                @if(!sessions.upcomingVisits().isEmpty())
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_label")}</span>
                    <span class="font-headline text-headline-md tabular-nums text-light-primary">${sessions.upcomingVisits().getFirst().formattedDateTime()}</span>
                @elseif(sessions.status() == PhysicalTherapyStatus.REFERRAL_ACTIVE)
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_empty")}</span>
                    <div class="pt-0.5">
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm">${page.i18n().lookup("patient.pt.referral.badge")}</span>
                    </div>
                @else
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_empty")}</span>
                    <div class="pt-0.5">
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm">Not Scheduled</span>
                    </div>
                @endif
            </div>
            <div class="text-right shrink-0">
                <span class="block font-headline text-headline-md tabular-nums text-light-primary">${sessions.firstCompletedPage().totalCompletedCount()}</span>
                <span class="block font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.completed_label")}</span>
            </div>
        </div>

        @template.patient.physicalTherapy.overviewRelief(page = page, relief = sessions.latestRelief(), oob = false)

        <div class="p-2.5 rounded bg-light-tertiary-container border border-light-outline-variant flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">sync</span>
                <span class="font-body text-body-md text-light-on-tertiary-container">${page.i18n().lookup("patient.pt.summary.sync_note")}</span>
            </div>
            <button
                type="button"
                data-pt-log-cta
                class="px-3 py-1.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm hover:bg-light-secondary-container transition-colors duration-state-change shrink-0"
            >
                ${page.i18n().lookup("patient.pt.summary.log_cta")}
            </button>
        </div>

        @if(sessions.status() == PhysicalTherapyStatus.NO_RECORDS)
            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex items-start gap-2.5" data-pt-empty-records>
                <span class="material-symbols-outlined text-light-secondary text-title-md mt-0.5 shrink-0" aria-hidden="true">info</span>
                <div class="flex flex-col gap-0.5">
                    <span class="font-label text-label-md text-light-primary">${page.i18n().lookup("patient.pt.empty.heading")}</span>
                    <span class="font-body text-body-md text-light-on-tertiary-container">${page.i18n().lookup("patient.pt.empty.body")}</span>
                </div>
            </div>
        @endif
    </section>

    <!-- Active PT Referral Card (shown when zero upcoming PT visits exist and referral is active) -->
    @if(sessions.status() == PhysicalTherapyStatus.REFERRAL_ACTIVE && sessions.activeReferral() != null)
        !{PhysicalTherapyReferralView referral = sessions.activeReferral();}
        <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-referral-card>
            <div class="flex items-center justify-between gap-2">
                <span class="inline-flex items-center gap-1.5 font-label text-label-md text-light-primary">
                    <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">assignment_turned_in</span>
                    <span>${page.i18n().lookup("patient.pt.referral.heading")}</span>
                </span>
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm shrink-0">
                    ${page.i18n().lookup("patient.pt.referral.badge")}
                </span>
            </div>

            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-1">
                @if(referral.referralDescription() != null)
                    <p class="font-label text-label-lg text-light-primary">${referral.referralDescription()}</p>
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

            <a
                href="tel:${referral.schedulingPhoneHref()}"
                class="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change"
            >
                <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                <span>${page.i18n().lookup("patient.pt.referral.cta")} (${referral.schedulingPhone()})</span>
            </a>
        </article>
    @endif

    <!-- Upcoming PT Visits -->
    @if(!sessions.upcomingVisits().isEmpty())
        <section class="flex flex-col gap-3" aria-labelledby="pt-upcoming-heading" data-pt-upcoming-section>
            <h2 id="pt-upcoming-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
                <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">event</span>
                <span>${page.i18n().lookup("patient.pt.upcoming.heading")}</span>
            </h2>
            @for(PhysicalTherapySessionCardView upcoming : sessions.upcomingVisits())
                @template.patient.physicalTherapy.sessionCard(page = page, session = upcoming)
            @endfor
        </section>
    @endif

    <!-- Hidden suggestion store kept outside #new-pt-form so 422 swaps and inline edits retain autocomplete -->
    <div id="pt-location-suggestions-store" class="hidden" aria-hidden="true">
        @for(PhysicalTherapyLocationSuggestionView suggestion : sessions.locationSuggestions())
            !{String subtitle = suggestion.epicSource() ? (suggestion.streetAddress() != null ? suggestion.streetAddress() : "") : page.i18n().lookup("patient.pt.form.location_source.manual_entry");}
            <button
                type="button"
                role="option"
                data-pt-location-option
                data-clinic="${suggestion.clinicName()}"
                data-therapist="${suggestion.lastTherapistName() != null ? suggestion.lastTherapistName() : ""}"
                data-subtitle="${subtitle}"
                class="w-full text-left px-3 py-2 hover:bg-light-surface-container-low flex items-start justify-between gap-2"
            >
                <span class="min-w-0 flex flex-col">
                    <span class="font-label text-label-md text-light-primary truncate">${suggestion.clinicName()}</span>
                    @if(!subtitle.isBlank())
                        <span class="font-body text-body-md text-light-on-surface-variant truncate">${subtitle}</span>
                    @endif
                </span>
                @if(suggestion.epicSource())
                    <span class="px-2 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.form.location_source.epic")}</span>
                @else
                    <span class="px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.form.location_source.recent")}</span>
                @endif
            </button>
        @endfor
    </div>

    <!-- Active Inline Form: Log PT Session -->
    @template.patient.physicalTherapy.logForm(
        page = page,
        form = effectiveLogForm,
        validation = effectiveValidation,
        minVisitDateIso = effectiveMin,
        maxVisitDateIso = effectiveMax,
        modalities = effectiveModalities,
        locationSuggestions = sessions.locationSuggestions()
    )

    <!-- Completed Sessions (reverse-chronological stateless pagination) -->
    @if(sessions.status() == PhysicalTherapyStatus.UPCOMING_ONLY)
        <section class="flex flex-col gap-3" aria-labelledby="pt-completed-heading" data-pt-completed-section>
            <h2 id="pt-completed-heading" class="font-headline text-title-md text-light-primary">${page.i18n().lookup("patient.pt.completed.heading")}</h2>
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4" data-pt-completed-empty>
                <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.completed.none")}</p>
            </article>
        </section>
    @elseif(sessions.firstCompletedPage().totalCompletedCount() > 0)
        <section class="flex flex-col gap-3" id="pt-completed-list" aria-labelledby="pt-completed-heading" data-pt-completed-section>
            <div class="flex items-center justify-between gap-2">
                <h2 id="pt-completed-heading" class="font-headline text-title-md text-light-primary">${page.i18n().lookup("patient.pt.completed.heading")}</h2>
                <span class="font-label text-label-sm tabular-nums text-light-on-surface-variant">${sessions.firstCompletedPage().totalCompletedCount()} total</span>
            </div>
            @template.patient.physicalTherapy.completedPage(
                page = page,
                completedPage = sessions.firstCompletedPage(),
                requestedPage = 1,
                loadError = false
            )
        </section>
    @endif

    @template.components.toastOob(page = page, messageKey = toastMessageKey)
@endif
