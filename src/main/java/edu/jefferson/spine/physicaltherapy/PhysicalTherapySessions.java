package edu.jefferson.spine.physicaltherapy;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain aggregate representing a patient's upcoming Physical Therapy visits, first page of
 * merged completed sessions, conditional active PT referral fallback, latest-rated relief readout,
 * embedded location autocomplete suggestions, and clinic-timezone visit date bounds.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, {@code Location}, and conditional {@code ServiceRequest} reads, merged
 * with local PostgreSQL tables {@code physical_therapy_manual_sessions} and {@code physical_therapy_epic_session_ratings}.
 * Contains zero UI copy or date formatting.
 *
 * @param status derived {@link PhysicalTherapyStatus} across all five supported PT states
 * @param upcomingVisits upcoming matched PT visits sorted chronologically ascending
 * @param firstCompletedPage first stateless page of merged completed PT sessions sorted
 *     newest-first
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 * @param latestReliefRating most recent rated session's relief across the merged lookback window,
 *     or {@code null} when zero sessions are rated
 * @param locationSuggestions deduplicated clinic autocomplete suggestions ({@code Epic} winning on
 *     normalized clinic name, sorted newest-first)
 * @param minVisitDate inclusive lower bound for manual session dates ({@code today - lookbackDays}
 *     in clinic timezone)
 * @param maxVisitDate inclusive upper bound for manual session dates ({@code today} in clinic
 *     timezone)
 */
public record PhysicalTherapySessions(
        PhysicalTherapyStatus status,
        List<PhysicalTherapySession> upcomingVisits,
        PhysicalTherapyCompletedPage firstCompletedPage,
        @Nullable PhysicalTherapyReferral activeReferral,
        @Nullable PhysicalTherapyReliefRating latestReliefRating,
        List<PhysicalTherapyLocationSuggestion> locationSuggestions,
        LocalDate minVisitDate,
        LocalDate maxVisitDate) {

    /**
     * Compact constructor enforcing immutable upcoming visit and location suggestion lists.
     */
    public PhysicalTherapySessions {
        upcomingVisits = List.copyOf(upcomingVisits);
        locationSuggestions = List.copyOf(locationSuggestions);
    }
}
