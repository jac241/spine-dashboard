package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of an active FHIR R4 {@code ServiceRequest} referral.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /ServiceRequest?patient={id}&status=active}) in {@code !mock} profiles, or from
 * synthetic local fixtures under {@code dev,mock}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code ServiceRequest.id}
 * @param status FHIR {@code ServiceRequest.status} (e.g., {@code active})
 * @param authoredOn timestamp when the referral was authored, or {@code null} if omitted
 * @param requesterDisplay display name of the referring clinician, or {@code null}
 * @param categories {@code ServiceRequest.category} display/text/code values
 * @param codes {@code ServiceRequest.code} display/text/code values
 * @param performerDisplays {@code ServiceRequest.performer.display} values
 * @param reasonText optional reason text from {@code ServiceRequest.reasonCode}
 */
public record FhirReferralSummary(
        String fhirId,
        String status,
        @Nullable Instant authoredOn,
        @Nullable String requesterDisplay,
        List<String> categories,
        List<String> codes,
        List<String> performerDisplays,
        @Nullable String reasonText) {

    /**
     * Defensive copy constructor ensuring all collection components are immutable.
     */
    public FhirReferralSummary {
        categories = List.copyOf(categories);
        codes = List.copyOf(codes);
        performerDisplays = List.copyOf(performerDisplays);
    }
}
