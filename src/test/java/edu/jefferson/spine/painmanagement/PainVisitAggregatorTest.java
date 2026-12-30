package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import edu.jefferson.spine.fhir.FhirResolvedActiveReferral;
import edu.jefferson.spine.fhir.FhirResolvedUpcomingVisit;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for {@link PainVisitAggregator} covering date-derived upcoming/past
 * classification, timeless-first upcoming merging, newest-first past sorting, deduplicated clinic
 * autocomplete suggestions ({@code Epic > Recent > Suggested}), {@code DEFAULT_CLINICIAN_TEAM}
 * stripping, same-date {@code visitTime} specialist tie-breaking, and empty configured suggestions.
 */
class PainVisitAggregatorTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final LocalDate CLINIC_TODAY = LocalDate.of(2027, 1, 6);
    private static final LocalTime CLINIC_NOW = LocalTime.of(10, 0);
    private static final UUID PATIENT_UUID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void classifiesSameDayTimelessTimedAndPastDatesInClinicTimezone() {
        assertThat(PainVisitAggregator.classifyTiming(CLINIC_TODAY.plusDays(1), null, CLINIC_TODAY, CLINIC_NOW))
                .isEqualTo(PainVisitTiming.UPCOMING);
        assertThat(PainVisitAggregator.classifyTiming(CLINIC_TODAY.minusDays(1), null, CLINIC_TODAY, CLINIC_NOW))
                .isEqualTo(PainVisitTiming.PAST);
        assertThat(PainVisitAggregator.classifyTiming(CLINIC_TODAY, null, CLINIC_TODAY, CLINIC_NOW))
                .isEqualTo(PainVisitTiming.UPCOMING);
        assertThat(PainVisitAggregator.classifyTiming(CLINIC_TODAY, LocalTime.of(10, 0), CLINIC_TODAY, CLINIC_NOW))
                .isEqualTo(PainVisitTiming.UPCOMING);
        assertThat(PainVisitAggregator.classifyTiming(CLINIC_TODAY, LocalTime.of(9, 59), CLINIC_TODAY, CLINIC_NOW))
                .isEqualTo(PainVisitTiming.PAST);
    }

    @Test
    void mergesUpcomingTimelessFirstAndSortsPastNewestFirstWithNullTimeLast() {
        FhirResolvedUpcomingVisit epicToday = new FhirResolvedUpcomingVisit(
                "pain-epic-today",
                "booked",
                Instant.parse("2027-01-06T16:30:00Z"), // 11:30 AM EST
                Instant.parse("2027-01-06T17:00:00Z"),
                "Dr. Priya Nair, MD",
                "Pain Management",
                "Jefferson Pain Center",
                "909 Walnut St",
                "909 Walnut St, Philadelphia, PA 19107",
                "215-955-6500",
                "Follow-up",
                false);
        PainManagementManualVisitEntity todayTimeless = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY, null, "Outside Clinic Today", null, "No time set");
        PainManagementManualVisitEntity todayTimed = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY, LocalTime.of(10, 0), "Exact Now Clinic", "Dr. Exact, MD", null);

        List<PainVisit> upcoming = PainVisitAggregator.mergeUpcomingVisits(
                List.of(epicToday), List.of(todayTimed, todayTimeless), CLINIC_ZONE);

        assertThat(upcoming)
                .extracting(PainVisit::clinicName)
                .containsExactly("Outside Clinic Today", "Exact Now Clinic", "Jefferson Pain Center");
        assertThat(upcoming.getFirst().start()).isNull();
        assertThat(upcoming.getFirst().clinicianName()).isNull();
        assertThat(upcoming.getFirst().source()).isEqualTo(PainVisitSource.MANUAL);

        PainManagementManualVisitEntity todayPast = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY, LocalTime.of(9, 59), "Earlier Today Clinic", "Dr. Earlier, MD", null);
        PainManagementManualVisitEntity yesterdayTimed = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(1), LocalTime.of(14, 0), "Yesterday Clinic", null, null);
        PainManagementManualVisitEntity yesterdayTimeless = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(1), null, "Yesterday Timeless", null, null);

        List<PainVisit> past = PainVisitAggregator.sortPastManualVisits(
                List.of(yesterdayTimeless, yesterdayTimed, todayPast), CLINIC_ZONE);

        assertThat(past)
                .extracting(PainVisit::clinicName)
                .containsExactly("Earlier Today Clinic", "Yesterday Clinic", "Yesterday Timeless");
    }

    @Test
    void deduplicatesSuggestionsDropsFallbackTeamUsesVisitTimeTieBreakAndSupportsEmptyDefaults() {
        FhirResolvedUpcomingVisit epicNoRealSpecialist = new FhirResolvedUpcomingVisit(
                "pain-epic-1",
                "booked",
                Instant.parse("2027-01-12T15:00:00Z"),
                Instant.parse("2027-01-12T15:30:00Z"),
                PainVisitService.DEFAULT_CLINICIAN_TEAM,
                null,
                "Jefferson Pain Center \u2014 Center City",
                "833 Chestnut St",
                "833 Chestnut St, Philadelphia, PA 19107",
                null,
                "Pain consult",
                false);
        FhirResolvedActiveReferral referral = new FhirResolvedActiveReferral(
                "ref-pain-1",
                "Dr. Lee",
                "Jefferson Referral Clinic",
                "Pain Consult",
                Instant.parse("2026-12-28T14:00:00Z"));

        // Matching Epic clinic with Unicode/extra whitespace provides real specialist fallback
        PainManagementManualVisitEntity matchingEpic = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(10),
                null,
                "\u2003jefferson\u00A0\u00A0pain center \u2014 center city  ",
                "Dr. Real Specialist, MD",
                null);
        // Same-date manual visits: afternoon specialist must win over morning even when listed second
        PainManagementManualVisitEntity afternoonVisit = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(1),
                LocalTime.of(14, 0),
                "Same Day Clinic",
                "Dr. Afternoon, MD",
                null);
        PainManagementManualVisitEntity morningVisit = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(1),
                LocalTime.of(9, 0),
                "Same Day Clinic",
                "Dr. Morning, MD",
                null);
        PainManagementManualVisitEntity recentMatchingSuggested = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(7),
                null,
                "rothman orthopaedics \u2014 pain management",
                "Dr. J. Morales, MD",
                null);

        List<String> configuredDefaults = List.of(
                "Jefferson Pain Center \u2014 Center City",
                "Rothman Orthopaedics \u2014 Pain Management",
                "Penn Pain Medicine \u2014 Tuttleman");

        List<PainClinicSuggestion> suggestions = PainVisitAggregator.buildClinicSuggestions(
                List.of(epicNoRealSpecialist),
                referral,
                List.of(morningVisit, afternoonVisit, recentMatchingSuggested, matchingEpic),
                configuredDefaults,
                PainVisitService.DEFAULT_CLINICIAN_TEAM,
                CLINIC_ZONE);

        assertThat(suggestions)
                .extracting(PainClinicSuggestion::clinicName, PainClinicSuggestion::source)
                .containsExactly(
                        tuple("Jefferson Pain Center \u2014 Center City", PainClinicSuggestion.Source.EPIC),
                        tuple("Jefferson Referral Clinic", PainClinicSuggestion.Source.EPIC),
                        tuple("Same Day Clinic", PainClinicSuggestion.Source.RECENT),
                        tuple("rothman orthopaedics \u2014 pain management", PainClinicSuggestion.Source.RECENT),
                        tuple("Penn Pain Medicine \u2014 Tuttleman", PainClinicSuggestion.Source.SUGGESTED));

        PainClinicSuggestion epicSuggestion = suggestions.getFirst();
        assertThat(epicSuggestion.streetAddress()).isEqualTo("833 Chestnut St, Philadelphia, PA 19107");
        assertThat(epicSuggestion.lastSpecialistName()).isEqualTo("Dr. Real Specialist, MD");
        assertThat(epicSuggestion.lastSpecialistName()).isNotEqualTo(PainVisitService.DEFAULT_CLINICIAN_TEAM);

        assertThat(suggestions)
                .filteredOn(s -> "Same Day Clinic".equals(s.clinicName()))
                .singleElement()
                .satisfies(s -> assertThat(s.lastSpecialistName()).isEqualTo("Dr. Afternoon, MD"));

        // Empty configured suggested-clinics disables static defaults cleanly
        List<PainClinicSuggestion> withoutDefaults = PainVisitAggregator.buildClinicSuggestions(
                List.of(epicNoRealSpecialist),
                null,
                List.of(matchingEpic),
                List.of(),
                PainVisitService.DEFAULT_CLINICIAN_TEAM,
                CLINIC_ZONE);
        assertThat(withoutDefaults).noneMatch(s -> s.source() == PainClinicSuggestion.Source.SUGGESTED);
    }
}
