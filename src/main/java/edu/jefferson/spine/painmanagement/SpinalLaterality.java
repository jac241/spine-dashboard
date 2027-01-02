package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Closed set of optional anatomical laterality values for patient-entered outside spine
 * procedures.
 *
 * <p><strong>Data Provenance:</strong> Application-owned controlled vocabulary stored as nullable
 * {@code VARCHAR(16)} in local PostgreSQL table {@code pain_management_manual_procedures.laterality}.
 * Never written to or copied from Epic FHIR R4 {@code Procedure} resources.
 */
public enum SpinalLaterality {
    /** Left-sided procedure. */
    LEFT("Left", "patient.pain.procedures.laterality.left"),

    /** Right-sided procedure. */
    RIGHT("Right", "patient.pain.procedures.laterality.right"),

    /** Bilateral (both left and right) procedure. */
    BILATERAL("Bilateral", "patient.pain.procedures.laterality.bilateral");

    private final String displayLabel;
    private final String messageKey;

    SpinalLaterality(String displayLabel, String messageKey) {
        this.displayLabel = displayLabel;
        this.messageKey = messageKey;
    }

    /**
     * Returns the default English display label for this laterality.
     *
     * @return non-blank laterality label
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
     * @param raw candidate laterality name, or {@code null}
     * @return matching {@link SpinalLaterality}, or {@link Optional#empty()} when blank or unknown
     */
    public static Optional<SpinalLaterality> fromName(@Nullable String raw) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return Optional.empty();
        }
        String normalized = stripped.toUpperCase(Locale.ROOT);
        for (SpinalLaterality value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
