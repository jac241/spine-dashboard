package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the hydrated {@code /patient/physical-therapy/sessions} HTMX
 * fragment.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter}
 * combining {@code patientDisplayName} from the server-side {@code SpineUserPrincipal} with pure
 * domain {@code PhysicalTherapySessions} records returned by {@code PhysicalTherapyService} (live Epic FHIR R4
 * or loopback demo HAPI FHIR R4 reads merged with local PostgreSQL {@code physical_therapy_manual_sessions} and
 * {@code physical_therapy_epic_session_ratings}).
 *
 * @param patientDisplayName authenticated patient display name from {@code SpineUserPrincipal}
 * @param status derived {@link PhysicalTherapyStatus} across all five supported PT states
 * @param upcomingVisits upcoming matched PT visits sorted chronologically ascending
 * @param firstCompletedPage first stateless page of merged completed PT sessions sorted
 *     newest-first
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 * @param latestRelief latest-rated session relief readout across the merged window, or {@code null}
 *     when zero sessions are rated
 * @param locationSuggestions deduplicated {@code Previous PT Locations} autocomplete options
 * @param minVisitDateIso ISO {@code yyyy-MM-dd} lower bound for date inputs
 * @param maxVisitDateIso ISO {@code yyyy-MM-dd} upper bound (clinic today) for date inputs
 * @param modalities closed 8-value {@link PhysicalTherapyModality} catalog in display order
 * @param schedulingPhone plain-text scheduling phone number fallback
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record PhysicalTherapySessionsView(
        String patientDisplayName,
        PhysicalTherapyStatus status,
        List<PhysicalTherapySessionCardView> upcomingVisits,
        PhysicalTherapyCompletedPageView firstCompletedPage,
        @Nullable PhysicalTherapyReferralView activeReferral,
        @Nullable PhysicalTherapyReliefSummaryView latestRelief,
        List<PhysicalTherapyLocationSuggestionView> locationSuggestions,
        String minVisitDateIso,
        String maxVisitDateIso,
        List<PhysicalTherapyModality> modalities,
        String schedulingPhone,
        String schedulingPhoneHref) {

    /**
     * Compact constructor enforcing immutable lists.
     */
    public PhysicalTherapySessionsView {
        upcomingVisits = List.copyOf(upcomingVisits);
        locationSuggestions = List.copyOf(locationSuggestions);
        modalities = List.copyOf(modalities);
    }
}
