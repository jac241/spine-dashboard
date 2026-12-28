package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.outpatient.OutpatientSchedule;
import edu.jefferson.spine.outpatient.OutpatientStatus;
import edu.jefferson.spine.outpatient.SpineReferral;
import edu.jefferson.spine.outpatient.SpineVisit;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Web-layer presenter translating pure domain {@link OutpatientSchedule} objects into immutable
 * JTE-ready {@link OutpatientDashboardView} models.
 *
 * <p><strong>Data Provenance:</strong> Formats domain data assembled by
 * {@code OutpatientCareService} (live Epic FHIR R4 or loopback demo HAPI FHIR R4) using
 * {@link ClinicalDisplayFormatter} and {@link OutpatientProperties} scheduling phone fallbacks.
 * Stores no state and performs no network or database calls.
 */
@Component
public class OutpatientDashboardPresenter {

    private final ClinicalDisplayFormatter formatter;
    private final OutpatientProperties outpatientProperties;

    /**
     * Creates the outpatient dashboard presenter.
     *
     * @param formatter shared clinic-timezone date, address, Maps, phone, and PreCheck-In formatter
     * @param outpatientProperties outpatient config providing fallback scheduling phone values
     */
    public OutpatientDashboardPresenter(ClinicalDisplayFormatter formatter, OutpatientProperties outpatientProperties) {
        this.formatter = formatter;
        this.outpatientProperties = outpatientProperties;
    }

    /**
     * Converts a pure domain {@link OutpatientSchedule} into an {@link OutpatientDashboardView}
     * preserving the surgery-free-unless-scheduled banner copy contract.
     *
     * <p><strong>Preconditions:</strong> {@code patientDisplayName} must come from the
     * server-side authenticated {@code SpineUserPrincipal}.
     *
     * @param schedule pure domain outpatient schedule
     * @param patientDisplayName authenticated patient display name
     * @return immutable {@link OutpatientDashboardView} ready for JTE rendering
     */
    public OutpatientDashboardView present(OutpatientSchedule schedule, String patientDisplayName) {
        StatusBannerView banner = buildStatusBanner(schedule);
        List<SpineVisitCardView> visitCards =
                schedule.spineVisits().stream().map(this::presentVisitCard).toList();
        UnscheduledReferralView referralView = schedule.activeReferral() != null && visitCards.isEmpty()
                ? presentReferral(schedule.activeReferral())
                : null;
        return new OutpatientDashboardView(
                patientDisplayName,
                banner,
                visitCards,
                referralView,
                outpatientProperties.schedulingPhone(),
                outpatientProperties.schedulingPhoneHref());
    }

    private StatusBannerView buildStatusBanner(OutpatientSchedule schedule) {
        return switch (schedule.status()) {
            case SURGERY_SCHEDULED -> {
                String dateText = schedule.nextSurgeryAt() != null
                        ? formatter.formatBannerDate(schedule.nextSurgeryAt())
                        : "your scheduled date";
                yield new StatusBannerView(
                        OutpatientStatus.SURGERY_SCHEDULED,
                        "Surgery Scheduled",
                        "Your spine surgery is scheduled for " + dateText + ".");
            }
            case VISIT_SCHEDULED -> {
                int count = schedule.spineVisits().size();
                String dateText = count > 0
                        ? formatter.formatBannerDate(
                                schedule.spineVisits().getFirst().start())
                        : "your scheduled date";
                String message = count == 1
                        ? "Your next spine visit is on " + dateText + "."
                        : "You have " + count + " upcoming spine visits — next on " + dateText + ".";
                yield new StatusBannerView(OutpatientStatus.VISIT_SCHEDULED, "Visit Scheduled", message);
            }
            case READY_TO_SCHEDULE ->
                new StatusBannerView(
                        OutpatientStatus.READY_TO_SCHEDULE,
                        "Ready to Schedule",
                        "You have an active spine referral. Call to schedule your visit.");
            case OUTPATIENT_CARE ->
                new StatusBannerView(
                        OutpatientStatus.OUTPATIENT_CARE,
                        "Outpatient Care",
                        "You have no upcoming spine visits scheduled.");
        };
    }

    private SpineVisitCardView presentVisitCard(SpineVisit visit) {
        String displayAddress =
                formatter.resolveDisplayAddress(visit.streetAddress(), visit.formattedAddress(), visit.telehealth());
        String mapsUrl = formatter.buildMapsUrl(displayAddress);
        String phoneHref = formatter.sanitizePhoneHref(visit.clinicPhone());
        boolean showPreCheckIn = "booked".equalsIgnoreCase(visit.status());
        String preCheckInUrl = formatter.resolvePreCheckInUrl(showPreCheckIn);

        return new SpineVisitCardView(
                visit.fhirAppointmentId(),
                visit.status(),
                formatter.formatVisitDateTime(visit.start()),
                visit.clinicianName(),
                visit.clinicianRoleOrSpecialty(),
                visit.clinicName(),
                displayAddress,
                visit.clinicPhone(),
                phoneHref,
                visit.visitSummary(),
                visit.telehealth(),
                mapsUrl,
                showPreCheckIn,
                preCheckInUrl);
    }

    private UnscheduledReferralView presentReferral(SpineReferral referral) {
        String authoredFormatted = referral.authoredOn() != null ? formatter.formatDate(referral.authoredOn()) : null;
        return new UnscheduledReferralView(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                authoredFormatted,
                outpatientProperties.schedulingPhone(),
                outpatientProperties.schedulingPhoneHref());
    }
}
