@import edu.jefferson.spine.painmanagement.PainProcedureType
@import edu.jefferson.spine.painmanagement.PainReliefDurationUnit
@import edu.jefferson.spine.painmanagement.PainReliefLevel
@import edu.jefferson.spine.painmanagement.SpinalLaterality
@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PainManagementManualProcedureForm
@import edu.jefferson.spine.web.ValidationHelper
@import java.util.UUID

@param PageContext page
@param UUID procedureId = null
@param PainManagementManualProcedureForm form
@param ValidationHelper validation
@param String minProcedureDateIso
@param String maxProcedureDateIso

!{boolean isEdit = procedureId != null;}
!{String formSectionId = isEdit ? "edit-pain-procedure-form-" + procedureId.toString() : "new-pain-procedure-form";}
!{String actionUrl = isEdit ? "/patient/pain-management/procedures/" + procedureId.toString() : "/patient/pain-management/procedures";}
!{String typeInputId = isEdit ? "edit-pain-procedure-type-" + procedureId.toString() : "new-pain-procedure-type";}
!{String spinalInputId = isEdit ? "edit-pain-procedure-spinal-" + procedureId.toString() : "new-pain-procedure-spinal";}
!{String spinalListboxId = isEdit ? "edit-pain-procedure-spinal-listbox-" + procedureId.toString() : "new-pain-procedure-spinal-listbox";}
!{String lateralityInputId = isEdit ? "edit-pain-procedure-laterality-" + procedureId.toString() : "new-pain-procedure-laterality";}
!{String dateInputId = isEdit ? "edit-pain-procedure-date-" + procedureId.toString() : "new-pain-procedure-date";}
!{String durationValueInputId = isEdit ? "edit-pain-procedure-duration-value-" + procedureId.toString() : "new-pain-procedure-duration-value";}
!{String durationUnitInputId = isEdit ? "edit-pain-procedure-duration-unit-" + procedureId.toString() : "new-pain-procedure-duration-unit";}
!{String clinicInputId = isEdit ? "edit-pain-procedure-clinic-" + procedureId.toString() : "new-pain-procedure-clinic";}
!{String clinicListboxId = isEdit ? "edit-pain-procedure-clinic-listbox-" + procedureId.toString() : "new-pain-procedure-clinic-listbox";}
!{String performerInputId = isEdit ? "edit-pain-procedure-performer-" + procedureId.toString() : "new-pain-procedure-performer";}
!{boolean isNoRelief = PainReliefLevel.NO_RELIEF.name().equals(form.getReliefLevel());}
!{String currentDurationMode = form.getReliefDurationMode() != null && !form.getReliefDurationMode().isBlank() ? form.getReliefDurationMode() : PainManagementManualProcedureForm.DURATION_MODE_NOT_SURE;}
!{boolean isWoreOff = !isNoRelief && PainManagementManualProcedureForm.DURATION_MODE_WORE_OFF.equals(currentDurationMode);}
!{String maxDurationValue = PainReliefDurationUnit.WEEKS.name().equals(form.getReliefDurationUnit()) ? "104" : (PainReliefDurationUnit.MONTHS.name().equals(form.getReliefDurationUnit()) ? "120" : "365");}
!{String[] quickChips = new String[]{"L4\u2013L5", "L5\u2013S1", "L3\u2013L4", "C5\u2013C6", "C6\u2013C7", "Lower back", "Neck"};}

<article id="${formSectionId}" class="bg-light-surface border border-light-secondary rounded-md p-4 flex flex-col gap-3" data-pain-procedure-form="${isEdit ? "edit" : "create"}">
    <header class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2 min-w-0">
            <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">vaccines</span>
            <h3 class="font-headline text-title-md text-light-primary truncate">
                ${isEdit ? page.i18n().lookup("patient.pain.procedures.form.edit_heading") : page.i18n().lookup("patient.pain.procedures.form.heading")}
            </h3>
        </div>
        <span class="px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">
            ${page.i18n().lookup("patient.pain.procedures.source.manual")}
        </span>
    </header>

    @if(!isEdit)
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.note")}</p>
    @endif

    <form
        method="post"
        action="${actionUrl}"
        hx-post="${isEdit ? null : actionUrl}"
        hx-patch="${isEdit ? actionUrl : null}"
        hx-target="#pain-procedures"
        hx-swap="innerHTML"
        hx-disabled-elt="find button[type='submit']"
        class="flex flex-col gap-3"
        data-pain-procedure-form-el
        novalidate
    >
        @template.components.csrfHiddenInput(csrf = page.csrf())
        @if(isEdit)
            <input type="hidden" name="_method" value="PATCH">
        @endif

        <label for="${typeInputId}" class="flex flex-col gap-1">
            <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.type")}</span>
            <select
                id="${typeInputId}"
                name="procedureType"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
                <option value="">${page.i18n().lookup("patient.pain.procedures.form.type.placeholder")}</option>
                @for(PainProcedureType type : PainProcedureType.values())
                    <option value="${type.name()}" selected="${type.name().equals(form.getProcedureType())}">${page.i18n().lookup(type.messageKey())}</option>
                @endfor
            </select>
            @if(validation.hasError("procedureType"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="procedureType">${validation.getError("procedureType")}</span>
            @endif
        </label>

        <div class="flex flex-col gap-1.5" data-pain-spinal-wrapper>
            <label for="${spinalInputId}" class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.spinal_level")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
            </label>
            <div class="relative">
                <input
                    id="${spinalInputId}"
                    name="spinalLevel"
                    type="text"
                    maxlength="64"
                    autocomplete="off"
                    role="combobox"
                    aria-autocomplete="list"
                    aria-expanded="false"
                    aria-controls="${spinalListboxId}"
                    data-pain-spinal-input
                    value="${form.getSpinalLevel() != null ? form.getSpinalLevel() : ""}"
                    placeholder="${page.i18n().lookup("patient.pain.procedures.form.spinal_level.placeholder")}"
                    class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
                >
                <div
                    id="${spinalListboxId}"
                    role="listbox"
                    aria-label="${page.i18n().lookup("patient.pain.procedures.form.spinal_level")}"
                    data-pain-spinal-dropdown
                    class="hidden absolute left-0 right-0 top-full mt-1 z-20 max-h-48 overflow-y-auto rounded border border-light-outline-variant bg-light-surface shadow-md divide-y divide-light-outline-variant"
                ></div>
            </div>
            <div class="flex flex-wrap gap-1.5" role="group" aria-label="${page.i18n().lookup("patient.pain.procedures.form.spinal_level.chips_label")}">
                @for(String chip : quickChips)
                    <button
                        type="button"
                        data-pain-spinal-chip
                        data-spinal-value="${chip}"
                        aria-pressed="false"
                        class="px-2 py-0.5 rounded-full border border-light-outline-variant bg-light-surface-container-low text-light-on-surface font-label text-label-sm hover:bg-light-surface-container transition-colors duration-state-change"
                    >
                        ${chip}
                    </button>
                @endfor
            </div>
            @if(validation.hasError("spinalLevel"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="spinalLevel">${validation.getError("spinalLevel")}</span>
            @endif
        </div>

        <div class="grid grid-cols-2 gap-2">
            <label for="${dateInputId}" class="flex flex-col gap-1">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.date")}</span>
                <input
                    id="${dateInputId}"
                    name="procedureDate"
                    type="date"
                    min="${minProcedureDateIso}"
                    max="${maxProcedureDateIso}"
                    value="${form.getProcedureDate() != null ? form.getProcedureDate() : ""}"
                    class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm tabular-nums text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
                >
                @if(validation.hasError("procedureDate"))
                    <span class="font-label text-label-sm text-light-error" data-pain-error="procedureDate">${validation.getError("procedureDate")}</span>
                @endif
            </label>

            <label for="${lateralityInputId}" class="flex flex-col gap-1">
                <span class="flex items-center justify-between gap-1">
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.laterality")}</span>
                    <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
                </span>
                <select
                    id="${lateralityInputId}"
                    name="laterality"
                    class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
                >
                    <option value="">${page.i18n().lookup("patient.pain.procedures.laterality.unspecified")}</option>
                    @for(SpinalLaterality side : SpinalLaterality.values())
                        <option value="${side.name()}" selected="${side.name().equals(form.getLaterality())}">${page.i18n().lookup(side.messageKey())}</option>
                    @endfor
                </select>
                @if(validation.hasError("laterality"))
                    <span class="font-label text-label-sm text-light-error" data-pain-error="laterality">${validation.getError("laterality")}</span>
                @endif
            </label>
        </div>

        <fieldset class="flex flex-col gap-1.5">
            <legend class="font-label text-label-sm text-light-on-surface-variant mb-1">${page.i18n().lookup("patient.pain.procedures.form.relief")}</legend>
            <div class="grid grid-cols-2 gap-1.5">
                @for(PainReliefLevel level : PainReliefLevel.values())
                    !{String radioId = (isEdit ? "edit-pain-procedure-relief-" + procedureId.toString() : "new-pain-procedure-relief") + "-" + level.name().toLowerCase(java.util.Locale.ROOT);}
                    <label for="${radioId}" class="cursor-pointer">
                        <input
                            id="${radioId}"
                            type="radio"
                            name="reliefLevel"
                            value="${level.name()}"
                            checked="${level.name().equals(form.getReliefLevel())}"
                            data-pain-relief-radio
                            class="sr-only peer"
                        >
                        <span class="block text-center py-1.5 px-2 rounded border border-light-outline-variant bg-light-surface text-light-on-surface font-label text-label-sm transition-colors duration-state-change peer-checked:border-light-secondary peer-checked:bg-light-secondary peer-checked:text-light-on-secondary peer-focus-visible:ring-2 peer-focus-visible:ring-light-secondary">
                            ${page.i18n().lookup(level.messageKey())}
                        </span>
                    </label>
                @endfor
            </div>
            @if(validation.hasError("reliefLevel"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="reliefLevel">${validation.getError("reliefLevel")}</span>
            @endif
        </fieldset>

        <fieldset
            class="flex flex-col gap-2 p-3 rounded border border-light-outline-variant bg-light-surface-container-low disabled:opacity-60"
            data-pain-duration-fieldset
            disabled="${isNoRelief}"
        >
            <legend class="font-label text-label-sm text-light-on-surface-variant px-1">${page.i18n().lookup("patient.pain.procedures.form.duration")}</legend>
            <div class="flex flex-col gap-1.5">
                <label class="inline-flex items-center gap-2 font-body text-body-md text-light-on-surface cursor-pointer">
                    <input
                        type="radio"
                        name="reliefDurationMode"
                        value="${PainManagementManualProcedureForm.DURATION_MODE_STILL_ACTIVE}"
                        checked="${!isNoRelief && PainManagementManualProcedureForm.DURATION_MODE_STILL_ACTIVE.equals(currentDurationMode)}"
                        data-pain-duration-mode
                        class="text-light-secondary focus:ring-light-secondary"
                    >
                    <span>${page.i18n().lookup("patient.pain.procedures.duration.still_active")}</span>
                </label>

                <div class="flex flex-col gap-1.5">
                    <label class="inline-flex items-center gap-2 font-body text-body-md text-light-on-surface cursor-pointer">
                        <input
                            type="radio"
                            name="reliefDurationMode"
                            value="${PainManagementManualProcedureForm.DURATION_MODE_WORE_OFF}"
                            checked="${isWoreOff}"
                            data-pain-duration-mode
                            class="text-light-secondary focus:ring-light-secondary"
                        >
                        <span>${page.i18n().lookup("patient.pain.procedures.duration.wore_off")}</span>
                    </label>
                    <div class="grid grid-cols-2 gap-2 pl-6">
                        <label for="${durationValueInputId}" class="sr-only">${page.i18n().lookup("patient.pain.procedures.duration.value_label")}</label>
                        <input
                            id="${durationValueInputId}"
                            name="reliefDurationValue"
                            type="number"
                            min="1"
                            max="${maxDurationValue}"
                            inputmode="numeric"
                            data-pain-duration-value
                            disabled="${!isWoreOff}"
                            value="${form.getReliefDurationValue() != null ? form.getReliefDurationValue() : ""}"
                            placeholder="${page.i18n().lookup("patient.pain.procedures.duration.value_placeholder")}"
                            class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm tabular-nums text-light-on-surface focus:border-light-secondary focus:ring-light-secondary disabled:bg-light-surface-container disabled:cursor-not-allowed"
                        >
                        <label for="${durationUnitInputId}" class="sr-only">${page.i18n().lookup("patient.pain.procedures.duration.unit_label")}</label>
                        <select
                            id="${durationUnitInputId}"
                            name="reliefDurationUnit"
                            data-pain-duration-unit
                            disabled="${!isWoreOff}"
                            class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm text-light-on-surface focus:border-light-secondary focus:ring-light-secondary disabled:bg-light-surface-container disabled:cursor-not-allowed"
                        >
                            <option value="">${page.i18n().lookup("patient.pain.procedures.duration.unit_placeholder")}</option>
                            @for(PainReliefDurationUnit unit : PainReliefDurationUnit.values())
                                <option value="${unit.name()}" selected="${unit.name().equals(form.getReliefDurationUnit())}">${page.i18n().lookup(unit.messageKey())}</option>
                            @endfor
                        </select>
                    </div>
                </div>

                <label class="inline-flex items-center gap-2 font-body text-body-md text-light-on-surface cursor-pointer">
                    <input
                        type="radio"
                        name="reliefDurationMode"
                        value="${PainManagementManualProcedureForm.DURATION_MODE_NOT_SURE}"
                        checked="${isNoRelief || PainManagementManualProcedureForm.DURATION_MODE_NOT_SURE.equals(currentDurationMode)}"
                        data-pain-duration-mode
                        class="text-light-secondary focus:ring-light-secondary"
                    >
                    <span>${page.i18n().lookup("patient.pain.procedures.duration.not_sure")}</span>
                </label>
            </div>
            @if(validation.hasError("reliefDurationMode"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="reliefDurationMode">${validation.getError("reliefDurationMode")}</span>
            @endif
            @if(validation.hasError("reliefDurationValue"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="reliefDurationValue">${validation.getError("reliefDurationValue")}</span>
            @endif
            @if(validation.hasError("reliefDurationUnit"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="reliefDurationUnit">${validation.getError("reliefDurationUnit")}</span>
            @endif
        </fieldset>

        <div class="relative flex flex-col gap-1" data-pain-clinic-wrapper data-pain-clinic-store-id="pain-procedure-clinic-suggestions-store">
            <label for="${clinicInputId}" class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.clinic")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
            </label>
            <input
                id="${clinicInputId}"
                name="clinicName"
                type="text"
                maxlength="255"
                autocomplete="off"
                role="combobox"
                aria-autocomplete="list"
                aria-expanded="false"
                aria-controls="${clinicListboxId}"
                data-pain-clinic-input
                value="${form.getClinicName() != null ? form.getClinicName() : ""}"
                placeholder="${page.i18n().lookup("patient.pain.form.clinic.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            <div
                id="${clinicListboxId}"
                role="listbox"
                aria-label="${page.i18n().lookup("patient.pain.form.clinics_heading")}"
                data-pain-clinic-dropdown
                class="hidden absolute left-0 right-0 top-full mt-1 z-20 max-h-56 overflow-y-auto rounded border border-light-outline-variant bg-light-surface shadow-md divide-y divide-light-outline-variant"
            ></div>
            @if(validation.hasError("clinicName"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="clinicName">${validation.getError("clinicName")}</span>
            @endif
        </div>

        <label for="${performerInputId}" class="flex flex-col gap-1">
            <span class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.procedures.form.performer")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
            </span>
            <input
                id="${performerInputId}"
                name="performerName"
                type="text"
                maxlength="255"
                data-pain-specialist-input
                value="${form.getPerformerName() != null ? form.getPerformerName() : ""}"
                placeholder="${page.i18n().lookup("patient.pain.procedures.form.performer.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            @if(validation.hasError("performerName"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="performerName">${validation.getError("performerName")}</span>
            @endif
        </label>

        <div class="flex items-center gap-2 pt-1">
            <button
                type="submit"
                data-submit-btn
                class="flex-1 inline-flex items-center justify-center gap-1.5 py-2 px-4 rounded bg-light-primary text-light-on-primary font-label text-label-md hover:bg-light-tertiary transition-colors duration-state-change disabled:opacity-60 disabled:cursor-not-allowed"
            >
                @template.components.buttonSpinner()
                <span>${page.i18n().lookup("patient.pain.form.save")}</span>
            </button>
            @if(isEdit)
                <button
                    type="button"
                    hx-get="/patient/pain-management/procedures/${procedureId.toString()}"
                    hx-target="#edit-pain-procedure-form-${procedureId.toString()}"
                    hx-swap="outerHTML"
                    hx-disabled-elt="this"
                    class="inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-md hover:bg-light-surface-container-low disabled:opacity-60 disabled:cursor-not-allowed"
                >
                    @template.components.buttonSpinner()
                    <span>${page.i18n().lookup("patient.pain.form.cancel")}</span>
                </button>
            @else
                <button
                    type="button"
                    data-pain-procedure-cancel
                    class="inline-flex items-center justify-center py-2 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-md hover:bg-light-surface-container-low"
                >
                    ${page.i18n().lookup("patient.pain.form.cancel")}
                </button>
            @endif
        </div>
    </form>
</article>
