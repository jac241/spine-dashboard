@import edu.jefferson.spine.web.presenter.PtSessionCardView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param PtSessionCardView session

@if(session.completed())
    <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-completed-card data-visit-number="${session.visitNumber() != null ? session.visitNumber() : 0}">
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
                <p class="font-body text-body-md text-light-on-surface-variant">${session.clinicianName()}</p>
            </div>
            <span class="px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.epic_synced")}</span>
        </header>

        <div class="flex flex-col gap-2 opacity-60">
            <div class="flex items-center justify-between gap-2 p-2.5 rounded bg-light-surface-container-low border border-light-outline-variant">
                <span class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.label")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.not_rated")} · ${page.i18n().lookup("patient.outpatient.soon.badge")}</span>
            </div>
            <div class="flex items-center gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant shrink-0">${page.i18n().lookup("patient.pt.relief.adjust")}:</span>
                <input
                    type="range"
                    min="0"
                    max="100"
                    step="5"
                    disabled
                    aria-disabled="true"
                    aria-label="${page.i18n().lookup("patient.pt.relief.label")} (${page.i18n().lookup("patient.outpatient.soon.badge")})"
                    class="w-full accent-light-secondary cursor-not-allowed"
                >
            </div>
        </div>
    </article>
@else
    <article class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-upcoming-card>
        <header class="flex items-start justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                <p class="font-label text-label-lg text-light-primary">${session.clinicianName()}</p>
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
