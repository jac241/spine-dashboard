package edu.jefferson.spine.pt;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain aggregate representing a patient's upcoming Physical Therapy visits, first page of
 * completed sessions, and conditional active PT referral fallback.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, slice-scoped {@code Location}, and conditional {@code ServiceRequest}
 * reads. Contains zero UI copy or date formatting.
 *
 * @param status derived {@link PtStatus} across all four supported PT states
 * @param upcomingVisits upcoming matched PT visits sorted chronologically ascending
 * @param firstCompletedPage first stateless page of completed PT sessions sorted newest-first
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 */
public record PtSessions(
        PtStatus status,
        List<PtSession> upcomingVisits,
        PtCompletedPage firstCompletedPage,
        @Nullable PtReferral activeReferral) {

    /**
     * Compact constructor enforcing an immutable upcoming visits list.
     */
    public PtSessions {
        upcomingVisits = List.copyOf(upcomingVisits);
    }
}
