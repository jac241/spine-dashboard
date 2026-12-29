package edu.jefferson.spine.fhir;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Result of the shared upcoming-visit and conditional active-referral FHIR R4 resolution pipeline.
 *
 * <p><strong>Data Provenance:</strong> Transient in-memory result assembled by
 * {@link FhirAppointmentLoader} from live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, {@code Location}, and
 * conditionally {@code ServiceRequest} resources. Stores nothing in PostgreSQL.
 *
 * @param upcomingVisits immutable list of matched upcoming clinic visits ordered earliest-first
 * @param activeReferral newest matching active referral when {@code upcomingVisits} is empty, or
 *     {@code null} otherwise
 */
public record FhirUpcomingVisitResolution(
        List<FhirResolvedUpcomingVisit> upcomingVisits,
        @Nullable FhirResolvedActiveReferral activeReferral) {

    public FhirUpcomingVisitResolution {
        upcomingVisits = List.copyOf(upcomingVisits);
    }
}
