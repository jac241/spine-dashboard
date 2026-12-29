@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus
@import edu.jefferson.spine.web.presenter.PhysicalTherapyReferralView
@import edu.jefferson.spine.web.presenter.PhysicalTherapySummaryView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PhysicalTherapySummaryView summary = null
@param boolean loadError = false

@if(loadError || summary == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3" data-pt-summary-error>
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.pt.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/physical-therapy/summary"
            hx-target="#pt-summary"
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
    <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-summary-card data-pt-status="${summary.status().name()}">
        <header class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2 min-w-0">
                <span class="material-symbols-outlined text-light-primary text-title-md shrink-0" aria-hidden="true">physical_therapy</span>
                <h2 class="font-headline text-title-md text-light-primary truncate">${page.i18n().lookup("patient.pt.title")}</h2>
            </div>
            @if(summary.status() == PhysicalTherapyStatus.REFERRAL_ACTIVE)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @elseif(summary.status() == PhysicalTherapyStatus.NO_RECORDS || summary.status() == PhysicalTherapyStatus.COMPLETED_ONLY)
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @else
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-success-container text-light-on-success-container font-label text-label-sm shrink-0">${summary.statusBadgeLabel()}</span>
            @endif
        </header>

        <div class="grid grid-cols-2 gap-2.5 text-left">
            <div class="p-2.5 rounded bg-light-surface-container-low border border-light-outline-variant">
                <span class="block font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.next_empty")}</span>
                @if(summary.nextVisitFormatted() != null)
                    <span class="block font-label text-label-sm tabular-nums text-light-secondary">${summary.nextVisitFormatted()}</span>
                    @if(summary.primaryClinicName() != null)
                        <span class="block font-body text-body-md text-light-on-surface truncate">${summary.primaryClinicName()}</span>
                    @endif
                @else
                    <span class="block font-body text-body-md text-light-on-surface-variant">${summary.statusBadgeLabel()}</span>
                @endif
            </div>
            <div class="p-2.5 rounded bg-light-surface-container-low border border-light-outline-variant">
                <span class="block font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.completed_label")}</span>
                <span class="block font-headline text-headline-md tabular-nums text-light-primary">${summary.completedCount()}</span>
                @if(summary.latestCompletedDateFormatted() != null)
                    <span class="block font-label text-label-sm tabular-nums text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.latest_label")}: ${summary.latestCompletedDateFormatted()}</span>
                @endif
            </div>
        </div>

        @if(summary.latestRelief() != null)
            !{String toneClasses = "positive".equals(summary.latestRelief().tone()) ? "bg-light-success-container text-light-on-success-container" : ("negative".equals(summary.latestRelief().tone()) ? "bg-light-error-container text-light-on-error-container" : "bg-light-surface-container text-light-on-surface-variant");}
            <div class="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded ${toneClasses}" data-pt-summary-relief>
                <span class="font-label text-label-sm">${page.i18n().lookup("patient.pt.relief.latest_label")}</span>
                <span class="font-label text-label-md tabular-nums">${summary.latestRelief().headlineText()}</span>
            </div>
        @endif

        @if(summary.status() == PhysicalTherapyStatus.REFERRAL_ACTIVE && summary.activeReferral() != null)
            !{PhysicalTherapyReferralView referral = summary.activeReferral();}
            <div class="p-3 rounded bg-light-tertiary-container border border-light-outline-variant flex flex-col gap-2">
                @if(referral.referralDescription() != null)
                    <p class="font-label text-label-md text-light-primary">${referral.referralDescription()}</p>
                @endif
                @if(referral.targetDisplay() != null)
                    <p class="font-body text-body-md text-light-on-tertiary-container">${referral.targetDisplay()}</p>
                @endif
                <a
                    href="tel:${referral.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-3 py-2 rounded bg-light-secondary text-light-on-secondary font-label text-label-md hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.pt.referral.cta")} (${referral.schedulingPhone()})</span>
                </a>
            </div>
        @endif

        <footer class="pt-2 border-t border-light-outline-variant flex items-center justify-between gap-2">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.summary.sync_note")}</span>
            <a
                href="/patient/physical-therapy/sessions"
                data-pt-sessions-link
                class="inline-flex items-center gap-1 px-3 py-1.5 rounded bg-light-primary text-light-on-primary font-label text-label-sm hover:bg-light-tertiary transition-colors duration-state-change shrink-0"
            >
                <span>${page.i18n().lookup("patient.pt.summary.view_sessions")}</span>
                <span class="material-symbols-outlined text-body-md" aria-hidden="true">arrow_forward</span>
            </a>
        </footer>
    </article>
@endif
