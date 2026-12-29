package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for an active Pain Management or PM&amp;R referral card.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainReferral} records returned by {@code PainVisitService} (live Epic FHIR R4
 * or loopback demo HAPI FHIR R4 {@code ServiceRequest?patient={id}&status=active}), paired with
 * configured fallback scheduling contact values from {@code PainManagementProperties}. Contains
 * zero PostgreSQL data.
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if present
 * @param targetDisplay target clinic or specialist display name, if present
 * @param description referral service/code or reason description, if present
 * @param authoredDateFormatted formatted referral authored date in the clinic timezone, if present
 * @param schedulingPhone plain-text scheduling phone fallback label
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 */
public record PainReferralView(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String description,
        @Nullable String authoredDateFormatted,
        String schedulingPhone,
        String schedulingPhoneHref) {}
