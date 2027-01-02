package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import org.springframework.validation.BindingResult;
import org.springframework.validation.MapBindingResult;

/**
 * Unit tests for {@link FormValidationSupport} verifying Unicode whitespace stripping (including
 * NBSP {@code U+00A0}), required/optional length caps, and ISO date parsing and range checks.
 */
class FormValidationSupportTest {

    private static final LocalDate MIN = LocalDate.of(2025, 1, 1);
    private static final LocalDate MAX = LocalDate.of(2026, 12, 31);

    @Test
    void validatesRequiredAndRangedDatesWithUnicodeStripping() {
        BindingResult ok = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredDateInRange(
                        "\u00A02026-06-15\u2003", MIN, MAX, "visitDate", "Visit date", ok))
                .isEqualTo(LocalDate.of(2026, 6, 15));
        assertThat(ok.hasErrors()).isFalse();

        BindingResult blank = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredDate("\u00A0\u2003", "visitDate", "Visit date", blank))
                .isNull();
        assertThat(blank.getFieldError("visitDate")).isNotNull();
        assertThat(blank.getFieldError("visitDate").getDefaultMessage()).isEqualTo("Visit date is required.");

        BindingResult badFormat = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredDate(
                        "06/15/2026", "procedureDate", "Procedure date", badFormat))
                .isNull();
        assertThat(badFormat.getFieldError("procedureDate"))
                .isNotNull()
                .extracting(error -> error.getDefaultMessage())
                .isEqualTo("Enter a valid procedure date (YYYY-MM-DD).");

        BindingResult outOfRange = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredDateInRange(
                        "2024-12-31", MIN, MAX, "procedureDate", "Procedure date", outOfRange))
                .isNull();
        assertThat(outOfRange.getFieldError("procedureDate"))
                .isNotNull()
                .extracting(error -> error.getDefaultMessage())
                .isEqualTo("Procedure date must be between 2025-01-01 and 2026-12-31.");
    }

    @Test
    void validatesRequiredAndOptionalLengthsWithUnicodeStripping() {
        BindingResult ok = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredLength(
                        "\u00A0Rothman Pain\u00A0", "clinicName", 20, "Clinic", ok))
                .isEqualTo("Rothman Pain");
        assertThat(FormValidationSupport.validateOptionalLength("\u00A0 \u2003", "notes", 10, "Notes", ok))
                .isNull();
        assertThat(FormValidationSupport.validateOptionalLength("  Dr. A  ", "performerName", 10, "Provider", ok))
                .isEqualTo("Dr. A");
        assertThat(ok.hasErrors()).isFalse();

        BindingResult errors = new MapBindingResult(new HashMap<>(), "form");
        assertThat(FormValidationSupport.validateRequiredLength("\u00A0\u2003", "clinicName", 20, "Clinic", errors))
                .isNull();
        assertThat(errors.getFieldError("clinicName"))
                .isNotNull()
                .extracting(error -> error.getDefaultMessage())
                .isEqualTo("Clinic is required.");

        assertThat(FormValidationSupport.validateOptionalLength("X".repeat(11), "notes", 10, "Notes", errors))
                .isNull();
        assertThat(errors.getFieldError("notes"))
                .isNotNull()
                .extracting(error -> error.getDefaultMessage())
                .isEqualTo("Notes must be 10 characters or fewer.");
    }
}
