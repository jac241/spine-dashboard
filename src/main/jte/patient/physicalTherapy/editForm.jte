@import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PhysicalTherapyManualSessionForm
@import edu.jefferson.spine.web.ValidationHelper
@import java.util.List
@import java.util.UUID

@param PageContext page
@param UUID sessionId
@param PhysicalTherapyManualSessionForm form
@param ValidationHelper validation
@param String minVisitDateIso
@param String maxVisitDateIso
@param List<PhysicalTherapyModality> modalities

!{String selectedOutcome = form.getReliefOutcome() != null ? form.getReliefOutcome() : "";}
!{boolean isImproved = "IMPROVED".equals(selectedOutcome);}
!{boolean isNoChange = "NO_CHANGE".equals(selectedOutcome);}
!{boolean isWorse = "WORSE".equals(selectedOutcome);}
!{String percentVal = form.getReliefPercent() != null ? form.getReliefPercent() : "0";}
!{String readoutText = isImproved ? percentVal + "% better" : (isNoChange ? "0% change" : (isWorse ? "Worse" : page.i18n().lookup("patient.pt.relief.not_rated")));}
!{String activeBtnClass = "bg-light-secondary text-light-on-secondary border-light-secondary";}
!{String inactiveBtnClass = "bg-light-surface text-light-on-surface-variant border-light-outline-variant";}

<article id="edit-pt-form-${sessionId.toString()}" class="bg-light-surface border border-light-secondary rounded-md p-4 flex flex-col gap-3" data-pt-edit-form>
    <header class="flex items-center justify-between gap-2">
        <h3 class="font-headline text-title-md text-light-primary">${page.i18n().lookup("patient.pt.form.edit_heading")}</h3>
        <span class="px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">${page.i18n().lookup("patient.pt.source.manual")}</span>
    </header>

    <form
        method="post"
        action="/patient/physical-therapy/sessions/${sessionId.toString()}"
        hx-patch="/patient/physical-therapy/sessions/${sessionId.toString()}"
        hx-target="#pt-sessions"
        hx-swap="innerHTML"
        hx-disabled-elt="find button[type='submit']"
        class="flex flex-col gap-3"
        novalidate
    >
        @template.components.csrfHiddenInput(csrf = page.csrf())
        <input type="hidden" name="_method" value="PATCH">

        <label class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.modality")}</span>
            <select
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
            <label class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pt.form.location")}</label>
            <input
                name="clinicName"
                type="text"
                maxlength="255"
                autocomplete="off"
                data-pt-location-input
                value="${form.getClinicName() != null ? form.getClinicName() : ""}"
                placeholder="${page.i18n().lookup("patient.pt.form.location.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            <div
                role="listbox"
                aria-label="${page.i18n().lookup("patient.pt.form.locations_heading")}"
                data-pt-location-dropdown
                class="hidden absolute left-0 right-0 top-full mt-1 z-20 max-h-56 overflow-y-auto rounded border border-light-outline-variant bg-light-surface shadow-md divide-y divide-light-outline-variant"
            ></div>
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
                    type="range"
                    min="5"
                    max="100"
                    step="5"
                    value="${percentVal}"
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
            @if(validation.hasError("reliefOutcome"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="reliefOutcome">${validation.getError("reliefOutcome")}</span>
            @endif
            @if(validation.hasError("reliefPercent"))
                <span class="font-label text-label-sm text-light-error" data-pt-error="reliefPercent">${validation.getError("reliefPercent")}</span>
            @endif
        </div>

        <div class="flex items-center gap-2 pt-1">
            <button
                type="submit"
                data-submit-btn
                class="flex-1 inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
            >
                @template.components.buttonSpinner()
                <span>${page.i18n().lookup("patient.pt.form.save_changes")}</span>
            </button>
            <button
                type="button"
                hx-get="/patient/physical-therapy/sessions"
                hx-target="#pt-sessions"
                hx-swap="innerHTML"
                hx-disabled-elt="this"
                class="inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-md hover:bg-light-surface-container-low disabled:opacity-60 disabled:cursor-not-allowed"
            >
                @template.components.buttonSpinner()
                <span>${page.i18n().lookup("patient.pt.form.cancel")}</span>
            </button>
        </div>
    </form>
</article>
