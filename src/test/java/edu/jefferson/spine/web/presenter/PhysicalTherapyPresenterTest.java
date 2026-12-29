package edu.jefferson.spine.web.presenter;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyCompletedPage;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyLocationSuggestion;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReferral;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySession;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionSource;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessions;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for {@link PhysicalTherapyPresenter} covering all five {@link PhysicalTherapyStatus} badges,
 * merged Epic + manual cards, relief summary formatting ({@code +40%}, {@code 0%}, {@code Worse},
 * unrated), autocomplete suggestions, and stateless pagination metadata pass-through.
 */
class PhysicalTherapyPresenterTest {

    @Test
    void formatsSummaryBadgesDatesAndLatestReliefAcrossAllFiveStates() {
        PhysicalTherapyPresenter presenter = createPresenter("https://mychart.example/precheck");

        PhysicalTherapySummaryView both = presenter.presentSummary(new PhysicalTherapySummary(
                PhysicalTherapyStatus.UPCOMING_AND_COMPLETED,
                Instant.parse("2027-01-07T15:00:00Z"),
                "Moss-Magee Spine PT",
                2,
                12,
                Instant.parse("2026-12-28T15:00:00Z"),
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                null));
        assertThat(both.statusBadgeLabel()).isEqualTo("Scheduled");
        assertThat(both.nextVisitFormatted()).isEqualTo("Jan 7 · 10:00 AM EST");
        assertThat(both.latestCompletedDateFormatted()).isEqualTo("Dec 28, 2026");
        assertThat(both.latestRelief()).isNotNull();
        assertThat(both.latestRelief().headlineText()).isEqualTo("+40%");
        assertThat(both.latestRelief().detailText()).isEqualTo("40% better");
        assertThat(both.latestRelief().tone()).isEqualTo("positive");

        PhysicalTherapySummaryView upcomingOnly = presenter.presentSummary(new PhysicalTherapySummary(
                PhysicalTherapyStatus.UPCOMING_ONLY,
                Instant.parse("2027-01-11T16:00:00Z"),
                "Moss-Magee Spine PT",
                1,
                0,
                null,
                null,
                null));
        assertThat(upcomingOnly.statusBadgeLabel()).isEqualTo("Scheduled");
        assertThat(upcomingOnly.latestRelief()).isNull();

        PhysicalTherapySummaryView referral = presenter.presentSummary(new PhysicalTherapySummary(
                PhysicalTherapyStatus.REFERRAL_ACTIVE,
                null,
                null,
                0,
                0,
                null,
                null,
                new PhysicalTherapyReferral(
                        "ref-pt",
                        "Dr. Hannah Lee, MD",
                        "Moss-Magee Spine PT",
                        "Moss-Magee Spine PT Evaluation",
                        Instant.parse("2026-12-28T15:00:00Z"))));
        assertThat(referral.statusBadgeLabel()).isEqualTo("Ready to Schedule");
        assertThat(referral.activeReferral()).isNotNull();
        assertThat(referral.activeReferral().schedulingPhoneHref()).isEqualTo("18005333669");

        PhysicalTherapySummaryView completedOnly = presenter.presentSummary(new PhysicalTherapySummary(
                PhysicalTherapyStatus.COMPLETED_ONLY,
                null,
                null,
                0,
                1,
                Instant.parse("2026-12-28T15:00:00Z"),
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0),
                null));
        assertThat(completedOnly.statusBadgeLabel()).isEqualTo("Not Scheduled");
        assertThat(completedOnly.latestRelief()).isNotNull();
        assertThat(completedOnly.latestRelief().headlineText()).isEqualTo("0%");
        assertThat(completedOnly.latestRelief().detailText()).isEqualTo("0% change");

        PhysicalTherapySummaryView none = presenter.presentSummary(
                new PhysicalTherapySummary(PhysicalTherapyStatus.NO_RECORDS, null, null, 0, 0, null, null, null));
        assertThat(none.statusBadgeLabel()).isEqualTo("Not Scheduled");
        assertThat(none.latestRelief()).isNull();
        assertThat(presenter.presentReliefSummary(
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.WORSE, 0)))
                .satisfies(view -> {
                    assertThat(view.headlineText()).isEqualTo("Worse");
                    assertThat(view.detailText()).isEqualTo("Worse");
                    assertThat(view.tone()).isEqualTo("negative");
                });
    }

    @Test
    void formatsUpcomingEpicAndManualCardsWithUrlsAndAutocomplete() {
        PhysicalTherapyPresenter presenter = createPresenter("https://mychart.example/precheck");
        UUID manualId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        PhysicalTherapySession upcoming = new PhysicalTherapySession(
                PhysicalTherapySessionSource.EPIC,
                null,
                "pt-up-1",
                "booked",
                null,
                false,
                LocalDate.of(2027, 1, 7),
                Instant.parse("2027-01-07T15:00:00Z"),
                Instant.parse("2027-01-07T15:45:00Z"),
                null,
                "Alex Rivera, PT, DPT",
                "Physical Therapist · Physical Therapy",
                "Moss-Magee Spine PT",
                "1513 Race St",
                "1513 Race St, Philadelphia, PA 19102",
                "215-587-3000",
                "Spine PT Session",
                false,
                null);
        PhysicalTherapySession epicCompleted = new PhysicalTherapySession(
                PhysicalTherapySessionSource.EPIC,
                null,
                "pt-past-1",
                "fulfilled",
                12,
                true,
                LocalDate.of(2026, 12, 28),
                Instant.parse("2026-12-28T15:00:00Z"),
                Instant.parse("2026-12-28T15:45:00Z"),
                null,
                "Alex Rivera, PT, DPT",
                "Physical Therapist · Physical Therapy",
                "Moss-Magee Spine PT",
                "1513 Race St",
                "1513 Race St, Philadelphia, PA 19102",
                "215-587-3000",
                "McKenzie Extension & Core",
                false,
                null);
        PhysicalTherapySession manualCompleted = new PhysicalTherapySession(
                PhysicalTherapySessionSource.MANUAL,
                manualId,
                null,
                "manual",
                13,
                true,
                LocalDate.of(2026, 12, 29),
                Instant.parse("2026-12-29T05:00:00Z"),
                null,
                PhysicalTherapyModality.UNSURE,
                null,
                null,
                "Ivy Rehab — South Philly",
                null,
                null,
                null,
                "Unsure",
                false,
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));

        PhysicalTherapySessionsView view = presenter.presentSessions(
                new PhysicalTherapySessions(
                        PhysicalTherapyStatus.UPCOMING_AND_COMPLETED,
                        List.of(upcoming),
                        new PhysicalTherapyCompletedPage(List.of(manualCompleted, epicCompleted), 1, 7, 13, true, 2),
                        null,
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        List.of(new PhysicalTherapyLocationSuggestion(
                                "Moss-Magee Spine PT",
                                "1513 Race St, Philadelphia, PA 19102",
                                "Alex Rivera, PT, DPT",
                                LocalDate.of(2026, 12, 28),
                                PhysicalTherapySessionSource.EPIC)),
                        LocalDate.of(2026, 7, 1),
                        LocalDate.of(2026, 12, 28)),
                "Elena Vance");

        PhysicalTherapySessionCardView upCard = view.upcomingVisits().getFirst();
        assertThat(upCard.formattedDateTime()).isEqualTo("Jan 7 · 10:00 AM EST");
        assertThat(upCard.mapsUrl()).startsWith("https://maps.google.com/?q=1513+Race+St");
        assertThat(upCard.showPreCheckIn()).isTrue();
        assertThat(upCard.ratingActionUrl()).isNull();

        PhysicalTherapySessionCardView manualCard =
                view.firstCompletedPage().sessions().getFirst();
        assertThat(manualCard.source()).isEqualTo(PhysicalTherapySessionSource.MANUAL);
        assertThat(manualCard.domId()).isEqualTo("pt-card-manual-" + manualId);
        assertThat(manualCard.ratingActionUrl())
                .isEqualTo("/patient/physical-therapy/sessions/" + manualId + "/rating");
        assertThat(manualCard.editUrl()).isEqualTo("/patient/physical-therapy/sessions/" + manualId + "/edit");
        assertThat(manualCard.deleteUrl()).isEqualTo("/patient/physical-therapy/sessions/" + manualId);
        assertThat(manualCard.reliefSummaryLabel()).isEqualTo("40% better");
        assertThat(manualCard.formattedDateTime()).isEqualTo("Dec 29, 2026");

        PhysicalTherapySessionCardView epicCard =
                view.firstCompletedPage().sessions().get(1);
        assertThat(epicCard.source()).isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(epicCard.domId()).isEqualTo("pt-card-epic-pt-past-1");
        assertThat(epicCard.ratingActionUrl()).isEqualTo("/patient/physical-therapy/epic-sessions/pt-past-1/rating");
        assertThat(epicCard.editUrl()).isNull();
        assertThat(epicCard.deleteUrl()).isNull();
        assertThat(epicCard.reliefOutcome()).isNull();

        assertThat(view.modalities()).hasSize(8).contains(PhysicalTherapyModality.UNSURE);
        assertThat(view.minVisitDateIso()).isEqualTo("2026-07-01");
        assertThat(view.maxVisitDateIso()).isEqualTo("2026-12-28");
        assertThat(view.locationSuggestions()).singleElement().satisfies(s -> {
            assertThat(s.epicSource()).isTrue();
            assertThat(s.clinicName()).isEqualTo("Moss-Magee Spine PT");
        });
    }

    private static PhysicalTherapyPresenter createPresenter(String portalUrl) {
        return new PhysicalTherapyPresenter(
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(portalUrl)),
                PhysicalTherapyProperties.defaults());
    }
}
