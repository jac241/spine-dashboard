package edu.jefferson.spine.web;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionEntity;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionInput;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;

/**
 * String-backed MVC form backing bean for creating and editing local manual Physical Therapy
 * sessions.
 *
 * <p><strong>Data Provenance:</strong> Request-scoped user form input validated prior to persisting
 * to local PostgreSQL table {@code physical_therapy_manual_sessions}. Using string fields guarantees malformed
 * dates, numbers, or enum names produce HTTP {@code 422} inline validation errors instead of raw
 * framework binding failures.
 */
public final class PhysicalTherapyManualSessionForm {

    private @Nullable String visitDate;
    private @Nullable String modality;
    private @Nullable String clinicName;
    private @Nullable String therapistName;
    private @Nullable String reliefOutcome;
    private @Nullable String reliefPercent;

    /** Creates an empty form instance for Spring MVC data binding. */
    public PhysicalTherapyManualSessionForm() {}

    /**
     * Returns a fresh form with only {@code visitDate} defaulted to clinic-local today and all
     * other fields blank/unselected.
     *
     * @param today clinic-local current date
     * @return pre-initialized {@link PhysicalTherapyManualSessionForm}
     */
    public static PhysicalTherapyManualSessionForm blankWithDate(LocalDate today) {
        PhysicalTherapyManualSessionForm form = new PhysicalTherapyManualSessionForm();
        form.setVisitDate(today.toString());
        return form;
    }

    /**
     * Populates a form for inline editing of an existing owned manual PT session.
     *
     * @param entity owned {@link PhysicalTherapyManualSessionEntity}
     * @return populated {@link PhysicalTherapyManualSessionForm}
     */
    public static PhysicalTherapyManualSessionForm fromEntity(PhysicalTherapyManualSessionEntity entity) {
        PhysicalTherapyManualSessionForm form = new PhysicalTherapyManualSessionForm();
        form.setVisitDate(entity.getVisitDate().toString());
        form.setModality(entity.getModality().name());
        form.setClinicName(entity.getClinicName());
        form.setTherapistName(entity.getTherapistName());
        form.setReliefOutcome(entity.getReliefOutcome().name());
        form.setReliefPercent(Short.toString(entity.getReliefPercent()));
        return form;
    }

    /**
     * Validates all form fields against the closed 8-value {@link PhysicalTherapyModality} enum, the shared
     * lookback date window, length caps, and outcome/percentage coupling rules, recording any errors
     * into {@code bindingResult}.
     *
     * <p><strong>Preconditions:</strong> {@code minDate} and {@code maxDate} must come from
     * {@code PhysicalTherapyService} in the clinic timezone.
     *
     * @param minDate inclusive lower bound ({@code today - lookbackDays})
     * @param maxDate inclusive upper bound ({@code today})
     * @param lookbackDays configured lookback window length for clear error copy
     * @param bindingResult Spring MVC binding result receiving field errors
     * @return validated {@link PhysicalTherapyManualSessionInput}, or {@code null} when any field fails
     */
    public @Nullable PhysicalTherapyManualSessionInput validateAndConvert(
            LocalDate minDate, LocalDate maxDate, int lookbackDays, BindingResult bindingResult) {
        LocalDate parsedDate = validateVisitDate(minDate, maxDate, lookbackDays, bindingResult);
        PhysicalTherapyModality parsedModality = validateModality(bindingResult);
        String trimmedClinic = FormValidationSupport.validateRequiredLength(
                clinicName,
                "clinicName",
                PhysicalTherapyManualSessionInput.MAX_CLINIC_LENGTH,
                "PT clinic or location",
                bindingResult);
        String trimmedTherapist = FormValidationSupport.validateOptionalLength(
                therapistName,
                "therapistName",
                PhysicalTherapyManualSessionInput.MAX_THERAPIST_LENGTH,
                "Therapist name",
                bindingResult);
        PhysicalTherapyReliefRating rating =
                PhysicalTherapyReliefRatingForm.validatePair(reliefOutcome, reliefPercent, bindingResult);

        if (bindingResult.hasErrors()
                || parsedDate == null
                || parsedModality == null
                || trimmedClinic == null
                || rating == null) {
            return null;
        }
        return new PhysicalTherapyManualSessionInput(
                parsedDate, parsedModality, trimmedClinic, trimmedTherapist, rating);
    }

    private @Nullable LocalDate validateVisitDate(
            LocalDate minDate, LocalDate maxDate, int lookbackDays, BindingResult bindingResult) {
        LocalDate parsed =
                FormValidationSupport.validateRequiredDate(visitDate, "visitDate", "Visit date", bindingResult);
        if (parsed == null) {
            return null;
        }
        if (parsed.isAfter(maxDate)) {
            bindingResult.rejectValue("visitDate", "future", "Visit date cannot be in the future.");
            return null;
        }
        if (parsed.isBefore(minDate)) {
            bindingResult.rejectValue(
                    "visitDate", "range", "Visit date must be within the last " + lookbackDays + " days.");
            return null;
        }
        return parsed;
    }

    private @Nullable PhysicalTherapyModality validateModality(BindingResult bindingResult) {
        if (modality == null || modality.isBlank()) {
            bindingResult.rejectValue("modality", "required", "Please select a PT modality.");
            return null;
        }
        return PhysicalTherapyModality.fromName(modality).orElseGet(() -> {
            bindingResult.rejectValue("modality", "invalid", "Please choose one of the listed PT modalities.");
            return null;
        });
    }

    public @Nullable String getVisitDate() {
        return visitDate;
    }

    public void setVisitDate(@Nullable String visitDate) {
        this.visitDate = visitDate;
    }

    public @Nullable String getModality() {
        return modality;
    }

    public void setModality(@Nullable String modality) {
        this.modality = modality;
    }

    public @Nullable String getClinicName() {
        return clinicName;
    }

    public void setClinicName(@Nullable String clinicName) {
        this.clinicName = clinicName;
    }

    public @Nullable String getTherapistName() {
        return therapistName;
    }

    public void setTherapistName(@Nullable String therapistName) {
        this.therapistName = therapistName;
    }

    public @Nullable String getReliefOutcome() {
        return reliefOutcome;
    }

    public void setReliefOutcome(@Nullable String reliefOutcome) {
        this.reliefOutcome = reliefOutcome;
    }

    public @Nullable String getReliefPercent() {
        return reliefPercent;
    }

    public void setReliefPercent(@Nullable String reliefPercent) {
        this.reliefPercent = reliefPercent;
    }

    /**
     * Convenience helper exposing whether the form currently selects {@code IMPROVED}.
     *
     * @return {@code true} when {@code reliefOutcome} equals {@code IMPROVED}
     */
    public boolean isImprovedSelected() {
        return PhysicalTherapyReliefOutcome.fromName(reliefOutcome)
                .map(outcome -> outcome == PhysicalTherapyReliefOutcome.IMPROVED)
                .orElse(false);
    }
}
