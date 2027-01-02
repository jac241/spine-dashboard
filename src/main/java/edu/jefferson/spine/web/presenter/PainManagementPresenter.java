package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.painmanagement.PainClinicSuggestion;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainProcedureSource;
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
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Web-layer presenter translating pure domain Pain Management visit, procedure, and medication
 * models into immutable JTE-ready view models.
 *
 * <p><strong>Data Provenance:</strong> Formats transient domain records returned by
 * {@code PainVisitService}, {@code PainProcedureService}, and {@code PainMedicationService} (live
 * Epic FHIR R4 or loopback demo HAPI FHIR R4 merged with local PostgreSQL
 * {@code pain_management_manual_visits} and {@code pain_management_manual_procedures}) using
 * {@link ClinicalDisplayFormatter} and {@link PainManagementProperties} scheduling phone fallbacks.
 * Stores no state, performs no network or database calls, and emits zero placeholder procedure or
 * medication counts on {@link PainManagementSummaryView} or fabricated Epic relief or hold data.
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
     * @param overview pure domain Pain Management upcoming/past visits overview
     * @return immutable {@link PainVisitsView} ready for JTE rendering
     */
    public PainVisitsView presentVisits(PainVisitsOverview overview) {
        List<PainVisitCardView> upcomingCards = overview.upcomingVisits().stream()
                .map(visit -> presentVisitCard(visit, false))
                .toList();
        List<PainVisitCardView> pastCards = overview.pastManualVisits().stream()
                .map(visit -> presentVisitCard(visit, true))
                .toList();
        List<PainClinicSuggestionView> suggestions = overview.clinicSuggestions().stream()
                .map(PainManagementPresenter::presentClinicSuggestion)
                .toList();
        String visitsHeading = upcomingCards.size() == 1 ? "Next Pain Visit" : "Upcoming Pain Visits";
        PainReferralView referralView = overview.activeReferral() != null && upcomingCards.isEmpty()
                ? presentReferral(overview.activeReferral())
                : null;
        return new PainVisitsView(
                overview.status(),
                visitsHeading,
                upcomingCards.size(),
                upcomingCards,
                pastCards,
                referralView,
                suggestions,
                overview.minVisitDate().toString(),
                overview.maxVisitDate().toString(),
                overview.defaultVisitDate().toString(),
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
        String nextFormatted = nextVisit != null ? formatUpcomingDateTime(nextVisit) : null;
        boolean nextOutsideLog = nextVisit != null && nextVisit.source() == PainVisitSource.MANUAL;
        return new PainManagementSummaryView(
                summary.status(),
                statusBadgeLabel(summary.status(), summary.upcomingCount()),
                summary.upcomingCount(),
                nextFormatted,
                nextVisit != null ? nextVisit.clinicianName() : null,
                nextVisit != null ? nextVisit.clinicName() : null,
                nextOutsideLog,
                summary.hasOutsideVisits(),
                referralView,
                painManagementProperties.schedulingPhone(),
                painManagementProperties.schedulingPhoneHref());
    }

    /**
     * Formats a {@link PainProceduresOverview} into an immutable {@link PainProceduresView} for the
     * merged {@code #pain-procedures} fragment without altering {@link PainManagementSummaryView}.
     *
     * @param overview pure domain merged procedures overview and decoupled clinic suggestions
     * @return immutable {@link PainProceduresView} ready for JTE rendering
     */
    public PainProceduresView presentProcedures(PainProceduresOverview overview) {
        List<PainProcedureCardView> cards =
                overview.procedures().stream().map(this::presentProcedureCard).toList();
        List<PainClinicSuggestionView> suggestions = overview.clinicSuggestions().stream()
                .map(PainManagementPresenter::presentClinicSuggestion)
                .toList();
        return new PainProceduresView(
                cards.size(),
                cards,
                suggestions,
                overview.minProcedureDate().toString(),
                overview.maxProcedureDate().toString(),
                overview.defaultProcedureDate().toString());
    }

    /**
     * Formats a single {@link PainProcedure} into an immutable {@link PainProcedureCardView} for
     * rendering or restoring one procedure card without reloading the full fragment.
     *
     * @param procedure pure domain Epic or manual spine pain procedure
     * @return immutable {@link PainProcedureCardView} ready for JTE rendering
     */
    public PainProcedureCardView presentProcedureCard(PainProcedure procedure) {
        String performedFormatted = procedure.performedDate() != null
                ? formatter.formatDate(procedure.performedDate())
                : (procedure.performedAt() != null ? formatter.formatDate(procedure.performedAt()) : null);
        if (procedure.source() == PainProcedureSource.MANUAL) {
            UUID manualId = procedure.manualProcedureId();
            String idSuffix = manualId != null ? manualId.toString() : "unknown";
            String baseUrl = manualId != null ? "/patient/pain-management/procedures/" + manualId : null;
            PainReliefLevel relief = procedure.reliefLevel();
            return new PainProcedureCardView(
                    PainProcedureSource.MANUAL,
                    "pain-procedure-manual-" + idSuffix,
                    null,
                    manualId,
                    procedure.title(),
                    performedFormatted,
                    procedure.performerName(),
                    procedure.locationName(),
                    null,
                    formatAnatomySummary(procedure.spinalLevel(), procedure.laterality()),
                    relief,
                    relief != null ? relief.displayLabel() : null,
                    formatReliefDuration(
                            relief,
                            procedure.reliefStillActive(),
                            procedure.reliefDurationValue(),
                            procedure.reliefDurationUnit()),
                    baseUrl != null ? baseUrl + "/edit" : null,
                    baseUrl);
        }

        String fhirId = procedure.fhirProcedureId();
        return new PainProcedureCardView(
                PainProcedureSource.EPIC,
                "pain-procedure-epic-" + (fhirId != null ? fhirId : "unknown"),
                fhirId,
                null,
                procedure.title(),
                performedFormatted,
                procedure.performerName(),
                procedure.locationName(),
                procedure.bodySite(),
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private static @org.jspecify.annotations.Nullable String formatAnatomySummary(
            @org.jspecify.annotations.Nullable String spinalLevel,
            @org.jspecify.annotations.Nullable SpinalLaterality laterality) {
        boolean hasLevel = spinalLevel != null && !spinalLevel.isBlank();
        if (hasLevel && laterality != null) {
            return spinalLevel + " · " + laterality.displayLabel();
        }
        if (hasLevel) {
            return spinalLevel;
        }
        return laterality != null ? laterality.displayLabel() : null;
    }

    private static @org.jspecify.annotations.Nullable String formatReliefDuration(
            @org.jspecify.annotations.Nullable PainReliefLevel reliefLevel,
            @org.jspecify.annotations.Nullable Boolean stillActive,
            @org.jspecify.annotations.Nullable Integer durationValue,
            @org.jspecify.annotations.Nullable PainReliefDurationUnit durationUnit) {
        if (reliefLevel == null || reliefLevel == PainReliefLevel.NO_RELIEF) {
            return null;
        }
        if (Boolean.TRUE.equals(stillActive)) {
            return "Still active";
        }
        if (durationValue != null && durationUnit != null) {
            return "Wore off after " + durationUnit.formatCount(durationValue);
        }
        return "Duration not sure";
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

    private PainVisitCardView presentVisitCard(PainVisit visit, boolean past) {
        if (visit.source() == PainVisitSource.MANUAL) {
            UUID manualId = visit.manualVisitId();
            String idSuffix = manualId != null ? manualId.toString() : "unknown";
            String formattedDateTime = past
                    ? formatter.formatDateWithOptionalTime(visit.visitDate(), visit.visitTime())
                    : formatUpcomingDateTime(visit);
            String baseUrl = manualId != null ? "/patient/pain-management/visits/" + manualId : null;
            return new PainVisitCardView(
                    PainVisitSource.MANUAL,
                    "pain-visit-manual-" + idSuffix,
                    null,
                    manualId,
                    visit.status(),
                    formattedDateTime,
                    visit.clinicianName(),
                    null,
                    visit.clinicName(),
                    null,
                    null,
                    null,
                    visit.visitSummary(),
                    false,
                    null,
                    false,
                    null,
                    baseUrl != null ? baseUrl + "/edit" : null,
                    baseUrl);
        }

        String displayAddress =
                formatter.resolveDisplayAddress(visit.streetAddress(), visit.formattedAddress(), visit.telehealth());
        String mapsUrl = formatter.buildMapsUrl(displayAddress);
        String phoneHref = formatter.sanitizePhoneHref(visit.clinicPhone());
        boolean showPreCheckIn = "booked".equalsIgnoreCase(visit.status());
        String preCheckInUrl = formatter.resolvePreCheckInUrl(showPreCheckIn);
        String fhirId = visit.fhirAppointmentId();

        return new PainVisitCardView(
                PainVisitSource.EPIC,
                "pain-visit-epic-" + (fhirId != null ? fhirId : "unknown"),
                fhirId,
                null,
                visit.status(),
                formatUpcomingDateTime(visit),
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
                preCheckInUrl,
                null,
                null);
    }

    private String formatUpcomingDateTime(PainVisit visit) {
        return visit.start() != null
                ? formatter.formatVisitDateTime(visit.start())
                : formatter.formatDate(visit.visitDate());
    }

    private static PainClinicSuggestionView presentClinicSuggestion(PainClinicSuggestion suggestion) {
        return new PainClinicSuggestionView(
                suggestion.clinicName(),
                suggestion.streetAddress(),
                suggestion.lastSpecialistName(),
                suggestion.source());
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
