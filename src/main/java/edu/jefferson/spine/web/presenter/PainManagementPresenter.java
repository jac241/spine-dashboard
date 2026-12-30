package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainReferral;
import edu.jefferson.spine.painmanagement.PainVisit;
import edu.jefferson.spine.painmanagement.PainVisitStatus;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.painmanagement.PainVisitsSummary;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Web-layer presenter translating pure domain Pain Management visit, procedure, and medication
 * models into immutable JTE-ready view models.
 *
 * <p><strong>Data Provenance:</strong> Formats transient domain records returned by
 * {@code PainVisitService}, {@code PainProcedureService}, and {@code PainMedicationService} (live
 * Epic FHIR R4 or loopback demo HAPI FHIR R4) using {@link ClinicalDisplayFormatter} and
 * {@link PainManagementProperties} scheduling phone fallbacks. Stores no state, performs no network
 * or database calls, and emits zero placeholder procedure or medication counts on
 * {@link PainManagementSummaryView} or fabricated relief or hold data.
 */
@Component
public class PainManagementPresenter {

    private final ClinicalDisplayFormatter formatter;
    private final PainManagementProperties painManagementProperties;

    public PainManagementPresenter(
            ClinicalDisplayFormatter formatter, PainManagementProperties painManagementProperties) {
        this.formatter = formatter;
        this.painManagementProperties = painManagementProperties;
    }

    /**
     * Formats a {@link PainVisitsOverview} into an immutable {@link PainVisitsView} for the
     * {@code #pain-visits} fragment.
     *
     * @param overview pure domain Pain Management upcoming-visits overview
     * @return immutable {@link PainVisitsView} ready for JTE rendering
     */
    public PainVisitsView presentVisits(PainVisitsOverview overview) {
        List<PainVisitCardView> cards =
                overview.upcomingVisits().stream().map(this::presentVisitCard).toList();
        String visitsHeading = cards.size() == 1 ? "Next Pain Visit" : "Upcoming Pain Visits";
        PainReferralView referralView = overview.activeReferral() != null && cards.isEmpty()
                ? presentReferral(overview.activeReferral())
                : null;
        return new PainVisitsView(
                overview.status(),
                visitsHeading,
                cards.size(),
                cards,
                referralView,
                painManagementProperties.schedulingPhone(),
                painManagementProperties.schedulingPhoneHref());
    }

    /**
     * Formats a {@link PainVisitsSummary} into an immutable {@link PainManagementSummaryView} for
     * the {@code #pain-management-summary} home card.
     *
     * @param summary pure domain Pain Management visits summary
     * @return immutable {@link PainManagementSummaryView} with zero procedure/medication counts
     */
    public PainManagementSummaryView presentSummary(PainVisitsSummary summary) {
        PainVisit nextVisit = summary.nextVisit();
        PainReferralView referralView = summary.activeReferral() != null && summary.upcomingCount() == 0
                ? presentReferral(summary.activeReferral())
                : null;
        return new PainManagementSummaryView(
                summary.status(),
                statusBadgeLabel(summary.status(), summary.upcomingCount()),
                summary.upcomingCount(),
                nextVisit != null ? formatter.formatVisitDateTime(nextVisit.start()) : null,
                nextVisit != null ? nextVisit.clinicianName() : null,
                nextVisit != null ? nextVisit.clinicName() : null,
                referralView,
                painManagementProperties.schedulingPhone(),
                painManagementProperties.schedulingPhoneHref());
    }

    /**
     * Formats completed {@link PainProcedure} records into an immutable {@link PainProceduresView}
     * for the read-only {@code #pain-procedures} fragment without altering
     * {@link PainManagementSummaryView}.
     *
     * @param procedures pure domain completed spine pain procedures ordered newest-first
     * @return immutable {@link PainProceduresView} ready for JTE rendering
     */
    public PainProceduresView presentProcedures(List<PainProcedure> procedures) {
        List<PainProcedureCardView> cards =
                procedures.stream().map(this::presentProcedureCard).toList();
        return new PainProceduresView(cards.size(), cards);
    }

    private PainProcedureCardView presentProcedureCard(PainProcedure procedure) {
        String performedFormatted =
                procedure.performedAt() != null ? formatter.formatDate(procedure.performedAt()) : null;
        return new PainProcedureCardView(
                procedure.fhirProcedureId(),
                procedure.title(),
                performedFormatted,
                procedure.performerName(),
                procedure.locationName(),
                procedure.bodySite());
    }

    /**
     * Formats active {@link PainMedication} records into an immutable {@link PainMedicationsView}
     * for the read-only {@code #pain-medications} fragment without altering
     * {@link PainManagementSummaryView}.
     *
     * @param medications pure domain active spine pain medications ordered newest-first
     * @return immutable {@link PainMedicationsView} ready for JTE rendering
     */
    public PainMedicationsView presentMedications(List<PainMedication> medications) {
        List<PainMedicationCardView> cards =
                medications.stream().map(this::presentMedicationCard).toList();
        return new PainMedicationsView(cards.size(), cards);
    }

    private PainMedicationCardView presentMedicationCard(PainMedication medication) {
        String authoredFormatted =
                medication.authoredOn() != null ? formatter.formatDate(medication.authoredOn()) : null;
        return new PainMedicationCardView(
                medication.fhirMedicationRequestId(),
                medication.title(),
                medication.dosageInstruction(),
                authoredFormatted,
                medication.requesterDisplay());
    }

    private PainVisitCardView presentVisitCard(PainVisit visit) {
        String displayAddress =
                formatter.resolveDisplayAddress(visit.streetAddress(), visit.formattedAddress(), visit.telehealth());
        String mapsUrl = formatter.buildMapsUrl(displayAddress);
        String phoneHref = formatter.sanitizePhoneHref(visit.clinicPhone());
        boolean showPreCheckIn = "booked".equalsIgnoreCase(visit.status());
        String preCheckInUrl = formatter.resolvePreCheckInUrl(showPreCheckIn);

        return new PainVisitCardView(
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

    private PainReferralView presentReferral(PainReferral referral) {
        String authoredFormatted = referral.authoredOn() != null ? formatter.formatDate(referral.authoredOn()) : null;
        return new PainReferralView(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                authoredFormatted,
                painManagementProperties.schedulingPhone(),
                painManagementProperties.schedulingPhoneHref());
    }

    private static String statusBadgeLabel(PainVisitStatus status, int upcomingCount) {
        return switch (status) {
            case VISIT_SCHEDULED -> upcomingCount > 1 ? upcomingCount + " Scheduled" : "Visit Scheduled";
            case READY_TO_SCHEDULE -> "Ready to Schedule";
            case NOT_SCHEDULED -> "Not Scheduled";
        };
    }
}
