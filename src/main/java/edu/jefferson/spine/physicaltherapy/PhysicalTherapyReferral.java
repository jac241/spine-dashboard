package edu.jefferson.spine.physicaltherapy;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of the newest active matching Physical Therapy referral when zero
 * upcoming PT appointments exist.
 *
 * <p><strong>Data Provenance:</strong> Derived per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code ServiceRequest?patient={id}&status=active}. Contains zero formatted dates or scheduling
 * phone fallbacks.
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if available
 * @param targetDisplay target PT clinic or performer display text, if available
 * @param description referral code or reason text, if available
 * @param authoredOn raw authored instant from FHIR {@code ServiceRequest.authoredOn}, if present
 */
public record PhysicalTherapyReferral(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String description,
        @Nullable Instant authoredOn) {}
