package edu.jefferson.spine.web;

import edu.jefferson.spine.painmanagement.PainManagementManualVisitEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitInput;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;

/**
 * String-backed MVC form backing bean for creating and editing local outside Pain Management
 * visits.
 *
 * <p><strong>Data Provenance:</strong> Request-scoped user form input validated prior to persisting
 * to local PostgreSQL table {@code pain_management_manual_visits}. Using string fields guarantees
 * malformed dates or times produce HTTP {@code 422} inline validation errors instead of raw
 * framework binding failures.
 */
public final class PainManagementManualVisitForm {

    private static final DateTimeFormatter TIME_INPUT_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern MINUTE_PRECISION_TIME_PATTERN = Pattern.compile("^\\d{2}:\\d{2}$");

    private @Nullable String visitDate;
    private @Nullable String visitTime;
    private @Nullable String clinicName;
    private @Nullable String specialistName;
    private @Nullable String notes;

    /** Creates an empty form instance for Spring MVC data binding. */
    public PainManagementManualVisitForm() {}

    /**
     * Returns a fresh form with {@code visitDate} defaulted to clinic-local today and all other
     * fields blank.
     *
     * @param today clinic-local current date
     * @return pre-initialized {@link PainManagementManualVisitForm}
     */
    public static PainManagementManualVisitForm blankWithDate(LocalDate today) {
        PainManagementManualVisitForm form = new PainManagementManualVisitForm();
        form.setVisitDate(today.toString());
        return form;
    }

    /**
     * Populates a form for inline editing of an existing owned manual outside Pain Management
     * visit.
     *
     * @param entity owned {@link PainManagementManualVisitEntity}
     * @return populated {@link PainManagementManualVisitForm}
     */
    public static PainManagementManualVisitForm fromEntity(PainManagementManualVisitEntity entity) {
        PainManagementManualVisitForm form = new PainManagementManualVisitForm();
        form.setVisitDate(entity.getVisitDate().toString());
        LocalTime time = entity.getVisitTime();
        form.setVisitTime(time != null ? TIME_INPUT_FORMAT.format(time) : null);
        form.setClinicName(entity.getClinicName());
        form.setSpecialistName(entity.getSpecialistName());
        form.setNotes(entity.getNotes());
        return form;
    }

    /**
     * Validates all form fields against the single date window {@code [minDate, maxDate]},
     * optional ISO time format, required trimmed clinic name, and length caps, recording any errors
     * into {@code bindingResult}.
     *
     * <p><strong>Preconditions:</strong> {@code minDate} and {@code maxDate} must come from
     * {@code PainVisitService} in the clinic timezone.
     *
     * @param minDate inclusive lower bound ({@code today - 730 days})
     * @param maxDate inclusive upper bound ({@code today + 365 days})
     * @param bindingResult Spring MVC binding result receiving field errors
     * @return validated {@link PainManagementManualVisitInput}, or {@code null} when any field fails
     */
    public @Nullable PainManagementManualVisitInput validateAndConvert(
            LocalDate minDate, LocalDate maxDate, BindingResult bindingResult) {
        LocalDate parsedDate = validateVisitDate(minDate, maxDate, bindingResult);
        LocalTime parsedTime = validateVisitTime(bindingResult);
        String trimmedClinic = validateClinicName(bindingResult);
        String trimmedSpecialist = validateOptionalLength(
                specialistName,
                "specialistName",
                PainManagementManualVisitInput.MAX_SPECIALIST_LENGTH,
                "Specialist or provider",
                bindingResult);
        String trimmedNotes = validateOptionalLength(
                notes, "notes", PainManagementManualVisitInput.MAX_NOTES_LENGTH, "Visit focus or notes", bindingResult);

        if (bindingResult.hasErrors() || parsedDate == null || trimmedClinic == null) {
            return null;
        }
        return new PainManagementManualVisitInput(
                parsedDate, parsedTime, trimmedClinic, trimmedSpecialist, trimmedNotes);
    }

    private @Nullable LocalDate validateVisitDate(LocalDate minDate, LocalDate maxDate, BindingResult bindingResult) {
        if (visitDate == null || visitDate.isBlank()) {
            bindingResult.rejectValue("visitDate", "required", "Visit date is required.");
            return null;
        }
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(visitDate.strip());
        } catch (DateTimeParseException ex) {
            bindingResult.rejectValue("visitDate", "invalid", "Enter a valid visit date (YYYY-MM-DD).");
            return null;
        }
        if (parsed.isBefore(minDate) || parsed.isAfter(maxDate)) {
            bindingResult.rejectValue(
                    "visitDate", "range", "Visit date must be between " + minDate + " and " + maxDate + ".");
            return null;
        }
        return parsed;
    }

    private @Nullable LocalTime validateVisitTime(BindingResult bindingResult) {
        if (visitTime == null || visitTime.isBlank()) {
            return null;
        }
        String stripped = visitTime.strip();
        if (!MINUTE_PRECISION_TIME_PATTERN.matcher(stripped).matches()) {
            bindingResult.rejectValue("visitTime", "invalid", "Enter a valid time (HH:MM) or leave blank.");
            return null;
        }
        try {
            return LocalTime.parse(stripped);
        } catch (DateTimeParseException ex) {
            bindingResult.rejectValue("visitTime", "invalid", "Enter a valid time (HH:MM) or leave blank.");
            return null;
        }
    }

    private @Nullable String validateClinicName(BindingResult bindingResult) {
        if (clinicName == null || clinicName.isBlank()) {
            bindingResult.rejectValue("clinicName", "required", "Pain clinic or location is required.");
            return null;
        }
        String stripped = clinicName.strip();
        if (stripped.length() > PainManagementManualVisitInput.MAX_CLINIC_LENGTH) {
            bindingResult.rejectValue(
                    "clinicName",
                    "maxLength",
                    "Pain clinic or location must be " + PainManagementManualVisitInput.MAX_CLINIC_LENGTH
                            + " characters or fewer.");
            return null;
        }
        return stripped;
    }

    private static @Nullable String validateOptionalLength(
            @Nullable String raw, String field, int maxLength, String label, BindingResult bindingResult) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String stripped = raw.strip();
        if (stripped.length() > maxLength) {
            bindingResult.rejectValue(field, "maxLength", label + " must be " + maxLength + " characters or fewer.");
            return null;
        }
        return stripped;
    }

    public @Nullable String getVisitDate() {
        return visitDate;
    }

    public void setVisitDate(@Nullable String visitDate) {
        this.visitDate = visitDate;
    }

    public @Nullable String getVisitTime() {
        return visitTime;
    }

    public void setVisitTime(@Nullable String visitTime) {
        this.visitTime = visitTime;
    }

    public @Nullable String getClinicName() {
        return clinicName;
    }

    public void setClinicName(@Nullable String clinicName) {
        this.clinicName = clinicName;
    }

    public @Nullable String getSpecialistName() {
        return specialistName;
    }

    public void setSpecialistName(@Nullable String specialistName) {
        this.specialistName = specialistName;
    }

    public @Nullable String getNotes() {
        return notes;
    }

    public void setNotes(@Nullable String notes) {
        this.notes = notes;
    }
}
