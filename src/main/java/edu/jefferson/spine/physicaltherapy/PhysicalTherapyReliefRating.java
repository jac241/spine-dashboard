package edu.jefferson.spine.physicaltherapy;

import java.util.Objects;

/**
 * Validated patient-reported symptom relief rating pairing a {@link PhysicalTherapyReliefOutcome} with a
 * constrained percentage value matching PostgreSQL check constraints {@code chk_physical_therapy_manual_relief}
 * and {@code chk_physical_therapy_epic_relief}.
 *
 * <p><strong>Data Provenance:</strong> Locally owned patient-reported outcome stored in PostgreSQL
 * tables {@code physical_therapy_manual_sessions} and {@code physical_therapy_epic_session_ratings}. Never read from or written
 * to Epic FHIR R4.
 *
 * @param outcome non-null relief outcome category
 * @param percent {@code 5–100} in increments of {@code 5} when {@code outcome} is
 *     {@link PhysicalTherapyReliefOutcome#IMPROVED}, or exactly {@code 0} for
 *     {@link PhysicalTherapyReliefOutcome#NO_CHANGE} and {@link PhysicalTherapyReliefOutcome#WORSE}
 */
public record PhysicalTherapyReliefRating(PhysicalTherapyReliefOutcome outcome, int percent) {

    /**
     * Compact constructor enforcing the exact outcome-to-percentage invariant.
     *
     * <p><strong>Preconditions:</strong> {@code outcome} must be non-null; {@code (outcome,
     * percent)} must satisfy {@link #isValid(PhysicalTherapyReliefOutcome, int)}.
     *
     * @throws IllegalArgumentException if {@code percent} violates the rule for {@code outcome}
     */
    public PhysicalTherapyReliefRating {
        Objects.requireNonNull(outcome, "outcome must not be null");
        if (!isValid(outcome, percent)) {
            throw new IllegalArgumentException(
                    "Invalid relief rating pair: outcome=" + outcome + ", percent=" + percent);
        }
    }

    /**
     * Validates an outcome and percentage pair against the domain and database check-constraint
     * rules.
     *
     * @param outcome relief outcome
     * @param percent relief percentage
     * @return {@code true} when valid
     */
    public static boolean isValid(PhysicalTherapyReliefOutcome outcome, int percent) {
        return switch (outcome) {
            case IMPROVED -> percent >= 5 && percent <= 100 && percent % 5 == 0;
            case NO_CHANGE, WORSE -> percent == 0;
        };
    }

    /**
     * Factory creating a validated {@link PhysicalTherapyReliefRating}.
     *
     * @param outcome relief outcome
     * @param percent relief percentage
     * @return validated {@link PhysicalTherapyReliefRating}
     * @throws IllegalArgumentException if the outcome and percentage pair is invalid
     */
    public static PhysicalTherapyReliefRating of(PhysicalTherapyReliefOutcome outcome, int percent) {
        return new PhysicalTherapyReliefRating(outcome, percent);
    }
}
