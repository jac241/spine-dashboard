package edu.jefferson.spine.web.presenter;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.painmanagement.PainClinicSuggestion;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainProcedureSource;
import edu.jefferson.spine.painmanagement.PainProcedureType;
import edu.jefferson.spine.painmanagement.PainProceduresOverview;
import edu.jefferson.spine.painmanagement.PainReferral;
import edu.jefferson.spine.painmanagement.PainReliefDurationUnit;
import edu.jefferson.spine.painmanagement.PainReliefLevel;
import edu.jefferson.spine.painmanagement.PainVisit;
import edu.jefferson.spine.painmanagement.PainVisitSource;
import edu.jefferson.spine.painmanagement.PainVisitStatus;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.painmanagement.PainVisitsSummary;
import edu.jefferson.spine.painmanagement.SpinalLaterality;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainManagementPresenter} verifying single vs. multi-visit headings and
 * badges, manual outside visits (timed and timeless), past outside visit formatting, Maps/
 * telehealth/phone/PreCheck-In resolution, summary badges, and absence of placeholder procedure or
 * medication counts.
 */
class PainManagementPresenterTest {

    private static final LocalDate MIN_DATE = LocalDate.of(2025, 1, 6);
    private static final LocalDate MAX_DATE = LocalDate.of(2028, 1, 6);
    private static final LocalDate DEFAULT_DATE = LocalDate.of(2027, 1, 6);

    @Test
    void formatsSingleUpcomingVisitWithMapsPhoneAndPreCheckInHintOrPortalUrl() {
        PainVisit inPerson = new PainVisit(
                PainVisitSource.EPIC,
                null,
                "pain-1",
                "booked",
                LocalDate.of(2027, 1, 9),
                LocalTime.of(13, 30),
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Dr. Priya Nair, MD",
                "Pain Management",
                "Jefferson Pain Center",
                "909 Walnut St, Suite 200",
                "909 Walnut St, Suite 200, Philadelphia, PA 19107",
                "215-955-6500",
                "Injection follow-up",
                false);
        PainVisitsOverview overview = new PainVisitsOverview(
                PainVisitStatus.VISIT_SCHEDULED,
                List.of(inPerson),
                List.of(),
                null,
                List.of(),
                MIN_DATE,
                MAX_DATE,
                DEFAULT_DATE);

        PainManagementPresenter hintPresenter = presenter(null);
        PainVisitsView view = hintPresenter.presentVisits(overview);
        assertThat(view.visitsHeading()).isEqualTo("Next Pain Visit");
        assertThat(view.upcomingCount()).isEqualTo(1);
        assertThat(view.activeReferral()).isNull();
        PainVisitCardView card = view.upcomingVisits().getFirst();
        assertThat(card.source()).isEqualTo(PainVisitSource.EPIC);
        assertThat(card.domId()).isEqualTo("pain-visit-epic-pain-1");
        assertThat(card.formattedDateTime()).isEqualTo("Jan 9 · 1:30 PM EST");
        assertThat(card.streetAddress()).isEqualTo("909 Walnut St, Suite 200, Philadelphia, PA 19107");
        assertThat(card.mapsUrl()).startsWith("https://maps.google.com/?q=");
        assertThat(card.clinicPhoneHref()).isEqualTo("2159556500");
        assertThat(card.showPreCheckIn()).isTrue();
        assertThat(card.preCheckInUrl()).isNull();
        assertThat(card.editUrl()).isNull();
        assertThat(card.deleteUrl()).isNull();

        PainManagementSummaryView summary = hintPresenter.presentSummary(
                new PainVisitsSummary(PainVisitStatus.VISIT_SCHEDULED, 1, inPerson, null, false));
        assertThat(summary.statusBadgeLabel()).isEqualTo("Visit Scheduled");
        assertThat(summary.nextVisitFormatted()).isEqualTo("Jan 9 · 1:30 PM EST");
        assertThat(summary.nextClinicianName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(summary.nextClinicName()).isEqualTo("Jefferson Pain Center");
        assertThat(summary.nextVisitOutsideLog()).isFalse();
        assertThat(summary.hasOutsideVisits()).isFalse();

        PainManagementPresenter portalPresenter = presenter("https://mychart.jeffersonhealth.org/precheckin");
        PainVisitCardView portalCard =
                portalPresenter.presentVisits(overview).upcomingVisits().getFirst();
        assertThat(portalCard.preCheckInUrl()).isEqualTo("https://mychart.jeffersonhealth.org/precheckin");
    }

    @Test
    void formatsManualUpcomingTimelessPastVisitsAndSummaryOutsideFlags() {
        UUID timelessId = UUID.randomUUID();
        UUID pastId = UUID.randomUUID();
        PainVisit timelessUpcoming = new PainVisit(
                PainVisitSource.MANUAL,
                timelessId,
                null,
                "manual",
                LocalDate.of(2027, 1, 14),
                null,
                null,
                null,
                null,
                null,
                "Rothman Orthopaedics — Pain Management",
                null,
                null,
                null,
                "Initial pain consult",
                false);
        PainVisit pastTimed = new PainVisit(
                PainVisitSource.MANUAL,
                pastId,
                null,
                "manual",
                LocalDate.of(2026, 12, 18),
                LocalTime.of(10, 30),
                Instant.parse("2026-12-18T15:30:00Z"),
                null,
                "Dr. J. Morales, MD",
                null,
                "Penn Pain Medicine — Tuttleman",
                null,
                null,
                null,
                null,
                false);
        PainClinicSuggestion suggestion = new PainClinicSuggestion(
                "Rothman Orthopaedics — Pain Management", null, null, PainClinicSuggestion.Source.SUGGESTED);

        PainManagementPresenter p = presenter(null);
        PainVisitsView view = p.presentVisits(new PainVisitsOverview(
                PainVisitStatus.VISIT_SCHEDULED,
                List.of(timelessUpcoming),
                List.of(pastTimed),
                null,
                List.of(suggestion),
                MIN_DATE,
                MAX_DATE,
                DEFAULT_DATE));

        PainVisitCardView upcomingCard = view.upcomingVisits().getFirst();
        assertThat(upcomingCard.manualSource()).isTrue();
        assertThat(upcomingCard.domId()).isEqualTo("pain-visit-manual-" + timelessId);
        assertThat(upcomingCard.formattedDateTime()).isEqualTo("Jan 14, 2027");
        assertThat(upcomingCard.clinicianName()).isNull();
        assertThat(upcomingCard.showPreCheckIn()).isFalse();
        assertThat(upcomingCard.mapsUrl()).isNull();
        assertThat(upcomingCard.editUrl()).isEqualTo("/patient/pain-management/visits/" + timelessId + "/edit");
        assertThat(upcomingCard.deleteUrl()).isEqualTo("/patient/pain-management/visits/" + timelessId);

        PainVisitCardView pastCard = view.pastManualVisits().getFirst();
        assertThat(pastCard.formattedDateTime()).isEqualTo("Dec 18, 2026 · 10:30 AM");
        assertThat(pastCard.clinicianName()).isEqualTo("Dr. J. Morales, MD");

        assertThat(view.clinicSuggestions()).singleElement().satisfies(s -> {
            assertThat(s.suggestedSource()).isTrue();
            assertThat(s.epicSource()).isFalse();
            assertThat(s.recentSource()).isFalse();
        });

        PainManagementSummaryView summary = p.presentSummary(
                new PainVisitsSummary(PainVisitStatus.VISIT_SCHEDULED, 1, timelessUpcoming, null, true));
        assertThat(summary.nextVisitFormatted()).isEqualTo("Jan 14, 2027");
        assertThat(summary.nextClinicianName()).isNull();
        assertThat(summary.nextVisitOutsideLog()).isTrue();
        assertThat(summary.hasOutsideVisits()).isTrue();
    }

    @Test
    void formatsMultipleVisitsWithPluralHeadingCountBadgeAndTelehealthSuppression() {
        PainVisit first = new PainVisit(
                PainVisitSource.EPIC,
                null,
                "pain-1",
                "arrived",
                LocalDate.of(2027, 1, 9),
                LocalTime.of(13, 30),
                Instant.parse("2027-01-09T18:30:00Z"),
                null,
                "Dr. Priya Nair, MD",
                "Pain Management",
                "Jefferson Pain Center",
                "909 Walnut St",
                "909 Walnut St, Philadelphia, PA 19107",
                "215-955-6500",
                "Follow-up",
                true);
        PainVisit second = new PainVisit(
                PainVisitSource.EPIC,
                null,
                "pain-2",
                "booked",
                LocalDate.of(2027, 1, 19),
                LocalTime.of(10, 0),
                Instant.parse("2027-01-19T15:00:00Z"),
                null,
                "Dr. Physiatry, MD",
                "PM&R",
                "Jefferson PM&R",
                "111 S 11th St",
                null,
                null,
                "Injection consult",
                false);

        PainManagementPresenter p = presenter(null);
        PainVisitsView view = p.presentVisits(new PainVisitsOverview(
                PainVisitStatus.VISIT_SCHEDULED,
                List.of(first, second),
                List.of(),
                null,
                List.of(),
                MIN_DATE,
                MAX_DATE,
                DEFAULT_DATE));
        assertThat(view.visitsHeading()).isEqualTo("Upcoming Pain Visits");
        assertThat(view.upcomingCount()).isEqualTo(2);
        assertThat(view.upcomingVisits().getFirst().streetAddress()).isNull();
        assertThat(view.upcomingVisits().getFirst().mapsUrl()).isNull();
        assertThat(view.upcomingVisits().getFirst().telehealth()).isTrue();
        assertThat(view.upcomingVisits().getFirst().showPreCheckIn()).isFalse();
        assertThat(view.upcomingVisits().get(1).streetAddress()).isEqualTo("111 S 11th St");

        PainManagementSummaryView summary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.VISIT_SCHEDULED, 2, first, null, false));
        assertThat(summary.statusBadgeLabel()).isEqualTo("2 Scheduled");
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.nextClinicianName()).isEqualTo("Dr. Priya Nair, MD");
    }

    @Test
    void formatsReadyToScheduleAndNotScheduledAndOmitsProcedureOrMedicationCounts() {
        PainReferral referral = new PainReferral(
                "ref-pain",
                "Dr. Hannah Lee, MD",
                "Jefferson Pain Center",
                "Pain Management Consultation",
                Instant.parse("2026-12-30T19:00:00Z"));
        PainManagementPresenter p = presenter(null);

        PainVisitsView refView = p.presentVisits(new PainVisitsOverview(
                PainVisitStatus.READY_TO_SCHEDULE,
                List.of(),
                List.of(),
                referral,
                List.of(),
                MIN_DATE,
                MAX_DATE,
                DEFAULT_DATE));
        assertThat(refView.activeReferral()).isNotNull();
        assertThat(refView.activeReferral().authoredDateFormatted()).isEqualTo("Dec 30, 2026");
        assertThat(refView.activeReferral().schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(refView.activeReferral().schedulingPhoneHref()).isEqualTo("18005333669");

        PainManagementSummaryView refSummary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.READY_TO_SCHEDULE, 0, null, referral, false));
        assertThat(refSummary.statusBadgeLabel()).isEqualTo("Ready to Schedule");
        assertThat(refSummary.activeReferral()).isNotNull();

        PainVisitsView emptyView = p.presentVisits(new PainVisitsOverview(
                PainVisitStatus.NOT_SCHEDULED,
                List.of(),
                List.of(),
                null,
                List.of(),
                MIN_DATE,
                MAX_DATE,
                DEFAULT_DATE));
        assertThat(emptyView.upcomingVisits()).isEmpty();
        assertThat(emptyView.activeReferral()).isNull();
        assertThat(emptyView.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");

        PainManagementSummaryView emptySummary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.NOT_SCHEDULED, 0, null, null, false));
        assertThat(emptySummary.statusBadgeLabel()).isEqualTo("Not Scheduled");
        assertThat(emptySummary.nextVisitFormatted()).isNull();

        List<String> summaryComponents = Arrays.stream(PainManagementSummaryView.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
        assertThat(summaryComponents)
                .noneMatch(name -> name.toLowerCase(Locale.ROOT).contains("procedure"));
        assertThat(summaryComponents)
                .noneMatch(name -> name.toLowerCase(Locale.ROOT).contains("medication"));
    }

    @Test
    void formatsProceduresForEpicWithoutFabricatedFieldsAndManualWithAnatomyAndDuration() {
        PainManagementPresenter p = presenter(null);
        UUID manualWoreOffId = UUID.randomUUID();
        UUID manualActiveId = UUID.randomUUID();
        UUID manualNotSureId = UUID.randomUUID();
        UUID manualNoReliefId = UUID.randomUUID();
        List<PainProcedure> procedures = List.of(
                new PainProcedure(
                        PainProcedureSource.EPIC,
                        null,
                        "proc-mbb",
                        "Diagnostic L4\u2013L5 Medial Branch Block",
                        null,
                        null,
                        null,
                        LocalDate.of(2026, 11, 15),
                        Instant.parse("2026-11-15T15:30:00Z"),
                        "Dr. Priya Nair, MD",
                        "Jefferson Pain Center",
                        "Lumbar spine",
                        null,
                        null,
                        null,
                        null),
                new PainProcedure(
                        PainProcedureSource.EPIC,
                        null,
                        "proc-no-meta",
                        "Lumbar ESI",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null),
                new PainProcedure(
                        PainProcedureSource.MANUAL,
                        manualWoreOffId,
                        null,
                        PainProcedureType.MILD_PROCEDURE.displayLabel(),
                        PainProcedureType.MILD_PROCEDURE,
                        "L4\u2013L5, L5\u2013S1",
                        SpinalLaterality.BILATERAL,
                        LocalDate.of(2026, 10, 20),
                        null,
                        "Dr. J. Morales, MD",
                        "Rothman Pain",
                        null,
                        PainReliefLevel.SIGNIFICANT,
                        false,
                        1,
                        PainReliefDurationUnit.WEEKS),
                new PainProcedure(
                        PainProcedureSource.MANUAL,
                        manualActiveId,
                        null,
                        PainProcedureType.INTRACEPT_PROCEDURE.displayLabel(),
                        PainProcedureType.INTRACEPT_PROCEDURE,
                        "L4, L5",
                        null,
                        LocalDate.of(2026, 10, 10),
                        null,
                        null,
                        null,
                        null,
                        PainReliefLevel.PARTIAL,
                        true,
                        null,
                        null),
                new PainProcedure(
                        PainProcedureSource.MANUAL,
                        manualNotSureId,
                        null,
                        PainProcedureType.SACROILIAC_JOINT_INJECTION.displayLabel(),
                        PainProcedureType.SACROILIAC_JOINT_INJECTION,
                        null,
                        SpinalLaterality.LEFT,
                        LocalDate.of(2026, 9, 10),
                        null,
                        null,
                        null,
                        null,
                        PainReliefLevel.MINIMAL,
                        false,
                        null,
                        null),
                new PainProcedure(
                        PainProcedureSource.MANUAL,
                        manualNoReliefId,
                        null,
                        PainProcedureType.UNSURE.displayLabel(),
                        PainProcedureType.UNSURE,
                        null,
                        null,
                        LocalDate.of(2026, 8, 1),
                        null,
                        null,
                        null,
                        null,
                        PainReliefLevel.NO_RELIEF,
                        false,
                        null,
                        null));

        PainProceduresView view = p.presentProcedures(new PainProceduresOverview(
                procedures,
                List.of(new PainClinicSuggestion(
                        "Jefferson Pain Center", null, "Dr. Priya Nair, MD", PainClinicSuggestion.Source.EPIC)),
                LocalDate.of(1990, 1, 1),
                DEFAULT_DATE,
                DEFAULT_DATE));
        assertThat(view.isEmpty()).isFalse();
        assertThat(view.procedureCount()).isEqualTo(6);
        assertThat(view.clinicSuggestions()).hasSize(1);
        assertThat(view.minProcedureDateIso()).isEqualTo("1990-01-01");

        PainProcedureCardView first = view.procedures().get(0);
        assertThat(first.manualSource()).isFalse();
        assertThat(first.domId()).isEqualTo("pain-procedure-epic-proc-mbb");
        assertThat(first.fhirProcedureId()).isEqualTo("proc-mbb");
        assertThat(first.title()).isEqualTo("Diagnostic L4\u2013L5 Medial Branch Block");
        assertThat(first.performedDateFormatted()).isEqualTo("Nov 15, 2026");
        assertThat(first.performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(first.locationName()).isEqualTo("Jefferson Pain Center");
        assertThat(first.bodySite()).isEqualTo("Lumbar spine");
        assertThat(first.reliefLevel()).isNull();
        assertThat(first.reliefLabel()).isNull();
        assertThat(first.reliefDurationLabel()).isNull();
        assertThat(first.editUrl()).isNull();
        assertThat(first.deleteUrl()).isNull();

        PainProcedureCardView second = view.procedures().get(1);
        assertThat(second.performedDateFormatted()).isNull();
        assertThat(second.performerName()).isNull();
        assertThat(second.locationName()).isNull();
        assertThat(second.bodySite()).isNull();

        PainProcedureCardView woreOff = view.procedures().get(2);
        assertThat(woreOff.manualSource()).isTrue();
        assertThat(woreOff.domId()).isEqualTo("pain-procedure-manual-" + manualWoreOffId);
        assertThat(woreOff.anatomySummary()).isEqualTo("L4\u2013L5, L5\u2013S1 \u00b7 Bilateral");
        assertThat(woreOff.reliefLabel()).isEqualTo("Significant (60%+)");
        assertThat(woreOff.reliefDurationLabel()).isEqualTo("Wore off after 1 Week");
        assertThat(woreOff.editUrl()).isEqualTo("/patient/pain-management/procedures/" + manualWoreOffId + "/edit");
        assertThat(woreOff.deleteUrl()).isEqualTo("/patient/pain-management/procedures/" + manualWoreOffId);

        PainProcedureCardView stillActive = view.procedures().get(3);
        assertThat(stillActive.anatomySummary()).isEqualTo("L4, L5");
        assertThat(stillActive.reliefDurationLabel()).isEqualTo("Still active");

        PainProcedureCardView notSure = view.procedures().get(4);
        assertThat(notSure.anatomySummary()).isEqualTo("Left");
        assertThat(notSure.reliefDurationLabel()).isEqualTo("Duration not sure");

        PainProcedureCardView noRelief = view.procedures().get(5);
        assertThat(noRelief.anatomySummary()).isNull();
        assertThat(noRelief.reliefLabel()).isEqualTo("No Relief");
        assertThat(noRelief.reliefDurationLabel()).isNull();

        PainProceduresView empty = p.presentProcedures(
                new PainProceduresOverview(List.of(), List.of(), LocalDate.of(1990, 1, 1), DEFAULT_DATE, DEFAULT_DATE));
        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.procedureCount()).isZero();
    }

    @Test
    void formatsMedicationsInClinicTimezoneWithoutInventingDatesOrHoldOrReliefFields() {
        PainManagementPresenter p = presenter(null);
        List<PainMedication> medications = List.of(
                new PainMedication(
                        "med-gaba",
                        "Gabapentin 300 mg oral capsule",
                        "Take 1 capsule by mouth three times daily for nerve pain.",
                        Instant.parse("2026-12-10T02:00:00Z"),
                        "Dr. Priya Nair, MD"),
                new PainMedication("med-no-meta", "Meloxicam 15 mg oral tablet", null, null, null));

        PainMedicationsView view = p.presentMedications(medications);
        assertThat(view.isEmpty()).isFalse();
        assertThat(view.medicationCount()).isEqualTo(2);

        PainMedicationCardView first = view.medications().getFirst();
        assertThat(first.fhirMedicationRequestId()).isEqualTo("med-gaba");
        assertThat(first.title()).isEqualTo("Gabapentin 300 mg oral capsule");
        assertThat(first.dosageInstruction()).isEqualTo("Take 1 capsule by mouth three times daily for nerve pain.");
        assertThat(first.authoredDateFormatted()).isEqualTo("Dec 9, 2026");
        assertThat(first.requesterDisplay()).isEqualTo("Dr. Priya Nair, MD");

        PainMedicationCardView second = view.medications().get(1);
        assertThat(second.dosageInstruction()).isNull();
        assertThat(second.authoredDateFormatted()).isNull();
        assertThat(second.requesterDisplay()).isNull();

        PainMedicationsView empty = p.presentMedications(List.of());
        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.medicationCount()).isZero();

        List<String> cardComponents = Arrays.stream(PainMedicationCardView.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
        assertThat(cardComponents).noneMatch(name -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.contains("relief")
                    || lower.contains("hold")
                    || lower.contains("badge")
                    || lower.contains("status");
        });
    }

    private static PainManagementPresenter presenter(@Nullable String portalUrl) {
        return new PainManagementPresenter(
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(portalUrl)),
                PainManagementProperties.defaults());
    }
}
