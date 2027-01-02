package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainProcedureAggregator} covering clinic-local calendar-date merging,
 * null Epic dates last, deterministic tie-breakers, and decoupled 3-tier clinic suggestion
 * deduplication with Unicode whitespace normalization.
 */
class PainProcedureAggregatorTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");

    @Test
    void mergesByClinicLocalDateDescWithNullsLastAndDeterministicTieBreakers() {
        // 2026-11-16T02:00:00Z is 2026-11-15 21:00 EST in America/New_York
        PainProcedure epicSameDayLate = epicProcedure(
                "epic-late",
                "Diagnostic L4\u2013L5 Medial Branch Block",
                Instant.parse("2026-11-16T02:00:00Z"),
                "Dr. Priya Nair, MD",
                "Jefferson Pain Center");
        PainProcedure epicSameDayEarly = epicProcedure(
                "epic-early",
                "Lumbar Epidural Steroid Injection",
                Instant.parse("2026-11-15T14:00:00Z"),
                "Dr. Priya Nair, MD",
                "Jefferson Pain Center");
        PainProcedure epicSameInstantB =
                epicProcedure("epic-tie-b", "Facet Joint Injection", Instant.parse("2026-10-01T15:00:00Z"), null, null);
        PainProcedure epicSameInstantA = epicProcedure(
                "epic-tie-a", "Trigger Point Injection", Instant.parse("2026-10-01T15:00:00Z"), null, null);
        PainProcedure epicNullB = epicProcedure("epic-null-b", "Caudal Injection", null, null, null);
        PainProcedure epicNullA = epicProcedure("epic-null-a", "Discogram", null, null, null);

        PainManagementManualProcedureEntity manualSameDay = manualProcedure(
                PainProcedureType.MILD_PROCEDURE,
                LocalDate.of(2026, 11, 15),
                PainReliefLevel.SIGNIFICANT,
                false,
                6,
                PainReliefDurationUnit.WEEKS,
                "Rothman Orthopaedics",
                "Dr. Morales");
        PainManagementManualProcedureEntity manualNewer = manualProcedure(
                PainProcedureType.INTRACEPT_PROCEDURE,
                LocalDate.of(2026, 12, 1),
                PainReliefLevel.PARTIAL,
                true,
                null,
                null,
                "Penn Pain Medicine",
                "Dr. Lee");

        List<PainProcedure> merged = PainProcedureAggregator.mergeProcedures(
                List.of(epicNullB, epicSameInstantB, epicSameDayEarly, epicNullA, epicSameDayLate, epicSameInstantA),
                List.of(manualSameDay, manualNewer),
                CLINIC_ZONE);

        assertThat(merged)
                .extracting(proc -> proc.source() == PainProcedureSource.EPIC
                        ? proc.fhirProcedureId()
                        : String.valueOf(proc.manualProcedureId()))
                .containsExactly(
                        manualNewer.getId().toString(),
                        "epic-late",
                        "epic-early",
                        manualSameDay.getId().toString(),
                        "epic-tie-a",
                        "epic-tie-b",
                        "epic-null-a",
                        "epic-null-b");

        assertThat(merged.get(1).performedDate()).isEqualTo(LocalDate.of(2026, 11, 15));
        assertThat(merged.get(0).reliefLevel()).isEqualTo(PainReliefLevel.PARTIAL);
        assertThat(merged.get(0).reliefStillActive()).isTrue();
        assertThat(merged.get(3).reliefDurationValue()).isEqualTo(6);
        assertThat(merged.get(3).reliefDurationUnit()).isEqualTo(PainReliefDurationUnit.WEEKS);
    }

    @Test
    void buildsDecoupledSuggestionsWithEpicOverRecentOverSuggestedAndUnicodeNormalization() {
        PainProcedure epicNoPerformer = epicProcedure(
                "epic-1", "Lumbar ESI", Instant.parse("2026-11-10T15:00:00Z"), null, "Jefferson\u00A0Pain   Center");
        PainProcedure epicEarlier = epicProcedure(
                "epic-2",
                "SI Joint Injection",
                Instant.parse("2026-09-01T15:00:00Z"),
                "Dr. Epic Earlier, MD",
                "Jefferson Pain Center");

        PainManagementManualProcedureEntity manualOverlap = manualProcedure(
                PainProcedureType.MEDIAL_BRANCH_BLOCK,
                LocalDate.of(2026, 11, 20),
                PainReliefLevel.MINIMAL,
                false,
                null,
                null,
                "jefferson pain center",
                "Dr. Local Override");
        PainManagementManualProcedureEntity manualRecentProc = manualProcedure(
                PainProcedureType.RADIOFREQUENCY_ABLATION,
                LocalDate.of(2026, 10, 5),
                PainReliefLevel.SIGNIFICANT,
                true,
                null,
                null,
                "Rothman Orthopaedics \u2014 Pain Management",
                "Dr. Procedure Specialist");
        PainManagementManualVisitEntity manualRecentVisitOlder = new PainManagementManualVisitEntity(
                UUID.randomUUID(),
                LocalDate.of(2026, 8, 1),
                LocalTime.of(9, 0),
                "Penn Pain Medicine \u2014 Tuttleman",
                "Dr. Visit Specialist",
                null);
        PainManagementManualVisitEntity manualSameClinicOlder = new PainManagementManualVisitEntity(
                UUID.randomUUID(),
                LocalDate.of(2026, 9, 1),
                LocalTime.of(10, 0),
                "rothman\u00A0orthopaedics \u2014 pain management",
                "Dr. Older Visit Specialist",
                null);

        List<PainClinicSuggestion> suggestions = PainProcedureAggregator.buildClinicSuggestions(
                List.of(epicNoPerformer, epicEarlier),
                List.of(manualOverlap, manualRecentProc),
                List.of(manualRecentVisitOlder, manualSameClinicOlder),
                List.of(
                        "Rothman Orthopaedics \u2014 Pain Management",
                        "Penn Pain Medicine \u2014 Tuttleman",
                        "Main Line Pain Care",
                        "   "),
                CLINIC_ZONE);

        assertThat(suggestions).hasSize(4);

        // 1. Epic wins over Recent; keeps Epic performer from earlier procedure since newer had null
        assertThat(suggestions.get(0).source()).isEqualTo(PainClinicSuggestion.Source.EPIC);
        assertThat(suggestions.get(0).clinicName()).isEqualTo("Jefferson\u00A0Pain   Center");
        assertThat(suggestions.get(0).lastSpecialistName()).isEqualTo("Dr. Epic Earlier, MD");

        // 2. Recent manual procedures + visits sorted newest-first, deduplicated with NBSP normalization
        assertThat(suggestions.get(1).source()).isEqualTo(PainClinicSuggestion.Source.RECENT);
        assertThat(suggestions.get(1).clinicName()).isEqualTo("Rothman Orthopaedics \u2014 Pain Management");
        assertThat(suggestions.get(1).lastSpecialistName()).isEqualTo("Dr. Procedure Specialist");

        assertThat(suggestions.get(2).source()).isEqualTo(PainClinicSuggestion.Source.RECENT);
        assertThat(suggestions.get(2).clinicName()).isEqualTo("Penn Pain Medicine \u2014 Tuttleman");
        assertThat(suggestions.get(2).lastSpecialistName()).isEqualTo("Dr. Visit Specialist");

        // 3. Suggested fallback only for unseen clinics
        assertThat(suggestions.get(3).source()).isEqualTo(PainClinicSuggestion.Source.SUGGESTED);
        assertThat(suggestions.get(3).clinicName()).isEqualTo("Main Line Pain Care");
        assertThat(suggestions.get(3).lastSpecialistName()).isNull();
    }

    @Test
    void fallsBackToRecentClinicianWhenEpicProcedureHasNoPerformer() {
        PainProcedure epicNoPerformer = epicProcedure(
                "epic-only", "Lumbar ESI", Instant.parse("2026-11-10T15:00:00Z"), null, "Jefferson Pain Center");
        PainManagementManualVisitEntity recentVisit = new PainManagementManualVisitEntity(
                UUID.randomUUID(),
                LocalDate.of(2026, 11, 1),
                null,
                "jefferson pain center",
                "Dr. Fallback Nair, MD",
                null);

        List<PainClinicSuggestion> suggestions = PainProcedureAggregator.buildClinicSuggestions(
                List.of(epicNoPerformer), List.of(), List.of(recentVisit), List.of(), CLINIC_ZONE);

        assertThat(suggestions).singleElement().satisfies(suggestion -> {
            assertThat(suggestion.source()).isEqualTo(PainClinicSuggestion.Source.EPIC);
            assertThat(suggestion.lastSpecialistName()).isEqualTo("Dr. Fallback Nair, MD");
        });
    }

    @Test
    void prefersLaterVisitTimeOverLaterCreatedAtOnSameDateForClinicSpecialist() {
        LocalDate sameDate = LocalDate.of(2026, 11, 12);
        // Afternoon visit inserted first; morning visit inserted second.
        PainManagementManualVisitEntity afternoonVisit = new PainManagementManualVisitEntity(
                UUID.randomUUID(), sameDate, LocalTime.of(15, 0), "Rothman Pain Center", "Dr. Afternoon, MD", null);
        PainManagementManualVisitEntity morningVisit = new PainManagementManualVisitEntity(
                UUID.randomUUID(), sameDate, LocalTime.of(9, 0), "Rothman Pain Center", "Dr. Morning, MD", null);

        List<PainClinicSuggestion> suggestions = PainProcedureAggregator.buildClinicSuggestions(
                List.of(), List.of(), List.of(morningVisit, afternoonVisit), List.of(), CLINIC_ZONE);

        assertThat(suggestions).singleElement().satisfies(suggestion -> {
            assertThat(suggestion.source()).isEqualTo(PainClinicSuggestion.Source.RECENT);
            assertThat(suggestion.lastSpecialistName()).isEqualTo("Dr. Afternoon, MD");
        });
    }

    private static PainProcedure epicProcedure(
            String id,
            String title,
            @Nullable Instant performedAt,
            @Nullable String performerName,
            @Nullable String locationName) {
        return new PainProcedure(
                PainProcedureSource.EPIC,
                null,
                id,
                title,
                null,
                null,
                null,
                performedAt != null ? LocalDate.ofInstant(performedAt, CLINIC_ZONE) : null,
                performedAt,
                performerName,
                locationName,
                null,
                null,
                null,
                null,
                null);
    }

    private static PainManagementManualProcedureEntity manualProcedure(
            PainProcedureType type,
            LocalDate date,
            PainReliefLevel reliefLevel,
            boolean stillActive,
            @Nullable Integer durationValue,
            @Nullable PainReliefDurationUnit durationUnit,
            @Nullable String clinicName,
            @Nullable String performerName) {
        return new PainManagementManualProcedureEntity(
                UUID.randomUUID(),
                new PainManagementManualProcedureInput(
                        type,
                        null,
                        null,
                        date,
                        reliefLevel,
                        stillActive,
                        durationValue,
                        durationUnit,
                        clinicName,
                        performerName));
    }
}
