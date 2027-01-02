package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirResolvedActiveReferral;
import edu.jefferson.spine.fhir.FhirResolvedUpcomingVisit;
import edu.jefferson.spine.painmanagement.PainClinicSuggestionBuilder.ClinicObservation;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure in-memory helpers for date-derived upcoming/past classification, merging Epic and manual
 * Pain Management visits, sorting past outside visits, and building deduplicated clinic
 * autocomplete suggestions.
 *
 * <p><strong>Data Provenance:</strong> Operates solely on already-loaded FHIR summaries (live
 * Epic FHIR R4 or loopback demo HAPI FHIR R4), local PostgreSQL
 * {@code pain_management_manual_visits} entities, and static configured suggested clinic names.
 * Performs zero network, database, or web-layer calls.
 */
final class PainVisitAggregator {

    private PainVisitAggregator() {}

    /**
     * Classifies a manual outside pain visit at read or audit time in the clinic timezone.
     *
     * <p>Rules:
     * <ul>
     *   <li>{@code visitDate > clinicToday} &rarr; {@link PainVisitTiming#UPCOMING}</li>
     *   <li>{@code visitDate < clinicToday} &rarr; {@link PainVisitTiming#PAST}</li>
     *   <li>{@code visitDate == clinicToday} &rarr; {@link PainVisitTiming#UPCOMING} if
     *       {@code visitTime == null} or {@code visitTime >= currentClinicTime}, else
     *       {@link PainVisitTiming#PAST}</li>
     * </ul>
     */
    static PainVisitTiming classifyTiming(
            LocalDate visitDate, @Nullable LocalTime visitTime, LocalDate clinicToday, LocalTime currentClinicTime) {
        if (visitDate.isAfter(clinicToday)) {
            return PainVisitTiming.UPCOMING;
        }
        if (visitDate.isBefore(clinicToday)) {
            return PainVisitTiming.PAST;
        }
        if (visitTime == null || !visitTime.isBefore(currentClinicTime)) {
            return PainVisitTiming.UPCOMING;
        }
        return PainVisitTiming.PAST;
    }

    /**
     * Merges upcoming Epic visits with date-derived upcoming manual visits ordered chronologically
     * ascending; timeless manual visits sort first on their date before timed visits.
     */
    static List<PainVisit> mergeUpcomingVisits(
            List<FhirResolvedUpcomingVisit> epicUpcoming,
            List<PainManagementManualVisitEntity> upcomingManual,
            ZoneId clinicZone) {
        List<SortableUpcomingVisit> entries = new ArrayList<>(epicUpcoming.size() + upcomingManual.size());
        for (FhirResolvedUpcomingVisit epic : epicUpcoming) {
            PainVisit domain = toEpicPainVisit(epic, clinicZone);
            Instant start = epic.start();
            entries.add(new SortableUpcomingVisit(
                    domain, domain.visitDate(), false, start, PainVisitSource.EPIC, start, epic.fhirAppointmentId()));
        }
        for (PainManagementManualVisitEntity entity : upcomingManual) {
            PainVisit domain = toManualPainVisit(entity, clinicZone);
            boolean timeless = entity.getVisitTime() == null;
            Instant sortCreated = manualSortInstant(entity, clinicZone);
            Instant timedStart = domain.start() != null ? domain.start() : sortCreated;
            entries.add(new SortableUpcomingVisit(
                    domain,
                    entity.getVisitDate(),
                    timeless,
                    timedStart,
                    PainVisitSource.MANUAL,
                    sortCreated,
                    entity.getId().toString()));
        }

        entries.sort(Comparator.comparing(SortableUpcomingVisit::visitDate)
                .thenComparingInt(entry -> entry.timeless() ? 0 : 1)
                .thenComparing(entry -> entry.timeless() ? entry.createdAtFallback() : entry.timedStart())
                .thenComparingInt(entry -> entry.source() == PainVisitSource.EPIC ? 0 : 1)
                .thenComparing(SortableUpcomingVisit::tieBreakId));

        return entries.stream().map(SortableUpcomingVisit::visit).toList();
    }

    /**
     * Converts and sorts date-derived past manual outside visits newest-first:
     * {@code visit_date DESC, visit_time DESC NULLS LAST, created_at DESC, id ASC}.
     */
    static List<PainVisit> sortPastManualVisits(List<PainManagementManualVisitEntity> pastManual, ZoneId clinicZone) {
        List<PainManagementManualVisitEntity> sorted = new ArrayList<>(pastManual);
        sorted.sort(Comparator.comparing(PainManagementManualVisitEntity::getVisitDate, Comparator.reverseOrder())
                .thenComparing(
                        PainManagementManualVisitEntity::getVisitTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(entity -> manualSortInstant(entity, clinicZone), Comparator.reverseOrder())
                .thenComparing(entity -> entity.getId().toString()));
        return sorted.stream()
                .map(entity -> toManualPainVisit(entity, clinicZone))
                .toList();
    }

    /**
     * Builds deduplicated clinic autocomplete suggestions normalized on trimmed, lowercased,
     * whitespace-collapsed clinic name with precedence {@code Epic} &gt; {@code Recent} &gt;
     * {@code Suggested}.
     */
    static List<PainClinicSuggestion> buildClinicSuggestions(
            List<FhirResolvedUpcomingVisit> epicVisits,
            @Nullable FhirResolvedActiveReferral activeReferral,
            List<PainManagementManualVisitEntity> manualVisits,
            List<String> configuredSuggestedClinics,
            String epicFallbackTeamName,
            ZoneId clinicZone) {
        List<ClinicObservation> epicObservations = new ArrayList<>();
        List<ClinicObservation> recentObservations = new ArrayList<>();

        for (FhirResolvedUpcomingVisit visit : epicVisits) {
            String clinicName = FhirAppointments.stripToNull(visit.clinicName());
            if (clinicName == null) {
                continue;
            }
            String streetAddress = visit.telehealth()
                    ? null
                    : FhirAppointments.firstNonBlank(visit.formattedAddress(), visit.streetAddress());
            String clinician = FhirAppointments.stripToNull(visit.clinicianName());
            String specialist = clinician != null && !epicFallbackTeamName.equals(clinician) ? clinician : null;
            LocalDate visitDate = LocalDate.ofInstant(visit.start(), clinicZone);
            LocalTime visitTime = LocalTime.ofInstant(visit.start(), clinicZone);
            epicObservations.add(new ClinicObservation(
                    clinicName, streetAddress, specialist, visitDate, visitTime, visit.start(), true));
        }

        if (activeReferral != null) {
            String targetClinic = FhirAppointments.stripToNull(activeReferral.targetDisplay());
            if (targetClinic != null) {
                Instant authored = activeReferral.authoredOn() != null ? activeReferral.authoredOn() : Instant.EPOCH;
                LocalDate authoredDate =
                        activeReferral.authoredOn() != null ? LocalDate.ofInstant(authored, clinicZone) : LocalDate.MIN;
                epicObservations.add(
                        new ClinicObservation(targetClinic, null, null, authoredDate, null, authored, false));
            }
        }

        for (PainManagementManualVisitEntity entity : manualVisits) {
            String clinicName = FhirAppointments.stripToNull(entity.getClinicName());
            if (clinicName == null) {
                continue;
            }
            String specialist = FhirAppointments.stripToNull(entity.getSpecialistName());
            recentObservations.add(new ClinicObservation(
                    clinicName,
                    null,
                    specialist,
                    entity.getVisitDate(),
                    entity.getVisitTime(),
                    manualSortInstant(entity, clinicZone),
                    false));
        }

        return PainClinicSuggestionBuilder.build(epicObservations, recentObservations, configuredSuggestedClinics);
    }

    static PainVisit toEpicPainVisit(FhirResolvedUpcomingVisit visit, ZoneId clinicZone) {
        LocalDate visitDate = LocalDate.ofInstant(visit.start(), clinicZone);
        LocalTime visitTime = LocalTime.ofInstant(visit.start(), clinicZone);
        return new PainVisit(
                PainVisitSource.EPIC,
                null,
                visit.fhirAppointmentId(),
                visit.status(),
                visitDate,
                visitTime,
                visit.start(),
                visit.end(),
                visit.clinicianName(),
                visit.clinicianRoleOrSpecialty(),
                visit.clinicName(),
                visit.streetAddress(),
                visit.formattedAddress(),
                visit.clinicPhone(),
                visit.visitSummary(),
                visit.telehealth());
    }

    static PainVisit toManualPainVisit(PainManagementManualVisitEntity entity, ZoneId clinicZone) {
        LocalTime visitTime = entity.getVisitTime();
        Instant start = visitTime != null
                ? entity.getVisitDate().atTime(visitTime).atZone(clinicZone).toInstant()
                : null;
        return new PainVisit(
                PainVisitSource.MANUAL,
                entity.getId(),
                null,
                "manual",
                entity.getVisitDate(),
                visitTime,
                start,
                null,
                FhirAppointments.blankToNull(entity.getSpecialistName()),
                null,
                entity.getClinicName(),
                null,
                null,
                null,
                FhirAppointments.blankToNull(entity.getNotes()),
                false);
    }

    static Instant manualSortInstant(PainManagementManualVisitEntity entity, ZoneId clinicZone) {
        return entity.getCreatedAt() != null
                ? entity.getCreatedAt()
                : entity.getVisitDate().atStartOfDay(clinicZone).toInstant();
    }

    private record SortableUpcomingVisit(
            PainVisit visit,
            LocalDate visitDate,
            boolean timeless,
            Instant timedStart,
            PainVisitSource source,
            Instant createdAtFallback,
            String tieBreakId) {}
}
