package edu.jefferson.spine.web.presenter;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.pt.PtCompletedPage;
import edu.jefferson.spine.pt.PtReferral;
import edu.jefferson.spine.pt.PtSession;
import edu.jefferson.spine.pt.PtSessions;
import edu.jefferson.spine.pt.PtStatus;
import edu.jefferson.spine.pt.PtSummary;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for {@link PhysicalTherapyPresenter} covering all four {@link PtStatus} badges,
 * upcoming vs. completed date formatting, Maps/PreCheck-In rules, referral formatting, and
 * stateless pagination metadata pass-through.
 */
class PhysicalTherapyPresenterTest {

    @Test
    void formatsSummaryBadgesAndDatesAcrossAllFourStates() {
        PhysicalTherapyPresenter presenter = createPresenter("https://mychart.example/precheck");

        PtSummaryView both = presenter.presentSummary(new PtSummary(
                PtStatus.UPCOMING_AND_COMPLETED,
                Instant.parse("2027-01-07T15:00:00Z"),
                "Moss-Magee Spine PT",
                2,
                12,
                Instant.parse("2026-12-28T15:00:00Z"),
                null));
        assertThat(both.statusBadgeLabel()).isEqualTo("Scheduled");
        assertThat(both.nextVisitFormatted()).isEqualTo("Jan 7 · 10:00 AM EST");
        assertThat(both.latestCompletedDateFormatted()).isEqualTo("Dec 28, 2026");

        PtSummaryView upcomingOnly = presenter.presentSummary(new PtSummary(
                PtStatus.UPCOMING_ONLY,
                Instant.parse("2027-01-11T16:00:00Z"),
                "Moss-Magee Spine PT",
                1,
                0,
                null,
                null));
        assertThat(upcomingOnly.statusBadgeLabel()).isEqualTo("Scheduled");
        assertThat(upcomingOnly.latestCompletedDateFormatted()).isNull();

        PtSummaryView referral = presenter.presentSummary(new PtSummary(
                PtStatus.REFERRAL_ACTIVE,
                null,
                null,
                0,
                0,
                null,
                new PtReferral(
                        "ref-pt",
                        "Dr. Hannah Lee, MD",
                        "Moss-Magee Spine PT",
                        "Moss-Magee Spine PT Evaluation",
                        Instant.parse("2026-12-28T15:00:00Z"))));
        assertThat(referral.statusBadgeLabel()).isEqualTo("Ready to Schedule");
        assertThat(referral.activeReferral()).isNotNull();
        assertThat(referral.activeReferral().authoredDateFormatted()).isEqualTo("Dec 28, 2026");
        assertThat(referral.activeReferral().schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(referral.activeReferral().schedulingPhoneHref()).isEqualTo("18005333669");

        PtSummaryView none = presenter.presentSummary(new PtSummary(PtStatus.NO_RECORDS, null, null, 0, 0, null, null));
        assertThat(none.statusBadgeLabel()).isEqualTo("Not Scheduled");
        assertThat(none.activeReferral()).isNull();
    }

    @Test
    void formatsUpcomingAndCompletedSessionsAndPreservesPagination() {
        PhysicalTherapyPresenter presenter = createPresenter("https://mychart.example/precheck");

        PtSession upcoming = new PtSession(
                "pt-up-1",
                "booked",
                null,
                false,
                Instant.parse("2027-01-07T15:00:00Z"),
                Instant.parse("2027-01-07T15:45:00Z"),
                "Alex Rivera, PT, DPT",
                "Physical Therapist · Physical Therapy",
                "Moss-Magee Spine PT",
                "1513 Race St",
                "1513 Race St, Philadelphia, PA 19102",
                "215-587-3000",
                "Spine PT Session",
                false);
        PtSession completed = new PtSession(
                "pt-past-1",
                "fulfilled",
                12,
                true,
                Instant.parse("2026-12-28T15:00:00Z"),
                Instant.parse("2026-12-28T15:45:00Z"),
                "Alex Rivera, PT, DPT",
                "Physical Therapist · Physical Therapy",
                "Moss-Magee Spine PT",
                "1513 Race St",
                "1513 Race St, Philadelphia, PA 19102",
                "215-587-3000",
                "McKenzie Extension & Core",
                false);

        PtSessionsView view = presenter.presentSessions(
                new PtSessions(
                        PtStatus.UPCOMING_AND_COMPLETED,
                        List.of(upcoming),
                        new PtCompletedPage(List.of(completed), 1, 7, 12, true, 2),
                        null),
                "Elena Vance");

        PtSessionCardView upCard = view.upcomingVisits().getFirst();
        assertThat(upCard.formattedDateTime()).isEqualTo("Jan 7 · 10:00 AM EST");
        assertThat(upCard.mapsUrl()).startsWith("https://maps.google.com/?q=1513+Race+St");
        assertThat(upCard.clinicPhoneHref()).isEqualTo("2155873000");
        assertThat(upCard.showPreCheckIn()).isTrue();
        assertThat(upCard.preCheckInUrl()).isEqualTo("https://mychart.example/precheck");

        PtSessionCardView compCard = view.firstCompletedPage().sessions().getFirst();
        assertThat(compCard.visitNumber()).isEqualTo(12);
        assertThat(compCard.formattedDateTime()).isEqualTo("Dec 28, 2026");
        assertThat(compCard.showPreCheckIn()).isFalse();
        assertThat(compCard.preCheckInUrl()).isNull();
        assertThat(view.firstCompletedPage().remainingCount()).isEqualTo(7);
        assertThat(view.firstCompletedPage().totalCompletedCount()).isEqualTo(12);
        assertThat(view.firstCompletedPage().hasMore()).isTrue();
        assertThat(view.firstCompletedPage().nextPage()).isEqualTo(2);
    }

    private static PhysicalTherapyPresenter createPresenter(String portalUrl) {
        return new PhysicalTherapyPresenter(
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(portalUrl)),
                PhysicalTherapyProperties.defaults());
    }
}
