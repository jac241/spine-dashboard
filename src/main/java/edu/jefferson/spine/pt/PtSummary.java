package edu.jefferson.spine.pt;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain summary of a patient's Physical Therapy schedule and completed history count.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, {@code Location} (next upcoming PT visit only), and conditional
 * {@code ServiceRequest} reads. Contains zero UI badge copy or formatted dates.
 *
 * @param status derived {@link PtStatus} across the four supported PT states
 * @param nextVisitAt start instant of the next upcoming matched PT visit, or {@code null} when none
 * @param primaryClinicName resolved clinic name for the next upcoming PT visit, if available
 * @param upcomingCount count of upcoming matched PT visits
 * @param completedCount count of completed ({@code fulfilled}) matched PT sessions in the lookback
 *     window
 * @param latestCompletedAt start instant of the most recent completed PT session, if any
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 */
public record PtSummary(
        PtStatus status,
        @Nullable Instant nextVisitAt,
        @Nullable String primaryClinicName,
        int upcomingCount,
        int completedCount,
        @Nullable Instant latestCompletedAt,
        @Nullable PtReferral activeReferral) {}
