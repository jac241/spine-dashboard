package edu.jefferson.spine.web.presenter;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.painmanagement.PainReferral;
import edu.jefferson.spine.painmanagement.PainVisit;
import edu.jefferson.spine.painmanagement.PainVisitStatus;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.painmanagement.PainVisitsSummary;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainManagementPresenter} verifying single vs. multi-visit headings and
 * badges, Maps/telehealth/phone/PreCheck-In resolution, referral and empty states, and absence of
 * placeholder procedure or medication counts.
 */
class PainManagementPresenterTest {

    @Test
    void formatsSingleUpcomingVisitWithMapsPhoneAndPreCheckInHintOrPortalUrl() {
        PainVisit inPerson = new PainVisit(
                "pain-1",
                "booked",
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
        PainVisitsOverview overview = new PainVisitsOverview(PainVisitStatus.VISIT_SCHEDULED, List.of(inPerson), null);

        PainManagementPresenter hintPresenter = presenter(null);
        PainVisitsView view = hintPresenter.presentVisits(overview);
        assertThat(view.visitsHeading()).isEqualTo("Next Pain Visit");
        assertThat(view.upcomingCount()).isEqualTo(1);
        assertThat(view.activeReferral()).isNull();
        PainVisitCardView card = view.upcomingVisits().getFirst();
        assertThat(card.formattedDateTime()).isEqualTo("Jan 9 · 1:30 PM EST");
        assertThat(card.streetAddress()).isEqualTo("909 Walnut St, Suite 200, Philadelphia, PA 19107");
        assertThat(card.mapsUrl()).startsWith("https://maps.google.com/?q=");
        assertThat(card.clinicPhoneHref()).isEqualTo("2159556500");
        assertThat(card.showPreCheckIn()).isTrue();
        assertThat(card.preCheckInUrl()).isNull();

        PainManagementSummaryView summary =
                hintPresenter.presentSummary(new PainVisitsSummary(PainVisitStatus.VISIT_SCHEDULED, 1, inPerson, null));
        assertThat(summary.statusBadgeLabel()).isEqualTo("Visit Scheduled");
        assertThat(summary.nextVisitFormatted()).isEqualTo("Jan 9 · 1:30 PM EST");
        assertThat(summary.nextClinicianName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(summary.nextClinicName()).isEqualTo("Jefferson Pain Center");

        PainManagementPresenter portalPresenter = presenter("https://mychart.jeffersonhealth.org/precheckin");
        PainVisitCardView portalCard =
                portalPresenter.presentVisits(overview).upcomingVisits().getFirst();
        assertThat(portalCard.preCheckInUrl()).isEqualTo("https://mychart.jeffersonhealth.org/precheckin");
    }

    @Test
    void formatsMultipleVisitsWithPluralHeadingCountBadgeAndTelehealthSuppression() {
        PainVisit first = new PainVisit(
                "pain-1",
                "arrived",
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
                "pain-2",
                "booked",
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
        PainVisitsView view =
                p.presentVisits(new PainVisitsOverview(PainVisitStatus.VISIT_SCHEDULED, List.of(first, second), null));
        assertThat(view.visitsHeading()).isEqualTo("Upcoming Pain Visits");
        assertThat(view.upcomingCount()).isEqualTo(2);
        assertThat(view.upcomingVisits().getFirst().streetAddress()).isNull();
        assertThat(view.upcomingVisits().getFirst().mapsUrl()).isNull();
        assertThat(view.upcomingVisits().getFirst().telehealth()).isTrue();
        assertThat(view.upcomingVisits().getFirst().showPreCheckIn()).isFalse();
        assertThat(view.upcomingVisits().get(1).streetAddress()).isEqualTo("111 S 11th St");

        PainManagementSummaryView summary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.VISIT_SCHEDULED, 2, first, null));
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

        PainVisitsView refView =
                p.presentVisits(new PainVisitsOverview(PainVisitStatus.READY_TO_SCHEDULE, List.of(), referral));
        assertThat(refView.activeReferral()).isNotNull();
        assertThat(refView.activeReferral().authoredDateFormatted()).isEqualTo("Dec 30, 2026");
        assertThat(refView.activeReferral().schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(refView.activeReferral().schedulingPhoneHref()).isEqualTo("18005333669");

        PainManagementSummaryView refSummary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.READY_TO_SCHEDULE, 0, null, referral));
        assertThat(refSummary.statusBadgeLabel()).isEqualTo("Ready to Schedule");
        assertThat(refSummary.activeReferral()).isNotNull();

        PainVisitsView emptyView =
                p.presentVisits(new PainVisitsOverview(PainVisitStatus.NOT_SCHEDULED, List.of(), null));
        assertThat(emptyView.upcomingVisits()).isEmpty();
        assertThat(emptyView.activeReferral()).isNull();
        assertThat(emptyView.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");

        PainManagementSummaryView emptySummary =
                p.presentSummary(new PainVisitsSummary(PainVisitStatus.NOT_SCHEDULED, 0, null, null));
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

    private static PainManagementPresenter presenter(@Nullable String portalUrl) {
        return new PainManagementPresenter(
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(portalUrl)),
                PainManagementProperties.defaults());
    }
}
