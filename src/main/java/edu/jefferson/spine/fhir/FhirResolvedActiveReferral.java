package edu.jefferson.spine.fhir;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Domain-neutral representation of the newest active matching FHIR referral when no upcoming
 * clinic visits remain after location filtering.
 *
 * <p><strong>Data Provenance:</strong> Derived in memory by {@link FhirAppointmentLoader} and
 * {@link FhirAppointments} from live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code ServiceRequest?patient={id}&status=active}. Contains zero formatted dates or scheduling
 * phone fallbacks.
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if present
 * @param targetDisplay target clinic or specialist display name, if present
 * @param description referral service/code or reason description, if present
 * @param authoredOn raw authored instant from FHIR {@code ServiceRequest.authoredOn}, if present
 */
public record FhirResolvedActiveReferral(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String description,
        @Nullable Instant authoredOn) {}
