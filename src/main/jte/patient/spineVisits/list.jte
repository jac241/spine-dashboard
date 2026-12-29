@import edu.jefferson.spine.web.presenter.OutpatientDashboardView
@import edu.jefferson.spine.web.presenter.SpineVisitCardView
@import edu.jefferson.spine.web.presenter.UnscheduledReferralView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param OutpatientDashboardView dashboard = null
@param boolean loadError = false

@if(loadError || dashboard == null)
    <section role="alert" class="bg-light-error-container/50 border border-light-error/30 rounded-md p-4 flex flex-col gap-3">
        <div class="flex items-start gap-2.5">
            <span class="material-symbols-outlined text-light-error text-title-md mt-0.5 shrink-0" aria-hidden="true">error</span>
            <div class="flex flex-col gap-1">
                <h2 class="font-headline text-title-md text-light-on-error-container">${page.i18n().lookup("patient.outpatient.error.heading")}</h2>
                <p class="font-body text-body-md text-light-on-error-container">${page.i18n().lookup("patient.outpatient.error.body")}</p>
            </div>
        </div>
        <button
            type="button"
            hx-get="/patient/spine-visits"
            hx-target="#spine-visits"
            hx-swap="innerHTML"
            hx-disabled-elt="this"
            class="w-full inline-flex items-center justify-center gap-1.5 px-4 py-2 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">refresh</span>
            <span>${page.i18n().lookup("patient.outpatient.error.retry")}</span>
        </button>
    </section>
@else
    <section class="flex flex-col gap-3" aria-labelledby="spine-visits-heading" data-spine-visits-section>
        <div class="flex items-center justify-between gap-2 px-0.5">
            <h2 id="spine-visits-heading" class="font-headline text-title-md text-light-primary flex items-center gap-2">
                <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">medical_services</span>
                <span>${page.i18n().lookup("patient.outpatient.visits.heading")}</span>
            </h2>
        </div>

        @if(!dashboard.spineVisits().isEmpty())
            @for(SpineVisitCardView visit : dashboard.spineVisits())
                <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-visit-card>
                    <header class="flex items-start justify-between gap-2">
                        <div class="flex flex-col gap-0.5 min-w-0">
                            <p class="font-label text-label-lg text-light-primary">${visit.clinicianName()}</p>
                            @if(visit.clinicianRoleOrSpecialty() != null)
                                <p class="font-body text-body-md text-light-on-surface-variant">${visit.clinicianRoleOrSpecialty()}</p>
                            @endif
                        </div>
                        <span class="font-label text-label-sm tabular-nums text-light-secondary shrink-0 text-right">${visit.formattedDateTime()}</span>
                    </header>

                    <div class="flex flex-col gap-1.5">
                        @if(visit.telehealth())
                            <span class="inline-flex self-start items-center gap-1 px-2 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm">
                                <span class="material-symbols-outlined text-body-md" aria-hidden="true">videocam</span>
                                <span>${page.i18n().lookup("patient.outpatient.telehealth")}</span>
                            </span>
                        @endif
                        @if(visit.clinicName() != null)
                            <p class="font-label text-label-md text-light-on-surface">${visit.clinicName()}</p>
                        @endif
                        @if(visit.streetAddress() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant">${visit.streetAddress()}</p>
                        @endif
                        @if(visit.clinicPhone() != null)
                            <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant">
                                @if(visit.clinicPhoneHref() != null)
                                    <a href="tel:${visit.clinicPhoneHref()}" class="text-light-secondary hover:underline">${visit.clinicPhone()}</a>
                                @else
                                    <span>${visit.clinicPhone()}</span>
                                @endif
                            </p>
                        @endif
                        @if(visit.visitSummary() != null)
                            <p class="font-body text-body-md text-light-on-surface-variant">${visit.visitSummary()}</p>
                        @endif
                    </div>

                    @if(visit.mapsUrl() != null || visit.showPreCheckIn())
                        <footer class="pt-2 border-t border-light-outline-variant flex flex-wrap items-center justify-between gap-2">
                            @if(visit.mapsUrl() != null)
                                <a
                                    href="${visit.mapsUrl()}"
                                    target="_blank"
                                    rel="noopener noreferrer"
                                    class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                                >
                                    <span class="material-symbols-outlined text-body-md" aria-hidden="true">location_on</span>
                                    <span>${page.i18n().lookup("patient.outpatient.maps")}</span>
                                </a>
                            @endif

                            @if(visit.showPreCheckIn())
                                @if(visit.preCheckInUrl() != null)
                                    <a
                                        href="${visit.preCheckInUrl()}"
                                        target="_blank"
                                        rel="noopener noreferrer"
                                        class="inline-flex items-center gap-1 font-label text-label-sm text-light-success hover:underline ml-auto"
                                    >
                                        <span>${page.i18n().lookup("patient.outpatient.precheckin.link")}</span>
                                        <span class="material-symbols-outlined text-body-md" aria-hidden="true">open_in_new</span>
                                    </a>
                                @else
                                    <span class="font-label text-label-sm text-light-success ml-auto">${page.i18n().lookup("patient.outpatient.precheckin.hint")}</span>
                                @endif
                            @endif
                        </footer>
                    @endif
                </article>
            @endfor
        @elseif(dashboard.activeReferral() != null)
            !{UnscheduledReferralView referral = dashboard.activeReferral();}
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-referral-card>
                <div class="flex items-center justify-between gap-2">
                    <span class="inline-flex items-center gap-1.5 font-label text-label-md text-light-primary">
                        <span class="material-symbols-outlined text-light-secondary text-title-md" aria-hidden="true">assignment_turned_in</span>
                        <span>${page.i18n().lookup("patient.outpatient.referral.heading")}</span>
                    </span>
                    <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-warning-container text-light-on-warning-container font-label text-label-sm shrink-0">
                        ${page.i18n().lookup("patient.outpatient.referral.badge")}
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
                    <span>${page.i18n().lookup("patient.outpatient.referral.cta")} (${referral.schedulingPhone()})</span>
                </a>
            </article>
        @else
            <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-empty-visits-card>
                <div class="flex flex-col gap-1">
                    <h3 class="font-headline text-title-md text-light-primary">${page.i18n().lookup("patient.outpatient.empty.heading")}</h3>
                    <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.empty.body")}</p>
                </div>
                <a
                    href="tel:${dashboard.schedulingPhoneHref()}"
                    class="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded bg-light-secondary text-light-on-secondary font-label text-label-lg hover:bg-light-secondary-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-title-md" aria-hidden="true">call</span>
                    <span>${page.i18n().lookup("patient.outpatient.referral.cta")} (${dashboard.schedulingPhone()})</span>
                </a>
            </article>
        @endif
    </section>
@endif
