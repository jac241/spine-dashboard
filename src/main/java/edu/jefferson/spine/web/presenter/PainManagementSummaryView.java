package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.painmanagement.PainVisitStatus;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the {@code #pain-management-summary} HTMX card on {@code /patient}
 * and non-HTMX {@code /patient/spine-visits}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainVisitsSummary} records returned by {@code PainVisitService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4 merged with local PostgreSQL table
 * {@code pain_management_manual_visits}). Strictly visits/referral-focused with zero placeholder
 * procedure or medication counts.
 *
 * @param status derived {@link PainVisitStatus}
 * @param statusBadgeLabel status pill text ({@code "Visit Scheduled"} for 1 visit,
 *     {@code "N Scheduled"} for {@code N > 1}, {@code "Ready to Schedule"}, or
 *     {@code "Not Scheduled"})
 * @param upcomingCount total count of upcoming Epic and manual Pain Management visits
 * @param nextVisitFormatted formatted date (and time when known) of the earliest upcoming visit, or
 *     {@code null}
 * @param nextClinicianName resolved clinician/specialist name for the earliest upcoming visit, or
 *     {@code null}
 * @param nextClinicName clinic name for the earliest upcoming visit, or {@code null}
 * @param nextVisitOutsideLog {@code true} when the earliest upcoming visit is a local outside log
 * @param hasOutsideVisits {@code true} when at least one local outside visit exists (upcoming or
 *     past)
 * @param activeReferral formatted newest active referral when {@code upcomingCount == 0}
 * @param schedulingPhone plain-text scheduling phone fallback label
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 */
public record PainManagementSummaryView(
        PainVisitStatus status,
        String statusBadgeLabel,
        int upcomingCount,
        @Nullable String nextVisitFormatted,
        @Nullable String nextClinicianName,
        @Nullable String nextClinicName,
        boolean nextVisitOutsideLog,
        boolean hasOutsideVisits,
        @Nullable PainReferralView activeReferral,
        String schedulingPhone,
        String schedulingPhoneHref) {}
