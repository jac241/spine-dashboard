@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PhysicalTherapyManualSessionForm
@import edu.jefferson.spine.web.ValidationHelper
@import edu.jefferson.spine.web.presenter.PhysicalTherapyLocationSuggestionView
@import java.util.List

@param PageContext page
@param PhysicalTherapyManualSessionForm form
@param ValidationHelper validation
@param String minVisitDateIso
@param String maxVisitDateIso
@param List<PhysicalTherapyModality> modalities
@param List<PhysicalTherapyLocationSuggestionView> locationSuggestions

!{String selectedOutcome = form.getReliefOutcome() != null ? form.getReliefOutcome() : "";}
!{boolean isImproved = "IMPROVED".equals(selectedOutcome);}
!{boolean isNoChange = "NO_CHANGE".equals(selectedOutcome);}
!{boolean isWorse = "WORSE".equals(selectedOutcome);}
!{String percentVal = form.getReliefPercent() != null ? form.getReliefPercent() : "";}
!{String readoutText = isImproved && !percentVal.isBlank() ? percentVal + "% better" : (isNoChange ? "0% change" : (isWorse ? "Worse" : page.i18n().lookup("patient.pt.relief.not_rated")));}
!{String activeBtnClass = "bg-light-secondary text-light-on-secondary border-light-secondary";}
!{String inactiveBtnClass = "bg-light-surface text-light-on-surface-variant border-light-outline-variant";}

<section id="new-pt-form" class="bg-light-surface border border-light-outline-variant rounded-md p-4 flex flex-col gap-3" data-pt-log-form>
    <header class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2 min-w-0">
            <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">add_circle</span>
            <h2 class="font-headline text-title-md text-light-primary truncate">${page.i18n().lookup("patient.pt.form.heading")}</h2>
        </div>
        @if(!locationSuggestions.isEmpty())
            <span class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-light-success-container text-light-on-success-container font-label text-label-sm shrink-0" data-pt-autofill-badge>
                ${page.i18n().lookup("patient.pt.form.autofill_ready")}
            </span>
        @endif
    </header>

    <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.note")}</p>

    <form
        method="post"
        action="/patient/physical-therapy/sessions"
        hx-post="/patient/physical-therapy/sessions"
        hx-target="#pt-sessions"
        hx-swap="innerHTML"
        hx-disabled-elt="find button[type='submit']"
        class="flex flex-col gap-3"
        novalidate
    >
        @template.components.csrfHiddenInput(csrf = page.csrf())

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.modality")}</span>
            <select
                id="new-pt-type"
                name="modality"
                class="rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
                <option value="">${page.i18n().lookup("patient.pt.form.modality.placeholder")}</option>
                @for(PhysicalTherapyModality modalityOption : modalities)
                    @if(modalityOption.name().equals(form.getModality()))
                        <option value="${modalityOption.name()}" selected>${page.i18n().lookup(modalityOption.messageKey())}</option>
                    @else
                        <option value="${modalityOption.name()}">${page.i18n().lookup(modalityOption.messageKey())}</option>
                    @endif
                @endfor
            </select>
            @if(validation.hasError("modality"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="modality">${validation.getError("modality")}</span>
            @endif
        </label>

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.date")}</span>
            <input
                id="new-pt-date"
                name="visitDate"
                type="date"
                min="${minVisitDateIso}"
                max="${maxVisitDateIso}"
                value="${form.getVisitDate() != null ? form.getVisitDate() : ""}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm tabular-nums text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            @if(validation.hasError("visitDate"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="visitDate">${validation.getError("visitDate")}</span>
            @endif
        </label>

        <div class="relative flex flex-col gap-1" data-pt-location-wrapper>
            <label for="new-pt-location" class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.location")}</label>
            <input
                id="new-pt-location"
                name="clinicName"
                type="text"
                maxlength="255"
                autocomplete="off"
                role="combobox"
                aria-autocomplete="list"
                aria-expanded="false"
                aria-controls="new-pt-location-listbox"
                data-pt-location-input
                value="${form.getClinicName() != null ? form.getClinicName() : ""}"
                placeholder="${page.i18n().lookup("patient.pt.form.location.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            <div
                id="new-pt-location-listbox"
                role="listbox"
                aria-label="${page.i18n().lookup("patient.pt.form.locations_heading")}"
                data-pt-location-dropdown
                class="hidden absolute left-0 right-0 top-full mt-1 z-20 max-h-56 overflow-y-auto rounded border border-light-outline-variant bg-light-surface shadow-md divide-y divide-light-outline-variant"
            >
                @for(PhysicalTherapyLocationSuggestionView suggestion : locationSuggestions)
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
            @if(validation.hasError("clinicName"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="clinicName">${validation.getError("clinicName")}</span>
            @endif
        </div>

        <label class="flex flex-col gap-1">
            <span class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.therapist")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.optional")}</span>
            </span>
            <input
                id="new-pt-provider"
                name="therapistName"
                type="text"
                maxlength="255"
                data-pt-therapist-input
                value="${form.getTherapistName() != null ? form.getTherapistName() : ""}"
                placeholder="${page.i18n().lookup("patient.pt.form.therapist.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            @if(validation.hasError("therapistName"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="therapistName">${validation.getError("therapistName")}</span>
            @endif
        </label>

        <div class="flex flex-col gap-1.5" data-pt-relief-group>
            <input type="hidden" name="reliefOutcome" value="${selectedOutcome}" data-pt-outcome-input>
            <input type="hidden" name="reliefPercent" value="${percentVal}" data-pt-percent-input>
            <div class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.relief.label")}</span>
                <span class="font-label text-label-sm tabular-nums text-light-on-surface-variant" data-pt-relief-readout>${readoutText}</span>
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
            @if(isImproved)
                <input
                    id="new-pt-pct"
                    type="range"
                    min="5"
                    max="100"
                    step="5"
                    value="${!percentVal.isBlank() ? percentVal : "5"}"
                    aria-label="${page.i18n().lookup("patient.pt.relief.label")}"
                    data-pt-relief-slider
                    class="w-full accent-light-secondary"
                >
            @else
                <input
                    id="new-pt-pct"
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
            @if(validation.hasError("reliefOutcome"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="reliefOutcome">${validation.getError("reliefOutcome")}</span>
            @endif
            @if(validation.hasError("reliefPercent"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="reliefPercent">${validation.getError("reliefPercent")}</span>
            @endif
        </div>

        <button
            type="submit"
            data-submit-btn
            class="w-full inline-flex items-center justify-center gap-1.5 py-2 px-4 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
        >
            @template.components.buttonSpinner()
            <span>${page.i18n().lookup("patient.pt.form.save")}</span>
        </button>
    </form>
</section>
