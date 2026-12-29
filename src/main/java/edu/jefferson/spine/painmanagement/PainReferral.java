package edu.jefferson.spine.painmanagement;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of the newest active matching Pain Management or PM&amp;R referral.
 *
 * <p><strong>Data Provenance:</strong> Derived transiently by {@link PainVisitService} from live
 * Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code GET /ServiceRequest?patient={id}&status=active} when zero upcoming matched Pain
 * Management visits exist. Contains zero presentation formatting or scheduling phone fallbacks,
 * and is not persisted in PostgreSQL.
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if present
 * @param targetDisplay target clinic or specialist display name, if present
 * @param description referral service/code or reason description, if present
 * @param authoredOn raw authored instant from FHIR {@code ServiceRequest.authoredOn}, if present
 */
public record PainReferral(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String description,
        @Nullable Instant authoredOn) {}
