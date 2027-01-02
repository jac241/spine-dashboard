package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
        Map<String, List<ClinicObservation>> epicByKey = new LinkedHashMap<>();
        Map<String, List<ClinicObservation>> recentByKey = new LinkedHashMap<>();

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
            epicByKey
                    .computeIfAbsent(FhirAppointments.normalizeClinicKey(clinicName), _ -> new ArrayList<>())
                    .add(new ClinicObservation(clinicName, performer, performedDate, performedTime, performedAt));
        }

        for (PainManagementManualProcedureEntity entity : manualProcedures) {
            String clinicName = FhirAppointments.stripToNull(entity.getClinicName());
            if (clinicName == null) {
                continue;
            }
            String performer = FhirAppointments.stripToNull(entity.getPerformerName());
            recentByKey
                    .computeIfAbsent(FhirAppointments.normalizeClinicKey(clinicName), _ -> new ArrayList<>())
                    .add(new ClinicObservation(
                            clinicName,
                            performer,
                            entity.getProcedureDate(),
                            null,
                            manualProcedureSortInstant(entity, clinicZone)));
        }

        for (PainManagementManualVisitEntity entity : manualVisits) {
            String clinicName = FhirAppointments.stripToNull(entity.getClinicName());
            if (clinicName == null) {
                continue;
            }
            String specialist = FhirAppointments.stripToNull(entity.getSpecialistName());
            recentByKey
                    .computeIfAbsent(FhirAppointments.normalizeClinicKey(clinicName), _ -> new ArrayList<>())
                    .add(new ClinicObservation(
                            clinicName,
                            specialist,
                            entity.getVisitDate(),
                            entity.getVisitTime(),
                            PainVisitAggregator.manualSortInstant(entity, clinicZone)));
        }

        List<RankedSuggestion> epicSuggestions = new ArrayList<>(epicByKey.size());
        Set<String> seenKeys = new LinkedHashSet<>();

        for (Map.Entry<String, List<ClinicObservation>> entry : epicByKey.entrySet()) {
            String key = entry.getKey();
            seenKeys.add(key);
            List<ClinicObservation> epicObs = sortObservationsNewestFirst(entry.getValue());
            List<ClinicObservation> recentObs =
                    recentByKey.containsKey(key) ? sortObservationsNewestFirst(recentByKey.get(key)) : List.of();
            ClinicObservation primary = epicObs.getFirst();
            String clinician = firstClinician(epicObs);
            if (clinician == null) {
                clinician = firstClinician(recentObs);
            }
            epicSuggestions.add(new RankedSuggestion(
                    new PainClinicSuggestion(primary.clinicName(), null, clinician, PainClinicSuggestion.Source.EPIC),
                    primary.observedDate()));
        }
        epicSuggestions.sort(rankedSuggestionComparator());

        List<RankedSuggestion> recentSuggestions = new ArrayList<>();
        for (Map.Entry<String, List<ClinicObservation>> entry : recentByKey.entrySet()) {
            String key = entry.getKey();
            if (seenKeys.contains(key)) {
                continue;
            }
            seenKeys.add(key);
            List<ClinicObservation> recentObs = sortObservationsNewestFirst(entry.getValue());
            ClinicObservation primary = recentObs.getFirst();
            recentSuggestions.add(new RankedSuggestion(
                    new PainClinicSuggestion(
                            primary.clinicName(), null, firstClinician(recentObs), PainClinicSuggestion.Source.RECENT),
                    primary.observedDate()));
        }
        recentSuggestions.sort(rankedSuggestionComparator());

        List<PainClinicSuggestion> result =
                new ArrayList<>(epicSuggestions.size() + recentSuggestions.size() + configuredSuggestedClinics.size());
        for (RankedSuggestion ranked : epicSuggestions) {
            result.add(ranked.suggestion());
        }
        for (RankedSuggestion ranked : recentSuggestions) {
            result.add(ranked.suggestion());
        }
        for (String configured : configuredSuggestedClinics) {
            String trimmed = FhirAppointments.stripToNull(configured);
            if (trimmed != null && seenKeys.add(FhirAppointments.normalizeClinicKey(trimmed))) {
                result.add(new PainClinicSuggestion(trimmed, null, null, PainClinicSuggestion.Source.SUGGESTED));
            }
        }
        return List.copyOf(result);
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

    private static @Nullable String firstClinician(List<ClinicObservation> observations) {
        for (ClinicObservation obs : observations) {
            if (obs.clinicianName() != null) {
                return obs.clinicianName();
            }
        }
        return null;
    }

    private static List<ClinicObservation> sortObservationsNewestFirst(List<ClinicObservation> observations) {
        List<ClinicObservation> copy = new ArrayList<>(observations);
        copy.sort(Comparator.comparing(ClinicObservation::observedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ClinicObservation::observedTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ClinicObservation::sortInstant, Comparator.nullsLast(Comparator.reverseOrder())));
        return copy;
    }

    private static Comparator<RankedSuggestion> rankedSuggestionComparator() {
        return Comparator.comparing(RankedSuggestion::lastDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ranked -> ranked.suggestion().clinicName(), String.CASE_INSENSITIVE_ORDER);
    }

    private record SortableProcedure(
            PainProcedure procedure,
            @Nullable LocalDate performedDate,
            PainProcedureSource source,
            @Nullable Instant sortTimestamp,
            String tieBreakId) {}

    private record ClinicObservation(
            String clinicName,
            @Nullable String clinicianName,
            @Nullable LocalDate observedDate,
            @Nullable LocalTime observedTime,
            @Nullable Instant sortInstant) {}

    private record RankedSuggestion(
            PainClinicSuggestion suggestion, @Nullable LocalDate lastDate) {}
}
