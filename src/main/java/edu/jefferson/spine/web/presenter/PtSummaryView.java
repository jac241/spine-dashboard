package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.pt.PtStatus;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the {@code #pt-summary} HTMX card on {@code /patient}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PtSummary} records returned by {@code PhysicalTherapyService} (live Epic FHIR
 * R4 or loopback demo HAPI FHIR R4 {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, {@code Location}, and conditional {@code ServiceRequest} reads). Stores
 * no local state and includes zero fabricated clinical percentages.
 *
 * @param status derived {@link PtStatus} across the four supported PT states
 * @param statusBadgeLabel patient-facing status pill text (e.g., {@code Scheduled},
 *     {@code Ready to Schedule}, {@code Not Scheduled})
 * @param nextVisitFormatted formatted next upcoming PT visit date/time, or {@code null} when none
 * @param primaryClinicName resolved clinic name for the next upcoming PT visit, if available
 * @param upcomingCount count of upcoming matched PT visits
 * @param completedCount count of completed ({@code fulfilled}) matched PT sessions in the lookback
 *     window
 * @param latestCompletedDateFormatted formatted date of the most recent completed PT session, if
 *     any
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 * @param schedulingPhone plain-text scheduling phone number fallback
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record PtSummaryView(
        PtStatus status,
        String statusBadgeLabel,
        @Nullable String nextVisitFormatted,
        @Nullable String primaryClinicName,
        int upcomingCount,
        int completedCount,
        @Nullable String latestCompletedDateFormatted,
        @Nullable PtReferralView activeReferral,
        String schedulingPhone,
        String schedulingPhoneHref) {}
