package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for an active, unscheduled Physical Therapy referral displayed when a
 * patient has zero upcoming PT appointments.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PhysicalTherapyReferral} records returned by {@code PhysicalTherapyService} (live Epic FHIR
 * R4 or loopback demo HAPI FHIR R4 {@code ServiceRequest} resources), combined with configurable
 * clinic scheduling contact properties ({@code spine.outpatient.pt.scheduling-phone*}).
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if available
 * @param targetDisplay target PT clinic or performer display text, if available
 * @param referralDescription referral code or reason text, if available
 * @param authoredDateFormatted referral authored date formatted in the clinic timezone, if known
 * @param schedulingPhone plain-text scheduling phone number displayed directly on the card
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record PhysicalTherapyReferralView(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String referralDescription,
        @Nullable String authoredDateFormatted,
        String schedulingPhone,
        String schedulingPhoneHref) {}
