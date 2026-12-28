package edu.jefferson.spine.web.presenter;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.outpatient.OutpatientSchedule;
import edu.jefferson.spine.outpatient.OutpatientStatus;
import edu.jefferson.spine.outpatient.SpineReferral;
import edu.jefferson.spine.outpatient.SpineVisit;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for {@link OutpatientDashboardPresenter} and {@link ClinicalDisplayFormatter}
 * covering EST/EDT clinic timezone formatting, Maps/telehealth suppression, {@code tel:}
 * sanitization, PreCheck-In link vs. hint vs. hidden behavior, and surgery-free banner wording.
 */
class OutpatientDashboardPresenterTest {

    @Test
    void formatsEstAndEdtVisitsMapsLinksPhoneHrefAndPreCheckInRules() {
        OutpatientDashboardPresenter presenter = createPresenter(null);
        SpineVisit bookedPhysical = new SpineVisit(
                "a1",
                "booked",
                Instant.parse("2027-01-06T15:30:00Z"), // 10:30 AM EST
                Instant.parse("2027-01-06T16:00:00Z"),
                "Dr. Marcus Thorne, MD",
                "Attending Spine Surgeon · Orthopedic Spine",
                "Jefferson Spine Clinic",
                "111 S. 11th St, Suite 400",
                "111 S. 11th St, Suite 400, Philadelphia, PA 19107",
                "215-955-7000",
                "MRI review",
                false);
        SpineVisit arrivedTelehealth = new SpineVisit(
                "a2",
                "arrived",
                Instant.parse("2027-07-15T14:00:00Z"), // 10:00 AM EDT
                null,
                "Maya Patel, PA-C",
                "Spine Physician Assistant",
                "Jefferson Video Visit",
                "Ignored street line on telehealth",
                "Ignored formatted address",
                "(800) 533-3669",
                "Video Visit",
                true);

        OutpatientDashboardView view = presenter.present(
                new OutpatientSchedule(
                        OutpatientStatus.VISIT_SCHEDULED, null, List.of(bookedPhysical, arrivedTelehealth), null),
                "Elena Vance");

        assertThat(view.statusBanner().status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(view.statusBanner().pillLabel()).isEqualTo("Visit Scheduled");
        assertThat(view.statusBanner().message())
                .isEqualTo("You have 2 upcoming spine visits — next on January 6.")
                .doesNotContainIgnoringCase("surgery");

        SpineVisitCardView first = view.spineVisits().getFirst();
        assertThat(first.formattedDateTime()).isEqualTo("Jan 6 · 10:30 AM EST");
        assertThat(first.streetAddress()).isEqualTo("111 S. 11th St, Suite 400, Philadelphia, PA 19107");
        assertThat(first.mapsUrl()).startsWith("https://maps.google.com/?q=111+S.+11th+St");
        assertThat(first.clinicPhoneHref()).isEqualTo("2159557000");
        assertThat(first.showPreCheckIn()).isTrue();
        assertThat(first.preCheckInUrl()).isNull();

        SpineVisitCardView second = view.spineVisits().get(1);
        assertThat(second.formattedDateTime()).isEqualTo("Jul 15 · 10:00 AM EDT");
        assertThat(second.streetAddress()).isNull();
        assertThat(second.mapsUrl()).isNull();
        assertThat(second.clinicPhoneHref()).isEqualTo("8005333669");
        assertThat(second.showPreCheckIn()).isFalse();
        assertThat(second.preCheckInUrl()).isNull();

        OutpatientDashboardView withPortal = createPresenter("https://mychart.example/precheck")
                .present(
                        new OutpatientSchedule(OutpatientStatus.VISIT_SCHEDULED, null, List.of(bookedPhysical), null),
                        "Elena Vance");
        assertThat(withPortal.statusBanner().message()).isEqualTo("Your next spine visit is on January 6.");
        assertThat(withPortal.spineVisits().getFirst().preCheckInUrl()).isEqualTo("https://mychart.example/precheck");
    }

    @Test
    void formatsSurgeryReferralAndEmptyStatesWithoutPrematureSurgeryCopy() {
        OutpatientDashboardPresenter presenter = createPresenter(null);

        OutpatientDashboardView surgeryView = presenter.present(
                new OutpatientSchedule(
                        OutpatientStatus.SURGERY_SCHEDULED, Instant.parse("2027-02-10T12:30:00Z"), List.of(), null),
                "Robert Chen");
        assertThat(surgeryView.statusBanner().pillLabel()).isEqualTo("Surgery Scheduled");
        assertThat(surgeryView.statusBanner().message()).isEqualTo("Your spine surgery is scheduled for February 10.");

        OutpatientDashboardView referralView = presenter.present(
                new OutpatientSchedule(
                        OutpatientStatus.READY_TO_SCHEDULE,
                        null,
                        List.of(),
                        new SpineReferral(
                                "ref-1",
                                "Dr. Hannah Lee, MD",
                                "Jefferson Spine Clinic",
                                "Neurosurgery Spine Consultation",
                                Instant.parse("2026-12-15T16:30:00Z"))),
                "Jordan Ellis");
        assertThat(referralView.statusBanner().pillLabel()).isEqualTo("Ready to Schedule");
        assertThat(referralView.statusBanner().message())
                .isEqualTo("You have an active spine referral. Call to schedule your visit.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(referralView.activeReferral()).isNotNull();
        assertThat(referralView.activeReferral().authoredDateFormatted()).isEqualTo("Dec 15, 2026");
        assertThat(referralView.activeReferral().schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(referralView.activeReferral().schedulingPhoneHref()).isEqualTo("18005333669");

        OutpatientDashboardView emptyView = presenter.present(
                new OutpatientSchedule(OutpatientStatus.OUTPATIENT_CARE, null, List.of(), null), "Maya Brooks");
        assertThat(emptyView.statusBanner().pillLabel()).isEqualTo("Outpatient Care");
        assertThat(emptyView.statusBanner().message())
                .isEqualTo("You have no upcoming spine visits scheduled.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(emptyView.activeReferral()).isNull();
    }

    private static OutpatientDashboardPresenter createPresenter(@Nullable String portalUrl) {
        OutpatientProperties props = OutpatientProperties.defaults();
        return new OutpatientDashboardPresenter(
                new ClinicalDisplayFormatter(props, new MyChartProperties(portalUrl)), props);
    }
}
