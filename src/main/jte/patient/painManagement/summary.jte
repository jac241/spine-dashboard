@import edu.jefferson.spine.painmanagement.PainVisitStatus
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PainManagementSummaryView
@import edu.jefferson.spine.web.presenter.PainReferralView

@param PageContext page
@param PainManagementSummaryView summary = null
@param boolean loadError = false

@if(loadError || summary == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pain-summary-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pain.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pain.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/pain-management/summary"
            hx-target="#pain-management-summary"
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
    <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pain-summary-card data-pain-status="${summary.status().name()}">
        <header class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-light-primary text-title-md shrink-0" aria-hidden="true">vaccines</span>
                <h2 class="font-headline text-title-md text-light-primary truncate">${page.i18n().lookup("patient.pain.title")}</h2>
            </div>
            @if(summary.status() == PainVisitStatus.READY_TO_SCHEDULE)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @elseif(summary.status() == PainVisitStatus.NOT_SCHEDULED)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @else
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-success-container text-light-on-success-container font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @endif
        </header>

        @if(summary.status() == PainVisitStatus.VISIT_SCHEDULED)
            <div class="p-2.5 rounded bg-light-surface-container-low border border-light-outline-variant flex flex-col gap-0.5">
                <div class="flex items-center gap-2">
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.summary.next_label")}</span>
                    @if(summary.nextVisitOutsideLog())
                        <span class="inline-flex items-center px-2 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0" data-pain-summary-outside-badge>${page.i18n().lookup("patient.pain.source.outside")}</span>
                    @endif
                </div>
                @if(summary.nextVisitFormatted() != null)
                    <span class="font-label text-label-md tabular-nums text-light-secondary">${summary.nextVisitFormatted()}</span>
                @endif
                @if(summary.nextClinicianName() != null && !summary.nextClinicianName().isBlank())
                    <span class="font-body text-body-md text-light-on-surface">${summary.nextClinicianName()}</span>
                @endif
                @if(summary.nextClinicName() != null && !summary.nextClinicName().isBlank())
                    <span class="font-body text-body-md text-light-on-surface-variant truncate">${summary.nextClinicName()}</span>
                @endif
            </div>
        @elseif(summary.status() == PainVisitStatus.READY_TO_SCHEDULE && summary.activeReferral() != null)
            !{PainReferralView referral = summary.activeReferral();}
            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-2">
                @if(referral.description() != null)
                    <p class="font-label text-label-md text-light-primary">${referral.description()}</p>
                @endif
                @if(referral.targetDisplay() != null)
                    <p class="font-body text-body-md text-light-on-tertiary-container">${referral.targetDisplay()}</p>
                @endif
                <a
                    href="tel:${referral.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-3 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.pain.referral.cta")} (${referral.schedulingPhone()})</span>
                </a>
            </div>
        @else
            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-2">
                <p class="font-body text-body-md text-light-on-tertiary-container">${page.i18n().lookup("patient.pain.empty.title")}</p>
                <a
                    href="tel:${summary.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-3 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.pain.referral.cta")} (${summary.schedulingPhone()})</span>
                </a>
            </div>
        @endif

        <footer class="pt-2 border-t border-light-outline-variant flex items-center justify-between gap-2">
            <span class="font-label text-label-sm text-light-on-surface-variant" data-pain-summary-sync-note>${summary.hasOutsideVisits() ? page.i18n().lookup("patient.pain.summary.sync_note_outside") : page.i18n().lookup("patient.pain.summary.sync_note")}</span>
            <a
                href="/patient/pain-management"
                data-pain-details-link
                class="inline-flex items-center gap-1 px-3 py-1.5 rounded bg-light-primary text-light-on-primary font-label text-label-sm hover:bg-light-tertiary transition-colors duration-state-change shrink-0"
            >
                <span>${page.i18n().lookup("patient.pain.summary.view_details")}</span>
                <span class="material-symbols-outlined text-body-md" aria-hidden="true">arrow_forward</span>
            </a>
        </footer>
    </article>
@endif
