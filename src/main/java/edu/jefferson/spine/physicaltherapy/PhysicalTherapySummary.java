package edu.jefferson.spine.physicaltherapy;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain summary of a patient's Physical Therapy schedule, merged completed history count, and
 * latest patient-reported symptom relief rating.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, {@code Location} (next upcoming PT visit only), and conditional
 * {@code ServiceRequest} reads, merged with local PostgreSQL tables {@code physical_therapy_manual_sessions} and
 * {@code physical_therapy_epic_session_ratings}. Contains zero UI badge copy or formatted dates.
 *
 * @param status derived {@link PhysicalTherapyStatus} across all five supported PT states
 * @param nextVisitAt start instant of the next upcoming matched PT visit, or {@code null} when none
 * @param primaryClinicName resolved clinic name for the next upcoming PT visit, if available
 * @param upcomingCount count of upcoming matched PT visits
 * @param completedCount combined count of completed Epic ({@code fulfilled}) and manual PT sessions
 *     in the lookback window
 * @param latestCompletedAt instant of the most recent merged completed PT session, if any
 * @param latestReliefRating symptom relief rating of the most recent rated session across the
 *     merged lookback window, or {@code null} when zero sessions are rated
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 */
public record PhysicalTherapySummary(
        PhysicalTherapyStatus status,
        @Nullable Instant nextVisitAt,
        @Nullable String primaryClinicName,
        int upcomingCount,
        int completedCount,
        @Nullable Instant latestCompletedAt,
        @Nullable PhysicalTherapyReliefRating latestReliefRating,
        @Nullable PhysicalTherapyReferral activeReferral) {}
