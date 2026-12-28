@import edu.jefferson.spine.web.presenter.StatusBannerView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName
@param StatusBannerView statusBanner = null
@param boolean loading = false
@param boolean oob = false

@if(loading)
    <section
        id="patient-status-banner"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2"
        aria-busy="true"
        aria-label="${page.i18n().lookup("patient.outpatient.loading")}"
        data-status-banner
    >
        <div class="flex items-center justify-between gap-2">
            <h1 class="font-headline text-headline-md text-light-primary">${displayName}</h1>
            <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0 whitespace-nowrap">
                Loading...
            </span>
        </div>
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.outpatient.loading")}</p>
    </section>
@elseif(statusBanner != null)
    !{String pillClasses = switch (statusBanner.status()) {
        case SURGERY_SCHEDULED -> "bg-light-primary-container text-light-on-primary-container";
        case VISIT_SCHEDULED -> "bg-light-success-container text-light-on-success-container";
        case READY_TO_SCHEDULE -> "bg-light-warning-container text-light-on-warning-container";
        case OUTPATIENT_CARE -> "bg-light-primary-container text-light-on-primary-container";
    };}
    <section
        id="patient-status-banner"
        hx-swap-oob="${oob ? "true" : null}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2"
        data-status-banner
    >
        <div class="flex items-center justify-between gap-2">
            <h1 class="font-headline text-headline-md text-light-primary">${displayName}</h1>
            <span class="inline-flex items-center px-2.5 py-0.5 rounded-full font-label text-label-sm shrink-0 whitespace-nowrap ${pillClasses}">
                ${statusBanner.pillLabel()}
            </span>
        </div>
        <p class="font-body text-body-md text-light-on-surface-variant">${statusBanner.message()}</p>
    </section>
@else
    <section
        id="patient-status-banner"
        hx-swap-oob="${oob ? "true" : null}"
        class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-2"
        data-status-banner
    >
        <div class="flex items-center justify-between gap-2">
            <h1 class="font-headline text-headline-md text-light-primary">${displayName}</h1>
            <span class="inline-flex items-center px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0 whitespace-nowrap">
                Outpatient Care
            </span>
        </div>
    </section>
@endif
