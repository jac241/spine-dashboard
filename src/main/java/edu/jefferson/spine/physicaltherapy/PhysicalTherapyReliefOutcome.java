package edu.jefferson.spine.physicaltherapy;

import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Qualitative symptom relief outcome reported by a patient for a completed Physical Therapy
 * session.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL tables
 * {@code physical_therapy_manual_sessions.relief_outcome} and {@code physical_therapy_epic_session_ratings.relief_outcome}.
 * Never written back to Epic FHIR R4.
 */
public enum PhysicalTherapyReliefOutcome {
    /** Symptoms improved; requires a percentage between {@code 5} and {@code 100} in steps of {@code 5}. */
    IMPROVED,

    /** Symptoms did not change; percentage must be {@code 0}. */
    NO_CHANGE,

    /** Symptoms worsened; percentage must be {@code 0}. */
    WORSE;

    /**
     * Parses a raw outcome name strictly against this enum (trimmed, uppercase-normalized).
     *
     * @param raw candidate outcome string, or {@code null}
     * @return matching {@link PhysicalTherapyReliefOutcome}, or {@link Optional#empty()} when blank or unknown
     */
    public static Optional<PhysicalTherapyReliefOutcome> fromName(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (PhysicalTherapyReliefOutcome value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
