package edu.jefferson.spine.web;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
import org.jspecify.annotations.Nullable;
import org.springframework.validation.BindingResult;

/**
 * String-backed MVC form backing bean for singular nested Physical Therapy symptom relief rating
 * updates ({@code PUT .../rating}).
 *
 * <p><strong>Data Provenance:</strong> Request-scoped user form input validated before saving to
 * local PostgreSQL tables {@code physical_therapy_manual_sessions} or {@code physical_therapy_epic_session_ratings}.
 */
public final class PhysicalTherapyReliefRatingForm {

    private @Nullable String reliefOutcome;
    private @Nullable String reliefPercent;

    /** Creates an empty form instance for Spring MVC data binding. */
    public PhysicalTherapyReliefRatingForm() {}

    /**
     * Validates this rating form and returns a {@link PhysicalTherapyReliefRating}, recording field errors on
     * {@code bindingResult} when invalid.
     *
     * @param bindingResult Spring MVC binding result receiving field errors
     * @return validated {@link PhysicalTherapyReliefRating}, or {@code null} when invalid
     */
    public @Nullable PhysicalTherapyReliefRating validateAndConvert(BindingResult bindingResult) {
        return validatePair(reliefOutcome, reliefPercent, bindingResult);
    }

    /**
     * Shared validator enforcing outcome/percentage rules matching {@code chk_physical_therapy_manual_relief} and
     * {@code chk_physical_therapy_epic_relief}.
     *
     * <p><strong>Preconditions:</strong> {@code bindingResult} must belong to a form exposing
     * {@code reliefOutcome} and {@code reliefPercent} fields.
     *
     * @param rawOutcome raw outcome string
     * @param rawPercent raw percentage string
     * @param bindingResult binding result receiving inline errors
     * @return validated {@link PhysicalTherapyReliefRating}, or {@code null} on validation failure
     */
    static @Nullable PhysicalTherapyReliefRating validatePair(
            @Nullable String rawOutcome, @Nullable String rawPercent, BindingResult bindingResult) {
        if (rawOutcome == null || rawOutcome.isBlank()) {
            bindingResult.rejectValue("reliefOutcome", "required", "Please select a symptom relief outcome.");
            return null;
        }
        PhysicalTherapyReliefOutcome outcome =
                PhysicalTherapyReliefOutcome.fromName(rawOutcome).orElse(null);
        if (outcome == null) {
            bindingResult.rejectValue("reliefOutcome", "invalid", "Select Improved, No Change, or Worse.");
            return null;
        }

        int parsedPercent;
        if (rawPercent == null || rawPercent.isBlank()) {
            if (outcome == PhysicalTherapyReliefOutcome.IMPROVED) {
                bindingResult.rejectValue(
                        "reliefPercent", "required", "Choose a relief percentage between 5% and 100% (steps of 5%).");
                return null;
            }
            parsedPercent = 0;
        } else {
            try {
                parsedPercent = Integer.parseInt(rawPercent.trim());
            } catch (NumberFormatException ex) {
                bindingResult.rejectValue("reliefPercent", "invalid", "Relief percentage must be a whole number.");
                return null;
            }
        }

        if (!PhysicalTherapyReliefRating.isValid(outcome, parsedPercent)) {
            if (outcome == PhysicalTherapyReliefOutcome.IMPROVED) {
                bindingResult.rejectValue(
                        "reliefPercent", "range", "Improved relief must be between 5% and 100% in steps of 5%.");
            } else {
                bindingResult.rejectValue(
                        "reliefPercent", "lockedZero", "Relief percentage must be 0% for No Change or Worse.");
            }
            return null;
        }
        return PhysicalTherapyReliefRating.of(outcome, parsedPercent);
    }

    public @Nullable String getReliefOutcome() {
        return reliefOutcome;
    }

    public void setReliefOutcome(@Nullable String reliefOutcome) {
        this.reliefOutcome = reliefOutcome;
    }

    public @Nullable String getReliefPercent() {
        return reliefPercent;
    }

    public void setReliefPercent(@Nullable String reliefPercent) {
        this.reliefPercent = reliefPercent;
    }
}
