package edu.jefferson.spine.outpatient;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of the newest active matching spine referral when no upcoming Spine
 * Visits exist.
 *
 * <p><strong>Data Provenance:</strong> Derived per request by {@link OutpatientCareService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code ServiceRequest?patient={id}&status=active}. Contains zero formatted dates or scheduling
 * phone fallbacks.
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if present
 * @param targetDisplay target clinic or specialist display name, if present
 * @param description referral service/code or reason description, if present
 * @param authoredOn raw authored instant from FHIR {@code ServiceRequest.authoredOn}, if present
 */
public record SpineReferral(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String description,
        @Nullable Instant authoredOn) {}
