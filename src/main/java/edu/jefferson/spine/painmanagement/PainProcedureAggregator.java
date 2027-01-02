package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.painmanagement.PainClinicSuggestionBuilder.ClinicObservation;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Pure in-memory helpers for merging Epic and manual outside spine pain procedures newest-first and
 * building decoupled clinic autocomplete suggestions for the procedure form.
 *
 * <p><strong>Data Provenance:</strong> Operates solely on already-loaded Epic FHIR R4 (or demo
 * HAPI FHIR R4) {@link PainProcedure} records, local PostgreSQL
 * {@code pain_management_manual_procedures} and {@code pain_management_manual_visits} entities, and
 * static configured suggested clinic names. Performs zero network, database, or web-layer calls.
 */
final class PainProcedureAggregator {

    private PainProcedureAggregator() {}

    /**
     * Merges Epic-synced and manual outside spine pain procedures newest-first by clinic-local
     * calendar date descending (null Epic dates last), breaking same-date ties deterministically:
     * {@link PainProcedureSource#EPIC} before {@link PainProcedureSource#MANUAL}, timestamp
     * descending (nulls last), then ID ascending.
     */
    static List<PainProcedure> mergeProcedures(
            List<PainProcedure> epicProcedures,
            List<PainManagementManualProcedureEntity> manualProcedures,
            ZoneId clinicZone) {
        List<SortableProcedure> entries = new ArrayList<>(epicProcedures.size() + manualProcedures.size());
        for (PainProcedure epic : epicProcedures) {
            Instant performedAt = epic.performedAt();
            LocalDate performedDate = epic.performedDate() != null
                    ? epic.performedDate()
                    : (performedAt != null ? LocalDate.ofInstant(performedAt, clinicZone) : null);
            PainProcedure normalized = Objects.equals(performedDate, epic.performedDate())
                    ? epic
                    : new PainProcedure(
                            epic.source(),
                            epic.manualProcedureId(),
                            epic.fhirProcedureId(),
                            epic.title(),
                            epic.procedureType(),
                            epic.spinalLevel(),
                            epic.laterality(),
                            performedDate,
                            performedAt,
                            epic.performerName(),
                            epic.locationName(),
                            epic.bodySite(),
                            epic.reliefLevel(),
                            epic.reliefStillActive(),
                            epic.reliefDurationValue(),
                            epic.reliefDurationUnit());
            String tieBreakId = epic.fhirProcedureId() != null ? epic.fhirProcedureId() : "";
            entries.add(new SortableProcedure(
                    normalized, performedDate, PainProcedureSource.EPIC, performedAt, tieBreakId));
        }

        for (PainManagementManualProcedureEntity entity : manualProcedures) {
            PainProcedure domain = toManualPainProcedure(entity);
            Instant sortTimestamp = manualProcedureSortInstant(entity, clinicZone);
            entries.add(new SortableProcedure(
                    domain,
                    entity.getProcedureDate(),
                    PainProcedureSource.MANUAL,
                    sortTimestamp,
                    entity.getId().toString()));
        }

        entries.sort(Comparator.comparing(
                        SortableProcedure::performedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparingInt(entry -> entry.source() == PainProcedureSource.EPIC ? 0 : 1)
                .thenComparing(SortableProcedure::sortTimestamp, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(SortableProcedure::tieBreakId));

        return entries.stream().map(SortableProcedure::procedure).toList();
    }

    /**
     * Builds decoupled clinic autocomplete suggestions normalized via
     * {@link FhirAppointments#normalizeClinicKey(String)} with precedence {@code Epic} (from Epic
     * {@code Procedure.location}) &gt; {@code Recent} (from local manual procedures and manual
     * pain visits) &gt; {@code Suggested} (configured defaults).
     */
    static List<PainClinicSuggestion> buildClinicSuggestions(
            List<PainProcedure> epicProcedures,
            List<PainManagementManualProcedureEntity> manualProcedures,
            List<PainManagementManualVisitEntity> manualVisits,
            List<String> configuredSuggestedClinics,
            ZoneId clinicZone) {
        List<ClinicObservation> epicObservations = new ArrayList<>();
        List<ClinicObservation> recentObservations = new ArrayList<>();

        for (PainProcedure proc : epicProcedures) {
            String clinicName = FhirAppointments.stripToNull(proc.locationName());
            if (clinicName == null) {
                continue;
            }
            Instant performedAt = proc.performedAt();
            LocalDate performedDate = proc.performedDate() != null
                    ? proc.performedDate()
                    : (performedAt != null ? LocalDate.ofInstant(performedAt, clinicZone) : null);
            LocalTime performedTime = performedAt != null ? LocalTime.ofInstant(performedAt, clinicZone) : null;
            String performer = FhirAppointments.stripToNull(proc.performerName());
            epicObservations.add(new ClinicObservation(
                    clinicName, null, performer, performedDate, performedTime, performedAt, true));
        }

        for (PainManagementManualProcedureEntity entity : manualProcedures) {
            String clinicName = FhirAppointments.stripToNull(entity.getClinicName());
            if (clinicName == null) {
                continue;
            }
            String performer = FhirAppointments.stripToNull(entity.getPerformerName());
            recentObservations.add(new ClinicObservation(
                    clinicName,
                    null,
                    performer,
                    entity.getProcedureDate(),
                    null,
                    manualProcedureSortInstant(entity, clinicZone),
                    false));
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
                    PainVisitAggregator.manualSortInstant(entity, clinicZone),
                    false));
        }

        return PainClinicSuggestionBuilder.build(epicObservations, recentObservations, configuredSuggestedClinics);
    }

    static PainProcedure toManualPainProcedure(PainManagementManualProcedureEntity entity) {
        return new PainProcedure(
                PainProcedureSource.MANUAL,
                entity.getId(),
                null,
                entity.getProcedureType().displayLabel(),
                entity.getProcedureType(),
                FhirAppointments.stripToNull(entity.getSpinalLevel()),
                entity.getLaterality(),
                entity.getProcedureDate(),
                null,
                FhirAppointments.stripToNull(entity.getPerformerName()),
                FhirAppointments.stripToNull(entity.getClinicName()),
                null,
                entity.getReliefLevel(),
                entity.isReliefStillActive(),
                entity.getReliefDurationValue(),
                entity.getReliefDurationUnit());
    }

    private static Instant manualProcedureSortInstant(PainManagementManualProcedureEntity entity, ZoneId clinicZone) {
        Instant createdAt = entity.getCreatedAt();
        return createdAt != null
                ? createdAt
                : entity.getProcedureDate().atStartOfDay(clinicZone).toInstant();
    }

    private record SortableProcedure(
            PainProcedure procedure,
            @Nullable LocalDate performedDate,
            PainProcedureSource source,
            @Nullable Instant sortTimestamp,
            String tieBreakId) {}
}
