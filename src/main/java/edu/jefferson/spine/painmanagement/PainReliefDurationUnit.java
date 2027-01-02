package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Closed set of exact relief duration units for patient-entered outside spine pain procedures,
 * paired with unit-specific validation bounds.
 *
 * <p><strong>Data Provenance:</strong> Application-owned controlled vocabulary stored as nullable
 * {@code VARCHAR(16)} in local PostgreSQL table
 * {@code pain_management_manual_procedures.relief_duration_unit}. Never written to or copied from
 * Epic FHIR R4 {@code Procedure} resources.
 */
public enum PainReliefDurationUnit {
    /** Duration measured in days ({@code 1..365}). */
    DAYS("Days", "Day", "patient.pain.procedures.duration_unit.days", 1, 365),

    /** Duration measured in weeks ({@code 1..104}). */
    WEEKS("Weeks", "Week", "patient.pain.procedures.duration_unit.weeks", 1, 104),

    /** Duration measured in months ({@code 1..120}). */
    MONTHS("Months", "Month", "patient.pain.procedures.duration_unit.months", 1, 120);

    private final String displayLabel;
    private final String singularLabel;
    private final String messageKey;
    private final int minValue;
    private final int maxValue;

    PainReliefDurationUnit(String displayLabel, String singularLabel, String messageKey, int minValue, int maxValue) {
        this.displayLabel = displayLabel;
        this.singularLabel = singularLabel;
        this.messageKey = messageKey;
        this.minValue = minValue;
        this.maxValue = maxValue;
    }

    /**
     * Returns the plural display label for select options (e.g., {@code "Weeks"}).
     *
     * @return plural unit label
     */
    public String displayLabel() {
        return displayLabel;
    }

    /**
     * Returns the singular display label for a count of 1 (e.g., {@code "Week"}).
     *
     * @return singular unit label
     */
    public String singularLabel() {
        return singularLabel;
    }

    /**
     * Returns the {@code messages.properties} key for localized rendering.
     *
     * @return message bundle key
     */
    public String messageKey() {
        return messageKey;
    }

    /**
     * Returns the inclusive minimum allowed numeric duration value for this unit.
     *
     * @return minimum value ({@code 1})
     */
    public int minValue() {
        return minValue;
    }

    /**
     * Returns the inclusive maximum allowed numeric duration value for this unit.
     *
     * @return maximum value ({@code 365} for days, {@code 104} for weeks, {@code 120} for months)
     */
    public int maxValue() {
        return maxValue;
    }

    /**
     * Checks whether {@code value} falls within {@code [minValue, maxValue]} for this unit.
     *
     * @param value candidate numeric duration
     * @return {@code true} when in bounds
     */
    public boolean isValidValue(int value) {
        return value >= minValue && value <= maxValue;
    }

    /**
     * Formats a positive duration count with singular/plural unit wording (for example,
     * {@code "1 Week"} or {@code "6 Weeks"}).
     *
     * @param value positive duration count
     * @return formatted duration string
     */
    public String formatCount(int value) {
        return value + " " + (value == 1 ? singularLabel : displayLabel);
    }

    /**
     * Parses a raw enum name strictly against this closed vocabulary (Unicode-trimmed,
     * case-insensitive {@link Locale#ROOT} matching).
     *
     * @param raw candidate duration unit name, or {@code null}
     * @return matching {@link PainReliefDurationUnit}, or {@link Optional#empty()} when blank or
     *     unknown
     */
    public static Optional<PainReliefDurationUnit> fromName(@Nullable String raw) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return Optional.empty();
        }
        String normalized = stripped.toUpperCase(Locale.ROOT);
        for (PainReliefDurationUnit value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
