package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of an active FHIR R4 {@code ServiceRequest} referral.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /ServiceRequest?patient={id}&status=active}) or from the loopback demo HAPI FHIR R4
 * server when {@code spine.demo.enabled=true}. Not persisted in PostgreSQL.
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

    public FhirReferralSummary {
        categories = List.copyOf(categories);
        codes = List.copyOf(codes);
        performerDisplays = List.copyOf(performerDisplays);
    }

    static Builder builder(String fhirId, String status) {
        return new Builder(fhirId, status);
    }

    static final class Builder {

        private final String fhirId;
        private final String status;
        private @Nullable Instant authoredOn;
        private @Nullable String requesterDisplay;
        private List<String> categories = List.of();
        private List<String> codes = List.of();
        private List<String> performerDisplays = List.of();
        private @Nullable String reasonText;

        private Builder(String fhirId, String status) {
            this.fhirId = fhirId;
            this.status = status;
        }

        Builder authoredOn(@Nullable Instant authoredOn) {
            this.authoredOn = authoredOn;
            return this;
        }

        Builder requesterDisplay(@Nullable String requesterDisplay) {
            this.requesterDisplay = requesterDisplay;
            return this;
        }

        Builder categories(List<String> categories) {
            this.categories = categories;
            return this;
        }

        Builder codes(List<String> codes) {
            this.codes = codes;
            return this;
        }

        Builder performerDisplays(List<String> performerDisplays) {
            this.performerDisplays = performerDisplays;
            return this;
        }

        Builder reasonText(@Nullable String reasonText) {
            this.reasonText = reasonText;
            return this;
        }

        FhirReferralSummary build() {
            return new FhirReferralSummary(
                    fhirId, status, authoredOn, requesterDisplay, categories, codes, performerDisplays, reasonText);
        }
    }
}
