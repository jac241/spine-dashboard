@import edu.jefferson.spine.painmanagement.PainVisitSource
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PainVisitCardView

@param PageContext page
@param PainVisitCardView visit
@param boolean past = false

@if(visit.source() == PainVisitSource.MANUAL)
    <article
        id="${visit.domId()}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3"
        data-pain-visit-card="${past ? null : "true"}"
        data-pain-past-visit-card="${past ? "true" : null}"
        data-pain-source="MANUAL"
    >
        <header class="flex items-start justify-between gap-2">
            <div class="flex flex-col gap-0.5 min-w-0">
                <span class="font-label text-label-sm tabular-nums text-light-secondary">${visit.formattedDateTime()}</span>
                @if(visit.clinicName() != null && !visit.clinicName().isBlank())
                    <p class="font-label text-label-lg text-light-primary">${visit.clinicName()}</p>
                @endif
            </div>
            <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">
                ${page.i18n().lookup("patient.pain.source.outside")}
            </span>
        </header>

        @if((visit.clinicianName() != null && !visit.clinicianName().isBlank()) || (visit.visitSummary() != null && !visit.visitSummary().isBlank()))
            <div class="flex flex-col gap-1">
                @if(visit.clinicianName() != null && !visit.clinicianName().isBlank())
                    <p class="font-body text-body-md text-light-on-surface">${visit.clinicianName()}</p>
                @endif
                @if(visit.visitSummary() != null && !visit.visitSummary().isBlank())
                    <p class="font-body text-body-md text-light-on-surface-variant">${visit.visitSummary()}</p>
                @endif
            </div>
        @endif

        @if(visit.editUrl() != null && visit.deleteUrl() != null)
            <footer class="pt-2 border-t border-light-outline-variant flex items-center justify-between gap-2">
                <button
                    type="button"
                    hx-get="${visit.editUrl()}"
                    hx-target="#${visit.domId()}"
                    hx-swap="outerHTML"
                    hx-disabled-elt="this"
                    data-pain-edit-trigger
                    class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container disabled:opacity-60 disabled:cursor-not-allowed"
                >
                    @template.components.buttonSpinner()
                    <span class="material-symbols-outlined text-body-md btn-idle-icon" aria-hidden="true">edit</span>
                    <span>${page.i18n().lookup("patient.pain.action.edit")}</span>
                </button>

                <div data-pain-delete-container class="flex items-center gap-1.5">
                    <button
                        type="button"
                        data-pain-delete-trigger
                        class="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-light-error/40 bg-light-surface text-light-error font-label text-label-sm hover:bg-light-error-container/30"
                    >
                        <span class="material-symbols-outlined text-body-md" aria-hidden="true">delete</span>
                        <span>${page.i18n().lookup("patient.pain.action.delete")}</span>
                    </button>
                    <div data-pain-delete-confirm-group class="hidden flex items-center gap-1.5">
                        <button
                            type="button"
                            hx-delete="${visit.deleteUrl()}"
                            hx-target="#pain-visits"
                            hx-swap="innerHTML"
                            hx-disabled-elt="this"
                            data-pain-delete-confirm
                            class="inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded bg-light-error text-light-on-error font-label text-label-sm disabled:opacity-60 disabled:cursor-not-allowed"
                        >
                            @template.components.buttonSpinner()
                            <span>${page.i18n().lookup("patient.pain.action.confirm_delete")}</span>
                        </button>
                        <button
                            type="button"
                            data-pain-delete-cancel
                            class="px-2.5 py-1 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-sm"
                        >
                            ${page.i18n().lookup("patient.pain.form.cancel")}
                        </button>
                    </div>
                </div>
            </footer>
        @endif
    </article>
@else
    @template.patient.components.upcomingVisitCard(
        page = page,
        clinicianName = visit.clinicianName(),
        clinicianRoleOrSpecialty = visit.clinicianRoleOrSpecialty(),
        formattedDateTime = visit.formattedDateTime(),
        telehealth = visit.telehealth(),
        clinicName = visit.clinicName(),
        streetAddress = visit.streetAddress(),
        clinicPhone = visit.clinicPhone(),
        clinicPhoneHref = visit.clinicPhoneHref(),
        visitSummary = visit.visitSummary(),
        mapsUrl = visit.mapsUrl(),
        showPreCheckIn = visit.showPreCheckIn(),
        preCheckInUrl = visit.preCheckInUrl(),
        cardMarker = "pain-visit-card",
        domId = visit.domId(),
        sourceAttr = "EPIC",
        sourceBadgeLabel = page.i18n().lookup("patient.pain.epic_synced")
    )
@endif
