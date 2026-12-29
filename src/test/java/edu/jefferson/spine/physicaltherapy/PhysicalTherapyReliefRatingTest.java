package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Unit tests verifying {@link PhysicalTherapyReliefRating} outcome-to-percentage invariants matching PostgreSQL
 * check constraints {@code chk_physical_therapy_manual_relief} and {@code chk_physical_therapy_epic_relief}.
 */
class PhysicalTherapyReliefRatingTest {

    @ParameterizedTest
    @CsvSource({
        "IMPROVED, 5",
        "IMPROVED, 40",
        "IMPROVED, 100",
        "NO_CHANGE, 0",
        "WORSE, 0",
    })
    void acceptsValidOutcomeAndPercentPairs(PhysicalTherapyReliefOutcome outcome, int percent) {
        PhysicalTherapyReliefRating rating = PhysicalTherapyReliefRating.of(outcome, percent);
        assertThat(rating.outcome()).isEqualTo(outcome);
        assertThat(rating.percent()).isEqualTo(percent);
        assertThat(PhysicalTherapyReliefRating.isValid(outcome, percent)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "IMPROVED, 0",
        "IMPROVED, -5",
        "IMPROVED, 42",
        "IMPROVED, 105",
        "NO_CHANGE, 5",
        "NO_CHANGE, 20",
        "WORSE, 10",
        "WORSE, 50",
    })
    void rejectsInvalidOutcomeAndPercentPairs(PhysicalTherapyReliefOutcome outcome, int percent) {
        assertThat(PhysicalTherapyReliefRating.isValid(outcome, percent)).isFalse();
        assertThatThrownBy(() -> PhysicalTherapyReliefRating.of(outcome, percent))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesOutcomeNamesStrictly() {
        assertThat(PhysicalTherapyReliefOutcome.fromName("improved")).contains(PhysicalTherapyReliefOutcome.IMPROVED);
        assertThat(PhysicalTherapyReliefOutcome.fromName(" NO_CHANGE "))
                .contains(PhysicalTherapyReliefOutcome.NO_CHANGE);
        assertThat(PhysicalTherapyReliefOutcome.fromName("WORSE")).contains(PhysicalTherapyReliefOutcome.WORSE);
        assertThat(PhysicalTherapyReliefOutcome.fromName("")).isEmpty();
        assertThat(PhysicalTherapyReliefOutcome.fromName(null)).isEmpty();
        assertThat(PhysicalTherapyReliefOutcome.fromName("BETTER")).isEmpty();
    }
}
