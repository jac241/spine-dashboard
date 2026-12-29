package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;

/**
 * Immutable presentation model for a patient-reported symptom relief rating rendered on overview
 * cards, {@code #pt-summary}, and {@code hx-swap-oob} refresh fragments.
 *
 * <p><strong>Data Provenance:</strong> Formatted by {@link PhysicalTherapyPresenter} from local
 * PostgreSQL relief data ({@code physical_therapy_manual_sessions} or {@code physical_therapy_epic_session_ratings}).
 *
 * @param outcome underlying {@link PhysicalTherapyReliefOutcome}
 * @param percent numeric relief percentage ({@code 5–100} step {@code 5} for {@code IMPROVED},
 *     {@code 0} for {@code NO_CHANGE}/{@code WORSE})
 * @param headlineText compact headline readout ({@code +40%}, {@code 0%}, or {@code Worse})
 * @param detailText card-level readout ({@code 40% better}, {@code 0% change}, or {@code Worse})
 * @param tone visual tone token ({@code positive}, {@code neutral}, or {@code negative})
 */
public record PhysicalTherapyReliefSummaryView(
        PhysicalTherapyReliefOutcome outcome, int percent, String headlineText, String detailText, String tone) {}
