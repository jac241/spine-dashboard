@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.PainManagementManualVisitForm
@import edu.jefferson.spine.web.ValidationHelper
@import java.util.UUID

@param PageContext page
@param UUID visitId = null
@param PainManagementManualVisitForm form
@param ValidationHelper validation
@param String minVisitDateIso
@param String maxVisitDateIso

!{boolean isEdit = visitId != null;}
!{String formSectionId = isEdit ? "edit-pain-visit-form-" + visitId.toString() : "new-pain-visit-form";}
!{String actionUrl = isEdit ? "/patient/pain-management/visits/" + visitId.toString() : "/patient/pain-management/visits";}
!{String dateInputId = isEdit ? "edit-pain-visit-date-" + visitId.toString() : "new-pain-visit-date";}
!{String timeInputId = isEdit ? "edit-pain-visit-time-" + visitId.toString() : "new-pain-visit-time";}
!{String clinicInputId = isEdit ? "edit-pain-visit-clinic-" + visitId.toString() : "new-pain-visit-clinic";}
!{String clinicListboxId = isEdit ? "edit-pain-visit-clinic-listbox-" + visitId.toString() : "new-pain-visit-clinic-listbox";}
!{String specialistInputId = isEdit ? "edit-pain-visit-specialist-" + visitId.toString() : "new-pain-visit-specialist";}
!{String notesInputId = isEdit ? "edit-pain-visit-notes-" + visitId.toString() : "new-pain-visit-notes";}

<article id="${formSectionId}" class="bg-light-surface border border-light-secondary rounded-md p-4 flex flex-col gap-3" data-pain-visit-form="${isEdit ? "edit" : "create"}">
    <header class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2 min-w-0">
            <span class="material-symbols-outlined text-light-secondary text-title-md shrink-0" aria-hidden="true">event_available</span>
            <h3 class="font-headline text-title-md text-light-primary truncate">
                ${isEdit ? page.i18n().lookup("patient.pain.form.edit_heading") : page.i18n().lookup("patient.pain.form.heading")}
            </h3>
        </div>
        <span class="px-2.5 py-0.5 rounded-full bg-light-surface-container text-light-on-surface-variant font-label text-label-sm shrink-0">
            ${page.i18n().lookup("patient.pain.source.outside")}
        </span>
    </header>

    @if(!isEdit)
        <p class="font-body text-body-md text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.note")}</p>
    @endif

    <form
        method="post"
        action="${actionUrl}"
        hx-post="${isEdit ? null : actionUrl}"
        hx-patch="${isEdit ? actionUrl : null}"
        hx-target="#pain-visits"
        hx-swap="innerHTML"
        hx-disabled-elt="find button[type='submit']"
        class="flex flex-col gap-3"
        novalidate
    >
        @template.components.csrfHiddenInput(csrf = page.csrf())
        @if(isEdit)
            <input type="hidden" name="_method" value="PATCH">
        @endif

        <div class="grid grid-cols-2 gap-2">
            <label for="${dateInputId}" class="flex flex-col gap-1">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.date")}</span>
                <input
                    id="${dateInputId}"
                    name="visitDate"
                    type="date"
                    min="${minVisitDateIso}"
                    max="${maxVisitDateIso}"
                    value="${form.getVisitDate() != null ? form.getVisitDate() : ""}"
                    class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm tabular-nums text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
                >
                @if(validation.hasError("visitDate"))
                    <span class="font-label text-label-sm text-light-error" data-pain-error="visitDate">${validation.getError("visitDate")}</span>
                @endif
            </label>

            <label for="${timeInputId}" class="flex flex-col gap-1">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.time")}</span>
                <input
                    id="${timeInputId}"
                    name="visitTime"
                    type="time"
                    value="${form.getVisitTime() != null ? form.getVisitTime() : ""}"
                    class="w-full rounded border-light-outline-variant bg-light-surface font-label text-label-sm tabular-nums text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
                >
                @if(validation.hasError("visitTime"))
                    <span class="font-label text-label-sm text-light-error" data-pain-error="visitTime">${validation.getError("visitTime")}</span>
                @endif
            </label>
        </div>

        <div class="relative flex flex-col gap-1" data-pain-clinic-wrapper>
            <label for="${clinicInputId}" class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.clinic")}</label>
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

        <label for="${specialistInputId}" class="flex flex-col gap-1">
            <span class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.specialist")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
            </span>
            <input
                id="${specialistInputId}"
                name="specialistName"
                type="text"
                maxlength="255"
                data-pain-specialist-input
                value="${form.getSpecialistName() != null ? form.getSpecialistName() : ""}"
                placeholder="${page.i18n().lookup("patient.pain.form.specialist.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            @if(validation.hasError("specialistName"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="specialistName">${validation.getError("specialistName")}</span>
            @endif
        </label>

        <label for="${notesInputId}" class="flex flex-col gap-1">
            <span class="flex items-center justify-between gap-2">
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.notes")}</span>
                <span class="font-label text-label-sm text-light-on-surface-variant">${page.i18n().lookup("patient.pain.form.optional")}</span>
            </span>
            <input
                id="${notesInputId}"
                name="notes"
                type="text"
                maxlength="500"
                value="${form.getNotes() != null ? form.getNotes() : ""}"
                placeholder="${page.i18n().lookup("patient.pain.form.notes.placeholder")}"
                class="w-full rounded border-light-outline-variant bg-light-surface font-body text-body-md text-light-on-surface focus:border-light-secondary focus:ring-light-secondary"
            >
            @if(validation.hasError("notes"))
                <span class="font-label text-label-sm text-light-error" data-pain-error="notes">${validation.getError("notes")}</span>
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
                    hx-get="/patient/pain-management/visits"
                    hx-target="#pain-visits"
                    hx-swap="innerHTML"
                    hx-disabled-elt="this"
                    class="inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-md hover:bg-light-surface-container-low disabled:opacity-60 disabled:cursor-not-allowed"
                >
                    @template.components.buttonSpinner()
                    <span>${page.i18n().lookup("patient.pain.form.cancel")}</span>
                </button>
            @else
                <button
                    type="button"
                    data-pain-visit-cancel
                    class="inline-flex items-center justify-center py-2 px-3 rounded border border-light-outline-variant bg-light-surface text-light-on-surface-variant font-label text-label-md hover:bg-light-surface-container-low"
                >
                    ${page.i18n().lookup("patient.pain.form.cancel")}
                </button>
            @endif
        </div>
    </form>
</article>
