package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;

/**
 * Shared Unicode-aware date and text-length validation helpers reused across manual logging MVC
 * form beans.
 *
 * <p><strong>Data Provenance:</strong> Validates request-scoped user form strings before local
 * PostgreSQL writes using {@link FhirAppointments#stripToNull(String)} so Unicode whitespace
 * (including NBSP {@code U+00A0}) is handled consistently.
 */
final class FormValidationSupport {

    private FormValidationSupport() {}

    /**
     * Parses a required ISO-8601 calendar date ({@code YYYY-MM-DD}), recording a {@code required}
     * or {@code invalid} field error in {@code bindingResult} on failure.
     *
     * @param raw submitted raw date string, or {@code null}
     * @param field form field name for {@link BindingResult}
     * @param label sentence-case display label (for example, {@code "Visit date"})
     * @param bindingResult Spring MVC binding result receiving errors
     * @return parsed {@link LocalDate}, or {@code null} on validation error
     */
    static @Nullable LocalDate validateRequiredDate(
            @Nullable String raw, String field, String label, BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            bindingResult.rejectValue(field, "required", label + " is required.");
            return null;
        }
        try {
            return LocalDate.parse(stripped);
        } catch (DateTimeParseException ex) {
            bindingResult.rejectValue(
                    field, "invalid", "Enter a valid " + label.toLowerCase(Locale.ROOT) + " (YYYY-MM-DD).");
            return null;
        }
    }

    /**
     * Parses a required ISO-8601 date and enforces the inclusive range {@code [minDate, maxDate]}.
     *
     * @param raw submitted raw date string, or {@code null}
     * @param minDate inclusive lower bound date
     * @param maxDate inclusive upper bound date
     * @param field form field name for {@link BindingResult}
     * @param label sentence-case display label (for example, {@code "Procedure date"})
     * @param bindingResult Spring MVC binding result receiving errors
     * @return parsed {@link LocalDate}, or {@code null} on validation error
     */
    static @Nullable LocalDate validateRequiredDateInRange(
            @Nullable String raw,
            LocalDate minDate,
            LocalDate maxDate,
            String field,
            String label,
            BindingResult bindingResult) {
        LocalDate parsed = validateRequiredDate(raw, field, label, bindingResult);
        if (parsed == null) {
            return null;
        }
        if (parsed.isBefore(minDate) || parsed.isAfter(maxDate)) {
            bindingResult.rejectValue(field, "range", label + " must be between " + minDate + " and " + maxDate + ".");
            return null;
        }
        return parsed;
    }

    /**
     * Strips Unicode whitespace from a required text field and enforces {@code maxLength}.
     *
     * @param raw submitted raw text, or {@code null}
     * @param field form field name for {@link BindingResult}
     * @param maxLength inclusive maximum character count
     * @param label sentence-case display label
     * @param bindingResult Spring MVC binding result receiving errors
     * @return stripped non-empty string, or {@code null} on validation error
     */
    static @Nullable String validateRequiredLength(
            @Nullable String raw, String field, int maxLength, String label, BindingResult bindingResult) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            bindingResult.rejectValue(field, "required", label + " is required.");
            return null;
        }
        if (stripped.length() > maxLength) {
            bindingResult.rejectValue(field, "maxLength", label + " must be " + maxLength + " characters or fewer.");
            return null;
        }
        return stripped;
    }

    /**
     * Strips Unicode whitespace from an optional text field and enforces {@code maxLength} when
     * non-blank.
     *
     * @param raw submitted raw text, or {@code null}
     * @param field form field name for {@link BindingResult}
     * @param maxLength inclusive maximum character count
     * @param label sentence-case display label
     * @param bindingResult Spring MVC binding result receiving errors
     * @return stripped non-empty string, or {@code null} when blank or over length
     */
    static @Nullable String validateOptionalLength(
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
}
