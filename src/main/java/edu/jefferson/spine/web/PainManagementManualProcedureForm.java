package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureInput;
import edu.jefferson.spine.painmanagement.PainProcedureType;
import edu.jefferson.spine.painmanagement.PainReliefDurationUnit;
import edu.jefferson.spine.painmanagement.PainReliefLevel;
import edu.jefferson.spine.painmanagement.SpinalLaterality;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;

/**
 * String-backed MVC form backing bean for creating and editing local outside spine pain
 * procedures.
 *
 * <p><strong>Data Provenance:</strong> Request-scoped user form input validated prior to persisting
 * to local PostgreSQL table {@code pain_management_manual_procedures}. Using string fields
 * guarantees malformed dates, unknown enum tokens, or non-numeric durations produce HTTP
 * {@code 422} inline validation errors instead of raw framework binding failures.
 */
public final class PainManagementManualProcedureForm {

    /** Duration mode indicating positive relief is still active today. */
    public static final String DURATION_MODE_STILL_ACTIVE = "STILL_ACTIVE";

    /** Duration mode indicating positive relief wore off after a numeric duration and unit. */
    public static final String DURATION_MODE_WORE_OFF = "WORE_OFF";

    /** Duration mode indicating the patient is unsure how long positive relief lasted. */
    public static final String DURATION_MODE_NOT_SURE = "NOT_SURE";

    private @Nullable String procedureType;
    private @Nullable String spinalLevel;
    private @Nullable String laterality;
    private @Nullable String procedureDate;
    private @Nullable String reliefLevel;
    private @Nullable String reliefDurationMode;
    private @Nullable String reliefDurationValue;
    private @Nullable String reliefDurationUnit;
    private @Nullable String clinicName;
    private @Nullable String performerName;

    /** Creates an empty form instance for Spring MVC data binding. */
    public PainManagementManualProcedureForm() {}

    /**
     * Returns a fresh form with {@code procedureDate} defaulted to clinic-local today and
     * {@code reliefDurationMode} defaulted to {@value #DURATION_MODE_NOT_SURE}.
     *
     * @param today clinic-local current date
     * @return pre-initialized {@link PainManagementManualProcedureForm}
     */
    public static PainManagementManualProcedureForm blankWithDate(LocalDate today) {
        PainManagementManualProcedureForm form = new PainManagementManualProcedureForm();
        form.setProcedureDate(today.toString());
        form.setReliefDurationMode(DURATION_MODE_NOT_SURE);
        return form;
    }

    /**
     * Populates a form for inline editing of an existing owned manual outside spine pain procedure.
     *
     * @param entity owned {@link PainManagementManualProcedureEntity}
     * @return populated {@link PainManagementManualProcedureForm}
     */
    public static PainManagementManualProcedureForm fromEntity(PainManagementManualProcedureEntity entity) {
        PainManagementManualProcedureForm form = new PainManagementManualProcedureForm();
        form.setProcedureType(entity.getProcedureType().name());
        form.setSpinalLevel(entity.getSpinalLevel());
        SpinalLaterality lat = entity.getLaterality();
        form.setLaterality(lat != null ? lat.name() : null);
        form.setProcedureDate(entity.getProcedureDate().toString());
        form.setReliefLevel(entity.getReliefLevel().name());
        if (entity.getReliefLevel() == PainReliefLevel.NO_RELIEF) {
            form.setReliefDurationMode(DURATION_MODE_NOT_SURE);
        } else if (entity.isReliefStillActive()) {
            form.setReliefDurationMode(DURATION_MODE_STILL_ACTIVE);
        } else if (entity.getReliefDurationValue() != null && entity.getReliefDurationUnit() != null) {
            form.setReliefDurationMode(DURATION_MODE_WORE_OFF);
            form.setReliefDurationValue(entity.getReliefDurationValue().toString());
            form.setReliefDurationUnit(entity.getReliefDurationUnit().name());
        } else {
            form.setReliefDurationMode(DURATION_MODE_NOT_SURE);
        }
        form.setClinicName(entity.getClinicName());
        form.setPerformerName(entity.getPerformerName());
        return form;
    }

    /**
     * Validates all form fields against the allowed enums, date window {@code [minDate, maxDate]},
     * Unicode-trimmed text length caps, and cross-field relief/duration rules, recording any errors
     * into {@code bindingResult}.
     *
     * <p><strong>Preconditions:</strong> {@code minDate} and {@code maxDate} must come from
     * {@code PainProcedureService} in the clinic timezone.
     *
     * @param minDate inclusive lower bound ({@code 1990-01-01})
     * @param maxDate inclusive upper bound (clinic-local {@code today})
     * @param bindingResult Spring MVC binding result receiving field errors
     * @return validated {@link PainManagementManualProcedureInput}, or {@code null} when any field
     *     fails
     */
    public @Nullable PainManagementManualProcedureInput validateAndConvert(
            LocalDate minDate, LocalDate maxDate, BindingResult bindingResult) {
        PainProcedureType parsedType = validateProcedureType(bindingResult);
        String normalizedSpinal = validateSpinalLevel(bindingResult);
        SpinalLaterality parsedLaterality = validateLaterality(bindingResult);
        LocalDate parsedDate = validateProcedureDate(minDate, maxDate, bindingResult);
        PainReliefLevel parsedRelief = validateReliefLevel(bindingResult);
        DurationResolution duration = validateDuration(parsedRelief, bindingResult);
        String trimmedClinic = validateOptionalLength(
                clinicName,
                "clinicName",
                PainManagementManualProcedureInput.MAX_CLINIC_LENGTH,
                "Clinic or facility",
                bindingResult);
        String trimmedPerformer = validateOptionalLength(
                performerName,
                "performerName",
                PainManagementManualProcedureInput.MAX_PERFORMER_LENGTH,
                "Clinician or provider",
                bindingResult);

        if (bindingResult.hasErrors() || parsedType == null || parsedDate == null || parsedRelief == null) {
            return null;
        }
        return new PainManagementManualProcedureInput(
                parsedType,
                normalizedSpinal,
                parsedLaterality,
                parsedDate,
                parsedRelief,
                duration.stillActive(),
                duration.value(),
                duration.unit(),
                trimmedClinic,
                trimmedPerformer);
    }

    private @Nullable PainProcedureType validateProcedureType(BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(procedureType);
        if (stripped == null) {
            bindingResult.rejectValue("procedureType", "required", "Select a procedure type.");
            return null;
        }
        return PainProcedureType.fromName(stripped).orElseGet(() -> {
            bindingResult.rejectValue("procedureType", "invalid", "Select a valid procedure type.");
            return null;
        });
    }

    private @Nullable String validateSpinalLevel(BindingResult bindingResult) {
        String normalized = PainManagementManualProcedureInput.normalizeSpinalLevel(spinalLevel);
        if (normalized != null && normalized.length() > PainManagementManualProcedureInput.MAX_SPINAL_LEVEL_LENGTH) {
            bindingResult.rejectValue(
                    "spinalLevel",
                    "maxLength",
                    "Spinal level(s) must be " + PainManagementManualProcedureInput.MAX_SPINAL_LEVEL_LENGTH
                            + " characters or fewer.");
            return null;
        }
        return normalized;
    }

    private @Nullable SpinalLaterality validateLaterality(BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(laterality);
        if (stripped == null) {
            return null;
        }
        return SpinalLaterality.fromName(stripped).orElseGet(() -> {
            bindingResult.rejectValue("laterality", "invalid", "Select a valid side or leave as Not specified.");
            return null;
        });
    }

    private @Nullable LocalDate validateProcedureDate(
            LocalDate minDate, LocalDate maxDate, BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(procedureDate);
        if (stripped == null) {
            bindingResult.rejectValue("procedureDate", "required", "Procedure date is required.");
            return null;
        }
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(stripped);
        } catch (DateTimeParseException ex) {
            bindingResult.rejectValue("procedureDate", "invalid", "Enter a valid procedure date (YYYY-MM-DD).");
            return null;
        }
        if (parsed.isBefore(minDate) || parsed.isAfter(maxDate)) {
            bindingResult.rejectValue(
                    "procedureDate", "range", "Procedure date must be between " + minDate + " and " + maxDate + ".");
            return null;
        }
        return parsed;
    }

    private @Nullable PainReliefLevel validateReliefLevel(BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(reliefLevel);
        if (stripped == null) {
            bindingResult.rejectValue("reliefLevel", "required", "Select how much relief it provided.");
            return null;
        }
        return PainReliefLevel.fromName(stripped).orElseGet(() -> {
            bindingResult.rejectValue("reliefLevel", "invalid", "Select a valid relief level.");
            return null;
        });
    }

    private DurationResolution validateDuration(@Nullable PainReliefLevel parsedRelief, BindingResult bindingResult) {
        String rawMode = FhirAppointments.stripToNull(reliefDurationMode);
        String normalizedMode = rawMode != null ? rawMode.toUpperCase(Locale.ROOT) : null;
        String rawValue = FhirAppointments.stripToNull(reliefDurationValue);
        String rawUnit = FhirAppointments.stripToNull(reliefDurationUnit);

        if (parsedRelief == PainReliefLevel.NO_RELIEF) {
            boolean contradictoryMode =
                    DURATION_MODE_STILL_ACTIVE.equals(normalizedMode) || DURATION_MODE_WORE_OFF.equals(normalizedMode);
            if (normalizedMode != null && !DURATION_MODE_NOT_SURE.equals(normalizedMode) && !contradictoryMode) {
                bindingResult.rejectValue("reliefDurationMode", "invalid", "Select a valid duration option.");
            } else if (contradictoryMode || rawValue != null || rawUnit != null) {
                bindingResult.rejectValue(
                        "reliefDurationMode", "invalid", "Duration cannot be recorded when relief is No Relief.");
            }
            return DurationResolution.none();
        }

        if (normalizedMode != null
                && !DURATION_MODE_STILL_ACTIVE.equals(normalizedMode)
                && !DURATION_MODE_WORE_OFF.equals(normalizedMode)
                && !DURATION_MODE_NOT_SURE.equals(normalizedMode)) {
            bindingResult.rejectValue("reliefDurationMode", "invalid", "Select a valid duration option.");
            return DurationResolution.none();
        }

        if (DURATION_MODE_STILL_ACTIVE.equals(normalizedMode)) {
            if (rawValue != null || rawUnit != null) {
                bindingResult.rejectValue(
                        "reliefDurationValue", "invalid", "Leave duration blank when relief is still active.");
            }
            return new DurationResolution(true, null, null);
        }

        if (DURATION_MODE_WORE_OFF.equals(normalizedMode)) {
            Integer parsedValue = null;
            if (rawValue == null) {
                bindingResult.rejectValue("reliefDurationValue", "required", "Enter how long relief lasted.");
            } else {
                try {
                    parsedValue = Integer.parseInt(rawValue);
                } catch (NumberFormatException ex) {
                    bindingResult.rejectValue("reliefDurationValue", "invalid", "Enter a whole number.");
                }
            }
            PainReliefDurationUnit parsedUnit = null;
            if (rawUnit == null) {
                bindingResult.rejectValue("reliefDurationUnit", "required", "Select days, weeks, or months.");
            } else {
                parsedUnit = PainReliefDurationUnit.fromName(rawUnit).orElseGet(() -> {
                    bindingResult.rejectValue("reliefDurationUnit", "invalid", "Select days, weeks, or months.");
                    return null;
                });
            }
            if (parsedValue != null && parsedUnit != null && !parsedUnit.isValidValue(parsedValue)) {
                bindingResult.rejectValue(
                        "reliefDurationValue",
                        "range",
                        "Duration in " + parsedUnit.displayLabel().toLowerCase(Locale.ROOT) + " must be between "
                                + parsedUnit.minValue() + " and " + parsedUnit.maxValue() + ".");
            }
            return new DurationResolution(false, parsedValue, parsedUnit);
        }

        // NOT_SURE or blank mode
        if (rawValue != null || rawUnit != null) {
            bindingResult.rejectValue(
                    "reliefDurationMode", "invalid", "Choose 'Wore off after' to enter a relief duration.");
        }
        return DurationResolution.none();
    }

    private static @Nullable String validateOptionalLength(
            @Nullable String raw, String field, int maxLength, String label, BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return null;
        }
        if (stripped.length() > maxLength) {
            bindingResult.rejectValue(field, "maxLength", label + " must be " + maxLength + " characters or fewer.");
            return null;
        }
        return stripped;
    }

    public @Nullable String getProcedureType() {
        return procedureType;
    }

    public void setProcedureType(@Nullable String procedureType) {
        this.procedureType = procedureType;
    }

    public @Nullable String getSpinalLevel() {
        return spinalLevel;
    }

    public void setSpinalLevel(@Nullable String spinalLevel) {
        this.spinalLevel = spinalLevel;
    }

    public @Nullable String getLaterality() {
        return laterality;
    }

    public void setLaterality(@Nullable String laterality) {
        this.laterality = laterality;
    }

    public @Nullable String getProcedureDate() {
        return procedureDate;
    }

    public void setProcedureDate(@Nullable String procedureDate) {
        this.procedureDate = procedureDate;
    }

    public @Nullable String getReliefLevel() {
        return reliefLevel;
    }

    public void setReliefLevel(@Nullable String reliefLevel) {
        this.reliefLevel = reliefLevel;
    }

    public @Nullable String getReliefDurationMode() {
        return reliefDurationMode;
    }

    public void setReliefDurationMode(@Nullable String reliefDurationMode) {
        this.reliefDurationMode = reliefDurationMode;
    }

    public @Nullable String getReliefDurationValue() {
        return reliefDurationValue;
    }

    public void setReliefDurationValue(@Nullable String reliefDurationValue) {
        this.reliefDurationValue = reliefDurationValue;
    }

    public @Nullable String getReliefDurationUnit() {
        return reliefDurationUnit;
    }

    public void setReliefDurationUnit(@Nullable String reliefDurationUnit) {
        this.reliefDurationUnit = reliefDurationUnit;
    }

    public @Nullable String getClinicName() {
        return clinicName;
    }

    public void setClinicName(@Nullable String clinicName) {
        this.clinicName = clinicName;
    }

    public @Nullable String getPerformerName() {
        return performerName;
    }

    public void setPerformerName(@Nullable String performerName) {
        this.performerName = performerName;
    }

    private record DurationResolution(
            boolean stillActive,
            @Nullable Integer value,
            @Nullable PainReliefDurationUnit unit) {

        static DurationResolution none() {
            return new DurationResolution(false, null, null);
        }
    }
}
