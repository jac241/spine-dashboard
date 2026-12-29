@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome
@import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionSource
@import edu.jefferson.spine.web.presenter.PhysicalTherapySessionCardView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PhysicalTherapySessionCardView session

@if(session.completed())
    !{String initialOutcome = session.reliefOutcome() != null ? session.reliefOutcome().name() : "";}
    !{String initialPercent = session.reliefPercent() != null ? session.reliefPercent().toString() : "";}
    !{boolean isImproved = session.reliefOutcome() == PhysicalTherapyReliefOutcome.IMPROVED;}
    !{boolean isNoChange = session.reliefOutcome() == PhysicalTherapyReliefOutcome.NO_CHANGE;}
    !{boolean isWorse = session.reliefOutcome() == PhysicalTherapyReliefOutcome.WORSE;}
    !{String readoutText = session.reliefSummaryLabel() != null ? session.reliefSummaryLabel() : page.i18n().lookup("patient.pt.relief.not_rated");}
    !{String activeBtnClass = "bg-light-secondary text-light-on-secondary border-light-secondary";}
    !{String inactiveBtnClass = "bg-light-surface text-light-on-surface-variant border-light-outline-variant";}

    <article
        id="${session.domId()}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3"
        data-pt-completed-card
        data-pt-source="${session.source().name()}"
        data-visit-number="${session.visitNumber() != null ? session.visitNumber() : 0}"
    >
        <header class="flex items-start justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                <p class="font-label text-label-lg tabular-nums text-light-primary">
                    @if(session.visitNumber() != null)
                        Visit #${session.visitNumber()}@if(session.visitSummary() != null) · ${session.visitSummary()}@endif
                    @elseif(session.visitSummary() != null)
                        ${session.visitSummary()}
                    @else
                        ${page.i18n().lookup("patient.pt.title")}
                    @endif
                </p>
                <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant">
                    ${session.formattedDateTime()}@if(session.clinicName() != null) · ${session.clinicName()}@endif
                </p>
                @if(session.clinicianName() != null && !session.clinicianName().isBlank())
                    <p class="font-body text-body-md text-light-on-surface-variant">${session.clinicianName()}</p>
                @endif
            </div>
            @if(session.source() == PhysicalTherapySessionSource.MANUAL)
                <span class="px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.source.manual")}</span>
            @else
                <span class="px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.epic_synced")}</span>
            @endif
        </header>

        @if(session.ratingActionUrl() != null)
            <form
                method="post"
                action="${session.ratingActionUrl()}"
                hx-put="${session.ratingActionUrl()}"
                hx-target="#${session.domId()}"
                hx-swap="outerHTML"
                hx-disabled-elt="find button[type='submit'], find [data-pt-cancel-relief]"
                data-pt-rating-form
                data-pt-relief-group
                data-initial-outcome="${initialOutcome}"
                data-initial-percent="${initialPercent}"
                class="flex flex-col gap-2"
                novalidate
            >
                @template.components.csrfHiddenInput(csrf = page.csrf())
                <input type="hidden" name="_method" value="PUT">
                <input type="hidden" name="reliefOutcome" value="${initialOutcome}" data-pt-outcome-input>
                <input type="hidden" name="reliefPercent" value="${initialPercent}" data-pt-percent-input>

                <div class="flex items-center justify-between gap-2 p-2.5 rounded bg-light-surface-container-low border border-light-outline-variant">
                    <span class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.label")}</span>
                    <span class="font-label text-label-sm tabular-nums text-light-primary" data-pt-relief-readout>${readoutText}</span>
                </div>

                <div class="grid grid-cols-3 gap-1.5">
                    <button
                        type="button"
                        data-pt-outcome-btn
                        data-outcome="IMPROVED"
                        aria-pressed="${isImproved ? "true" : "false"}"
                        class="py-1.5 px-2 rounded border font-label text-label-sm ${isImproved ? activeBtnClass : inactiveBtnClass}"
                    >${page.i18n().lookup("patient.pt.form.outcome.improved")}</button>
                    <button
                        type="button"
                        data-pt-outcome-btn
                        data-outcome="NO_CHANGE"
                        aria-pressed="${isNoChange ? "true" : "false"}"
                        class="py-1.5 px-2 rounded border font-label text-label-sm ${isNoChange ? activeBtnClass : inactiveBtnClass}"
                    >${page.i18n().lookup("patient.pt.form.outcome.no_change")}</button>
                    <button
                        type="button"
                        data-pt-outcome-btn
                        data-outcome="WORSE"
                        aria-pressed="${isWorse ? "true" : "false"}"
                        class="py-1.5 px-2 rounded border font-label text-label-sm ${isWorse ? activeBtnClass : inactiveBtnClass}"
                    >${page.i18n().lookup("patient.pt.form.outcome.worse")}</button>
                </div>

                <div class="flex items-center gap-2">
                    <span class="font-label text-label-sm text-light-on-surface-variant shrink-0">${page.i18n().lookup("patient.pt.relief.adjust")}:</span>
                    @if(isImproved)
                        <input
                            type="range"
                            min="5"
                            max="100"
                            step="5"
                            value="${initialPercent}"
                            aria-label="${page.i18n().lookup("patient.pt.relief.label")}"
                            data-pt-relief-slider
                            class="w-full accent-light-secondary"
                        >
                    @else
                        <input
                            type="range"
                            min="0"
                            max="100"
                            step="5"
                            value="0"
                            disabled
                            aria-disabled="true"
                            aria-label="${page.i18n().lookup("patient.pt.relief.label")}"
                            data-pt-relief-slider
                            class="w-full accent-light-secondary disabled:opacity-50"
                        >
                    @endif
                </div>

                <div id="${session.domId()}-rating-error" aria-live="polite"></div>

                <div data-pt-relief-actions class="hidden flex items-center gap-2">
                    <button
                        type="submit"
                        disabled
                        data-pt-save-relief
                        data-submit-btn
                        class="flex-1 inline-flex items-center justify-center gap-1.5 py-1.5 px-3 rounded bg-light-secondary text-light-on-secondary font-label text-label-sm hover:bg-light-secondary-container transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
                    >
                        @template.components.buttonSpinner()
                        <span>${page.i18n().lookup("patient.pt.relief.save")}</span>
                    </button>
                    <button
                        type="button"
                        data-pt-cancel-relief
                        class="py-1.5 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm hover:bg-light-surface-container-low disabled:opacity-60 disabled:cursor-not-allowed"
                    >
                        ${page.i18n().lookup("patient.pt.form.cancel")}
                    </button>
                </div>
            </form>
        @endif

        @if(session.source() == PhysicalTherapySessionSource.MANUAL && session.editUrl() != null && session.deleteUrl() != null)
            <footer class="pt-2 border-t border-light-outline-variant flex items-center justify-between gap-2">
                <button
                    type="button"
                    hx-get="${session.editUrl()}"
                    hx-target="#${session.domId()}"
                    hx-swap="outerHTML"
                    hx-disabled-elt="this"
                    data-pt-edit-trigger
                    class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container disabled:opacity-60 disabled:cursor-not-allowed"
                >
                    @template.components.buttonSpinner()
                    <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">edit</span>
                    <span>${page.i18n().lookup("patient.pt.action.edit")}</span>
                </button>

                <div data-pt-delete-container class="flex items-center gap-1.5">
                    <button
                        type="button"
                        data-pt-delete-trigger
                        class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-error/40 bg-light-surface text-light-error font-label text-label-sm hover:bg-light-error-container/30"
                    >
                        <span class="material-symbols-outlined text-body-md" aria-hidden="true">delete</span>
                        <span>${page.i18n().lookup("patient.pt.action.delete")}</span>
                    </button>
                    <div data-pt-delete-confirm-group class="hidden flex items-center gap-1.5">
                        <button
                            type="button"
                            hx-delete="${session.deleteUrl()}"
                            hx-target="#pt-sessions"
                            hx-swap="innerHTML"
                            hx-disabled-elt="this"
                            data-pt-delete-confirm
                            class="inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded bg-light-error text-light-on-error font-label text-label-sm disabled:opacity-60 disabled:cursor-not-allowed"
                        >
                            @template.components.buttonSpinner()
                            <span>${page.i18n().lookup("patient.pt.action.confirm_delete")}</span>
                        </button>
                        <button
                            type="button"
                            data-pt-delete-cancel
                            class="px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm"
                        >
                            ${page.i18n().lookup("patient.pt.form.cancel")}
                        </button>
                    </div>
                </div>
            </footer>
        @endif
    </article>
@else
    <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-upcoming-card>
        <header class="flex items-start justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                @if(session.clinicianName() != null)
                    <p class="font-label text-label-lg text-light-primary">${session.clinicianName()}</p>
                @endif
                @if(session.clinicianRoleOrSpecialty() != null)
                    <p class="font-body text-body-md text-light-on-surface-variant">${session.clinicianRoleOrSpecialty()}</p>
                @endif
            </div>
            <span class="font-label text-label-sm tabular-nums text-light-secondary shrink-0 text-right">${session.formattedDateTime()}</span>
        </header>

        <div class="flex flex-col gap-1.5">
            @if(session.telehealth())
                <span class="inline-flex self-start items-center gap-1 px-2 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm">
                    <span class="material-symbols-outlined text-body-md" aria-hidden="true">videocam</span>
                    <span>${page.i18n().lookup("patient.outpatient.telehealth")}</span>
                </span>
            @endif
            @if(session.clinicName() != null)
                <p class="font-label text-label-md text-light-on-surface">${session.clinicName()}</p>
            @endif
            @if(session.streetAddress() != null)
                <p class="font-body text-body-md text-light-on-surface-variant">${session.streetAddress()}</p>
            @endif
            @if(session.clinicPhone() != null)
                <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant">
                    @if(session.clinicPhoneHref() != null)
                        <a href="tel:${session.clinicPhoneHref()}" class="text-light-secondary hover:underline">${session.clinicPhone()}</a>
                    @else
                        <span>${session.clinicPhone()}</span>
                    @endif
                </p>
            @endif
            @if(session.visitSummary() != null)
                <p class="font-body text-body-md text-light-on-surface-variant">${session.visitSummary()}</p>
            @endif
        </div>

        @if(session.mapsUrl() != null || session.showPreCheckIn())
            <footer class="pt-2 border-t border-light-outline-variant flex flex-wrap items-center justify-between gap-2">
                @if(session.mapsUrl() != null)
                    <a
                        href="${session.mapsUrl()}"
                        target="_blank"
                        rel="noopener noreferrer"
                        class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                    >
                        <span class="material-symbols-outlined text-body-md" aria-hidden="true">location_on</span>
                        <span>${page.i18n().lookup("patient.outpatient.maps")}</span>
                    </a>
                @endif

                @if(session.showPreCheckIn())
                    @if(session.preCheckInUrl() != null)
                        <a
                            href="${session.preCheckInUrl()}"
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
@endif
