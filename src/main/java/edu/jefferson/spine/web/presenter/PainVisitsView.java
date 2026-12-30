package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.painmanagement.PainVisitStatus;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the {@code #pain-visits} HTMX fragment on
 * {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainVisitsOverview} records returned by {@code PainVisitService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4 merged with local PostgreSQL table
 * {@code pain_management_manual_visits} and static {@code spine.outpatient.pain.suggested-clinics}).
 * Contains zero placeholder procedure or medication counts.
 *
 * @param status derived {@link PainVisitStatus}
 * @param visitsHeading section heading ({@code "Next Pain Visit"} for 1 visit,
 *     {@code "Upcoming Pain Visits"} otherwise)
 * @param upcomingCount total number of upcoming Epic and manual Pain Management visits
 * @param upcomingVisits immutable list of formatted upcoming visit cards ordered chronologically
 *     ascending
 * @param pastManualVisits immutable list of formatted past outside visit cards ordered newest-first
 * @param activeReferral formatted newest active referral when {@code upcomingVisits} is empty
 * @param clinicSuggestions deduplicated embedded autocomplete suggestions ordered {@code Epic} &gt;
 *     {@code Recent} &gt; {@code Suggested}
 * @param minVisitDateIso inclusive lower bound ISO date ({@code today - 730 days})
 * @param maxVisitDateIso inclusive upper bound ISO date ({@code today + 365 days})
 * @param defaultVisitDateIso default create form ISO date ({@code today})
 * @param schedulingPhone plain-text scheduling phone fallback label
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 */
public record PainVisitsView(
        PainVisitStatus status,
        String visitsHeading,
        int upcomingCount,
        List<PainVisitCardView> upcomingVisits,
        List<PainVisitCardView> pastManualVisits,
        @Nullable PainReferralView activeReferral,
        List<PainClinicSuggestionView> clinicSuggestions,
        String minVisitDateIso,
        String maxVisitDateIso,
        String defaultVisitDateIso,
        String schedulingPhone,
        String schedulingPhoneHref) {

    public PainVisitsView {
        upcomingVisits = List.copyOf(upcomingVisits);
        pastManualVisits = List.copyOf(pastManualVisits);
        clinicSuggestions = List.copyOf(clinicSuggestions);
    }
}
