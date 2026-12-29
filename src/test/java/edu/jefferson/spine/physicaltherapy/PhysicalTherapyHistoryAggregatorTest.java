package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyHistoryAggregator.MergedCompletedPhysicalTherapySession;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for {@link PhysicalTherapyHistoryAggregator} covering merged reverse-chronological sorting,
 * latest-rated relief selection, unified visit numbering, and deduplicated location autocomplete.
 */
class PhysicalTherapyHistoryAggregatorTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final LocalDate BASE_DATE = LocalDate.of(2026, 12, 20);
    private static final UUID PATIENT_UUID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Test
    void mergesSortsFindsLatestReliefAndResolvesVisitNumbersAcrossSources() {
        Instant epicOlderStart = Instant.parse("2026-12-18T15:00:00Z"); // Dec 18 10:00 AM EST
        Instant epicNewestStart = Instant.parse("2026-12-20T16:00:00Z"); // Dec 20 11:00 AM EST

        FhirAppointmentSummary epicNewestUnrated = appt("epic-b", "fulfilled", epicNewestStart, "loc-1", "Moss", false);
        FhirAppointmentSummary epicOlderRated = appt("epic-a", "fulfilled", epicOlderStart, "loc-1", "Moss", false);

        PhysicalTherapyManualSessionEntity manualMid = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                LocalDate.of(2026, 12, 19),
                PhysicalTherapyModality.AQUATIC_THERAPY,
                "Ivy Rehab",
                "Dana Kim, PT",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));

        List<MergedCompletedPhysicalTherapySession> merged = PhysicalTherapyHistoryAggregator.mergeAndSortCompleted(
                List.of(epicNewestUnrated, epicOlderRated),
                Map.of("epic-a", PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.WORSE, 0)),
                List.of(manualMid),
                CLINIC_ZONE);

        assertThat(merged)
                .extracting(MergedCompletedPhysicalTherapySession::tieBreakId)
                .containsExactly("epic-b", manualMid.getId().toString(), "epic-a");
        assertThat(PhysicalTherapyHistoryAggregator.findLatestReliefRating(merged))
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));
        assertThat(PhysicalTherapyHistoryAggregator.findVisitNumber(
                        merged, PhysicalTherapySessionSource.EPIC, "epic-b"))
                .isEqualTo(3);
        assertThat(PhysicalTherapyHistoryAggregator.findVisitNumber(
                        merged,
                        PhysicalTherapySessionSource.MANUAL,
                        manualMid.getId().toString()))
                .isEqualTo(2);
        assertThat(PhysicalTherapyHistoryAggregator.findVisitNumber(
                        merged, PhysicalTherapySessionSource.EPIC, "epic-a"))
                .isEqualTo(1);
        assertThat(PhysicalTherapyHistoryAggregator.findVisitNumber(
                        merged, PhysicalTherapySessionSource.MANUAL, "epic-b"))
                .isNull();
        assertThat(PhysicalTherapyHistoryAggregator.findVisitNumber(
                        merged, PhysicalTherapySessionSource.EPIC, "missing"))
                .isNull();
    }

    @Test
    void deduplicatesLocationsWithEpicPrecedenceSuppressesTelehealthAddressAndOrdersNewestFirst() {
        PhysicalTherapyVisitClassifier classifier =
                new PhysicalTherapyVisitClassifier(PhysicalTherapyProperties.defaults());
        FhirAppointmentSummary upcomingTelehealth = appt(
                "epic-tele",
                "booked",
                Instant.parse("2026-12-22T15:00:00Z"),
                "loc-tele",
                "Jefferson Telehealth PT",
                true);
        FhirAppointmentSummary completedEpicCenter = appt(
                "epic-center",
                "fulfilled",
                Instant.parse("2026-12-18T15:00:00Z"),
                "loc-center",
                "Moss-Magee PT — Center City",
                false);
        PhysicalTherapyManualSessionEntity manualDupOlder = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                BASE_DATE.minusDays(5),
                PhysicalTherapyModality.UNSURE,
                "moss-magee  pt — center city",
                "Fallback Manual Therapist",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0));
        PhysicalTherapyManualSessionEntity manualIvy = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                BASE_DATE,
                PhysicalTherapyModality.LUMBAR_STABILIZATION,
                "Ivy Rehab — South Philly",
                "Dana Kim, PT",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 30));

        Map<String, FhirLocationDetails> locations = Map.of(
                "loc-tele",
                new FhirLocationDetails("loc-tele", "Jefferson Telehealth PT", "Virtual", "Virtual Visit", null, true),
                "loc-center",
                new FhirLocationDetails(
                        "loc-center",
                        "Moss-Magee PT — Center City",
                        "1513 Race St",
                        "1513 Race St, Philadelphia, PA 19102",
                        "215-587-3000",
                        false));

        List<PhysicalTherapyLocationSuggestion> suggestions = PhysicalTherapyHistoryAggregator.buildLocationSuggestions(
                List.of(upcomingTelehealth),
                List.of(completedEpicCenter),
                List.of(manualDupOlder, manualIvy),
                PractitionerDirectory.empty(),
                locations,
                classifier,
                CLINIC_ZONE);

        assertThat(suggestions)
                .extracting(PhysicalTherapyLocationSuggestion::clinicName)
                .containsExactly("Jefferson Telehealth PT", "Ivy Rehab — South Philly", "Moss-Magee PT — Center City");

        assertThat(suggestions.getFirst().streetAddress()).isNull();
        assertThat(suggestions.getFirst().source()).isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(suggestions.get(1).source()).isEqualTo(PhysicalTherapySessionSource.MANUAL);
        assertThat(suggestions.get(1).lastTherapistName()).isEqualTo("Dana Kim, PT");
        assertThat(suggestions.get(2).source()).isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(suggestions.get(2).streetAddress()).isEqualTo("1513 Race St, Philadelphia, PA 19102");
        assertThat(suggestions.get(2).lastTherapistName()).isEqualTo("Alex Rivera, PT, DPT");
    }

    private static FhirAppointmentSummary appt(
            String id, String status, Instant start, String locId, String locDisplay, boolean telehealth) {
        return new FhirAppointmentSummary(
                id,
                status,
                start,
                start.plus(Duration.ofMinutes(45)),
                "PT Session",
                "Therapy Session",
                List.of("Appointment"),
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                List.of(),
                "prac-rivera",
                "Alex Rivera, PT, DPT",
                locId,
                locDisplay,
                telehealth);
    }
}
