package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the {@code #pt-summary} HTMX card on {@code /patient}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PhysicalTherapySummary} records returned by {@code PhysicalTherapyService} (live Epic FHIR
 * R4 or loopback demo HAPI FHIR R4 reads merged with local PostgreSQL {@code physical_therapy_manual_sessions}
 * and {@code physical_therapy_epic_session_ratings}).
 *
 * @param status derived {@link PhysicalTherapyStatus} across all five supported PT states
 * @param statusBadgeLabel patient-facing status pill text (e.g., {@code Scheduled},
 *     {@code Ready to Schedule}, {@code Not Scheduled})
 * @param nextVisitFormatted formatted next upcoming PT visit date/time, or {@code null} when none
 * @param primaryClinicName resolved clinic name for the next upcoming PT visit, if available
 * @param upcomingCount count of upcoming matched PT visits
 * @param completedCount combined count of completed Epic ({@code fulfilled}) and manual PT sessions
 *     in the lookback window
 * @param latestCompletedDateFormatted formatted date of the most recent completed PT session, if
 *     any
 * @param latestRelief latest-rated session relief readout across the merged window, or {@code null}
 *     when zero sessions are rated
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 * @param schedulingPhone plain-text scheduling phone number fallback
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record PhysicalTherapySummaryView(
        PhysicalTherapyStatus status,
        String statusBadgeLabel,
        @Nullable String nextVisitFormatted,
        @Nullable String primaryClinicName,
        int upcomingCount,
        int completedCount,
        @Nullable String latestCompletedDateFormatted,
        @Nullable PhysicalTherapyReliefSummaryView latestRelief,
        @Nullable PhysicalTherapyReferralView activeReferral,
        String schedulingPhone,
        String schedulingPhoneHref) {}
