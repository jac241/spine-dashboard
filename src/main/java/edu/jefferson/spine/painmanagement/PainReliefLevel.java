package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Closed set of patient-reported symptom relief categories for locally logged outside spine pain
 * procedures.
 *
 * <p><strong>Data Provenance:</strong> Application-owned controlled vocabulary stored as
 * {@code VARCHAR(32)} in local PostgreSQL table
 * {@code pain_management_manual_procedures.relief_level}. Never written to or copied from Epic
 * FHIR R4 {@code Procedure} resources.
 */
public enum PainReliefLevel {
    /** Substantial symptom improvement (60% or greater). */
    SIGNIFICANT("Significant (60%+)", "patient.pain.procedures.relief.significant"),

    /** Moderate or partial symptom relief. */
    PARTIAL("Partial Relief", "patient.pain.procedures.relief.partial"),

    /** Brief or minimal symptom relief. */
    MINIMAL("Minimal", "patient.pain.procedures.relief.minimal"),

    /** No noticeable symptom relief from the procedure. */
    NO_RELIEF("No Relief", "patient.pain.procedures.relief.no_relief");

    private final String displayLabel;
    private final String messageKey;

    PainReliefLevel(String displayLabel, String messageKey) {
        this.displayLabel = displayLabel;
        this.messageKey = messageKey;
    }

    /**
     * Returns the default English display label for this relief level.
     *
     * @return non-blank relief level label
     */
    public String displayLabel() {
        return displayLabel;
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
     * Parses a raw enum name strictly against this closed vocabulary (Unicode-trimmed,
     * case-insensitive {@link Locale#ROOT} matching).
     *
     * @param raw candidate relief level name, or {@code null}
     * @return matching {@link PainReliefLevel}, or {@link Optional#empty()} when blank or unknown
     */
    public static Optional<PainReliefLevel> fromName(@Nullable String raw) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return Optional.empty();
        }
        String normalized = stripped.toUpperCase(Locale.ROOT);
        for (PainReliefLevel value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
