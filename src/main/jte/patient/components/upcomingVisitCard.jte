@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String clinicianName = null
@param String clinicianRoleOrSpecialty = null
@param String formattedDateTime
@param boolean telehealth = false
@param String clinicName = null
@param String streetAddress = null
@param String clinicPhone = null
@param String clinicPhoneHref = null
@param String visitSummary = null
@param String mapsUrl = null
@param boolean showPreCheckIn = false
@param String preCheckInUrl = null
@param String cardMarker = "visit-card"
@param String domId = null
@param String sourceAttr = null
@param String sourceBadgeLabel = null

<article
    id="${domId}"
    class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3"
    data-visit-card="${"visit-card".equals(cardMarker) ? "true" : null}"
    data-pt-upcoming-card="${"pt-upcoming-card".equals(cardMarker) ? "true" : null}"
    data-pain-visit-card="${"pain-visit-card".equals(cardMarker) ? "true" : null}"
    data-pain-source="${sourceAttr}"
>
    <header class="flex items-start justify-between gap-2">
        <div class="flex flex-col gap-0.5 min-w-0">
            @if(clinicianName != null && !clinicianName.isBlank())
                <p class="font-label text-label-lg text-light-primary">${clinicianName}</p>
            @endif
            @if(clinicianRoleOrSpecialty != null)
                <p class="font-body text-body-md text-light-on-surface-variant">${clinicianRoleOrSpecialty}</p>
            @endif
        </div>
        @if(sourceBadgeLabel != null && !sourceBadgeLabel.isBlank())
            <div class="flex flex-col items-end gap-1 shrink-0">
                <span class="px-2.5 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm">
                    ${sourceBadgeLabel}
                </span>
                <span class="font-label text-label-sm tabular-nums text-light-secondary text-right">${formattedDateTime}</span>
            </div>
        @else
            <span class="font-label text-label-sm tabular-nums text-light-secondary shrink-0 text-right">${formattedDateTime}</span>
        @endif
    </header>

    <div class="flex flex-col gap-1.5">
        @if(telehealth)
            <span class="inline-flex self-start items-center gap-1 px-2 py-0.5 rounded-full bg-light-primary-container text-light-on-primary-container font-label text-label-sm">
                <span class="material-symbols-outlined text-body-md" aria-hidden="true">videocam</span>
                <span>${page.i18n().lookup("patient.outpatient.telehealth")}</span>
            </span>
        @endif
        @if(clinicName != null)
            <p class="font-label text-label-md text-light-on-surface">${clinicName}</p>
        @endif
        @if(streetAddress != null)
            <p class="font-body text-body-md text-light-on-surface-variant">${streetAddress}</p>
        @endif
        @if(clinicPhone != null)
            <p class="font-label text-label-sm tabular-nums text-light-on-surface-variant">
                @if(clinicPhoneHref != null)
                    <a href="tel:${clinicPhoneHref}" class="text-light-secondary hover:underline">${clinicPhone}</a>
                @else
                    <span>${clinicPhone}</span>
                @endif
            </p>
        @endif
        @if(visitSummary != null)
            <p class="font-body text-body-md text-light-on-surface-variant">${visitSummary}</p>
        @endif
    </div>

    @if(mapsUrl != null || showPreCheckIn)
        <footer class="pt-2 border-t border-light-outline-variant flex flex-wrap items-center justify-between gap-2">
            @if(mapsUrl != null)
                <a
                    href="${mapsUrl}"
                    target="_blank"
                    rel="noopener noreferrer"
                    class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded border border-light-outline-variant bg-light-surface-container-low text-light-primary font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                >
                    <span class="material-symbols-outlined text-body-md" aria-hidden="true">location_on</span>
                    <span>${page.i18n().lookup("patient.outpatient.maps")}</span>
                </a>
            @endif

            @if(showPreCheckIn)
                @if(preCheckInUrl != null)
                    <a
                        href="${preCheckInUrl}"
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
