package edu.jefferson.spine.physicaltherapy;

import org.jspecify.annotations.Nullable;

/**
 * Pure domain result returned after persisting a per-session symptom relief rating on either a
 * manual or an Epic-synced completed PT session.
 *
 * <p><strong>Data Provenance:</strong> Combines the refreshed session record (from local PostgreSQL
 * {@code physical_therapy_manual_sessions} or read-only Epic FHIR R4 overlaid with
 * {@code physical_therapy_epic_session_ratings}) with the recomputed latest-rated relief metric across the merged
 * lookback window.
 *
 * @param updatedSession updated completed session card model including its merged
 *     {@code visitNumber} and saved {@link PhysicalTherapyReliefRating}
 * @param latestReliefRating most recent rated session's relief across the merged lookback window,
 *     or {@code null} when zero sessions are rated
 * @param totalCompletedCount total merged completed session count in the lookback window
 */
public record PhysicalTherapyRatingUpdateResult(
        PhysicalTherapySession updatedSession,
        @Nullable PhysicalTherapyReliefRating latestReliefRating,
        int totalCompletedCount) {}
