@import edu.jefferson.spine.pt.PtStatus
@import edu.jefferson.spine.web.presenter.PtReferralView
@import edu.jefferson.spine.web.presenter.PtSessionCardView
@import edu.jefferson.spine.web.presenter.PtSessionsView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PtSessionsView sessions = null
@param boolean loadError = false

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
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change"
        >
            <span class="material-symbols-outlined text-body-md" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.pt.error.retry")}</span>
        </button>
    </section>
@else
    <!-- PT Overview Summary Card (zero fabricated relief percentages) -->
    <section class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-overview data-pt-status="${sessions.status().name()}">
        <div class="flex items-center justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                @if(!sessions.upcomingVisits().isEmpty())
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_label")}</span>
                    <span class="font-headline text-headline-md tabular-nums text-light-primary">${sessions.upcomingVisits().getFirst().formattedDateTime()}</span>
                @elseif(sessions.status() == PtStatus.REFERRAL_ACTIVE)
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_empty")}</span>
                    <div class="pt-0.5">
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm">${page.i18n().lookup("patient.pt.referral.badge")}</span>
                    </div>
                @else
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_empty")}</span>
                    <div class="pt-0.5">
                        <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm">Not Scheduled</span>
                    </div>
                @endif
            </div>
            <div class="text-right shrink-0">
                <span class="block font-headline text-headline-md tabular-nums text-light-primary">${sessions.firstCompletedPage().totalCompletedCount()}</span>
                <span class="block font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.completed_label")}</span>
            </div>
        </div>

        <div class="p-2.5 rounded bg-light-tertiary-container border border-light-outline-variant flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">sync</span>
                <span class="font-body text-body-md text-light-on-tertiary-container">${page.i18n().lookup("patient.pt.summary.sync_note")}</span>
            </div>
            <button
                type="button"
                disabled
                aria-disabled="true"
                title="${page.i18n().lookup("patient.outpatient.soon.badge")}"
                data-pt-log-cta
                class="px-3 py-1.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm opacity-60 cursor-not-allowed shrink-0"
            >
                ${page.i18n().lookup("patient.pt.summary.log_cta")}
            </button>
        </div>

        @if(sessions.status() == PtStatus.NO_RECORDS && sessions.firstCompletedPage().totalCompletedCount() == 0)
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
    @if(sessions.status() == PtStatus.REFERRAL_ACTIVE && sessions.activeReferral() != null)
        !{PtReferralView referral = sessions.activeReferral();}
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
            @for(PtSessionCardView upcoming : sessions.upcomingVisits())
                @template.patient.physicalTherapy.sessionCard(page = page, session = upcoming)
            @endfor
        </section>
    @endif

    <!-- Disabled Preview Form: Log PT Session (no fabricated values, no writes) -->
    <section id="new-pt-form" class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3 opacity-60" data-pt-log-form aria-disabled="true">
        <header class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">add_circle</span>
                <h2 class="font-headline text-title-md text-light-primary truncate">${page.i18n().lookup("patient.pt.form.heading")}</h2>
            </div>
            <span class="px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
        </header>

        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.note")}</p>

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.modality")}</span>
            <select id="new-pt-type" disabled aria-disabled="true" class="rounded border-light-outline-variant bg-light-surface-container-low font-body text-body-md text-light-on-surface-variant cursor-not-allowed">
                <option value="">${page.i18n().lookup("patient.pt.form.modality.placeholder")}</option>
            </select>
        </label>

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.date")}</span>
            <input id="new-pt-date" type="date" value="" disabled aria-disabled="true" class="w-full rounded border-light-outline-variant bg-light-surface-container-low font-label text-label-sm text-light-on-surface-variant cursor-not-allowed">
        </label>

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.location")}</span>
            <input id="new-pt-location" type="text" value="" placeholder="${page.i18n().lookup("patient.pt.form.location.placeholder")}" disabled aria-disabled="true" class="w-full rounded border-light-outline-variant bg-light-surface-container-low font-body text-body-md text-light-on-surface-variant cursor-not-allowed">
        </label>

        <label class="flex flex-col gap-1">
            <div class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.therapist")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.optional")}</span>
            </div>
            <input id="new-pt-provider" type="text" value="" placeholder="${page.i18n().lookup("patient.pt.form.location.placeholder")}" disabled aria-disabled="true" class="w-full rounded border-light-outline-variant bg-light-surface-container-low font-body text-body-md text-light-on-surface-variant cursor-not-allowed">
        </label>

        <div class="flex flex-col gap-1.5">
            <div class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.label")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.not_rated")} · ${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
            </div>
            <div class="grid grid-cols-3 gap-1.5">
                <button type="button" disabled aria-disabled="true" class="py-1.5 px-2 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm cursor-not-allowed">${page.i18n().lookup("patient.pt.form.outcome.improved")}</button>
                <button type="button" disabled aria-disabled="true" class="py-1.5 px-2 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm cursor-not-allowed">${page.i18n().lookup("patient.pt.form.outcome.no_change")}</button>
                <button type="button" disabled aria-disabled="true" class="py-1.5 px-2 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm cursor-not-allowed">${page.i18n().lookup("patient.pt.form.outcome.worse")}</button>
            </div>
            <input id="new-pt-pct" type="range" min="0" max="100" step="5" disabled aria-disabled="true" aria-label="${page.i18n().lookup("patient.pt.relief.label")} (${page.i18n().lookup("patient.outpatient.soon.badge")})" class="w-full accent-light-secondary cursor-not-allowed">
        </div>

        <button type="button" disabled aria-disabled="true" class="w-full py-2 px-4 rounded bg-light-primary text-light-on-primary font-label text-label-md cursor-not-allowed">
            ${page.i18n().lookup("patient.pt.form.save")}
        </button>
    </section>

    <!-- Completed Sessions (reverse-chronological stateless pagination) -->
    @if(sessions.status() == PtStatus.UPCOMING_ONLY)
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
@endif
