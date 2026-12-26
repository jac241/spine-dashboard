package edu.jefferson.spine.outpatient;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for the most recently authored active spine referral when no upcoming Spine
 * Visits are scheduled.
 *
 * <p><strong>Data Provenance:</strong> Derived per request from live Epic FHIR R4 (or
 * {@code dev,mock}) {@code ServiceRequest?patient={id}&status=active} combined with configured
 * fallback scheduling contact properties ({@code spine.outpatient.scheduling-phone*}).
 *
 * @param fhirReferralId FHIR {@code ServiceRequest.id}
 * @param requesterDisplay referring clinician display name, if present
 * @param targetDisplay target clinic or specialist display name, if present
 * @param referralDescription referral service/code or reason description, if present
 * @param authoredDateFormatted referral authored date formatted in the clinic timezone, if present
 * @param schedulingPhone plain-text scheduling phone label for display
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record UnscheduledReferralView(
        String fhirReferralId,
        @Nullable String requesterDisplay,
        @Nullable String targetDisplay,
        @Nullable String referralDescription,
        @Nullable String authoredDateFormatted,
        String schedulingPhone,
        String schedulingPhoneHref) {}
