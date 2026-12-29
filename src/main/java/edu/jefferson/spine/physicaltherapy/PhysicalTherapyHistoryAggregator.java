package edu.jefferson.spine.physicaltherapy;

import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Pure in-memory aggregation helpers merging completed Epic FHIR PT appointments with local manual
 * PT sessions, resolving latest-rated relief metrics, computing reverse-chronological visit
 * numbers, and deriving deduplicated {@code Previous PT Locations} autocomplete suggestions.
 *
 * <p><strong>Data Provenance:</strong> Operates solely on already-loaded FHIR summaries (live
 * Epic FHIR R4 or loopback demo HAPI FHIR R4) and local PostgreSQL entity snapshots
 * ({@code physical_therapy_manual_sessions} and {@code physical_therapy_epic_session_ratings}). Performs zero network, database,
 * or web-layer calls.
 */
final class PhysicalTherapyHistoryAggregator {

    private PhysicalTherapyHistoryAggregator() {}

    /**
     * Merged completed PT session entry spanning either a read-only Epic FHIR {@code Appointment} or
     * a locally persisted {@code physical_therapy_manual_sessions} row, normalized for reverse-chronological
     * sorting and visit numbering.
     *
     * <p><strong>Data Provenance:</strong> In-memory combination of Epic FHIR R4 (overlaid with
     * {@code physical_therapy_epic_session_ratings}) and local PostgreSQL {@code physical_therapy_manual_sessions}.
     *
     * @param source authoritative provenance ({@link PhysicalTherapySessionSource#EPIC} or
     *     {@link PhysicalTherapySessionSource#MANUAL})
     * @param visitDate clinic-local visit date used as primary descending sort key
     * @param sortInstant start instant (Epic) or creation instant (Manual) used as secondary
     *     descending sort key
     * @param tieBreakId deterministic identifier ({@code fhirAppointmentId} or manual UUID string)
     *     used as final ascending tie-breaker
     * @param reliefRating overlaid or saved relief rating, or {@code null} when unrated
     * @param epicAppointment source FHIR appointment when {@code source == EPIC}
     * @param manualEntity source local entity when {@code source == MANUAL}
     */
    record MergedCompletedPhysicalTherapySession(
            PhysicalTherapySessionSource source,
            LocalDate visitDate,
            Instant sortInstant,
            String tieBreakId,
            @Nullable PhysicalTherapyReliefRating reliefRating,
            @Nullable FhirAppointmentSummary epicAppointment,
            @Nullable PhysicalTherapyManualSessionEntity manualEntity) {}

    /**
     * Combines matched completed Epic PT appointments (overlaid with saved relief ratings) and
     * local manual PT sessions, sorted newest-first by clinic-local date, instant, and
     * deterministic ID.
     */
    static List<MergedCompletedPhysicalTherapySession> mergeAndSortCompleted(
            List<FhirAppointmentSummary> matchedCompleted,
            Map<String, PhysicalTherapyReliefRating> epicRatings,
            List<PhysicalTherapyManualSessionEntity> manualSessions,
            ZoneId clinicZone) {
        List<MergedCompletedPhysicalTherapySession> merged =
                new ArrayList<>(matchedCompleted.size() + manualSessions.size());
        for (FhirAppointmentSummary appt : matchedCompleted) {
            Instant start = FhirAppointments.requireStart(appt);
            LocalDate visitDate = LocalDate.ofInstant(start, clinicZone);
            PhysicalTherapyReliefRating rating = epicRatings.get(appt.fhirId());
            merged.add(new MergedCompletedPhysicalTherapySession(
                    PhysicalTherapySessionSource.EPIC, visitDate, start, appt.fhirId(), rating, appt, null));
        }
        for (PhysicalTherapyManualSessionEntity entity : manualSessions) {
            LocalDate visitDate = entity.getVisitDate();
            Instant sortInstant = manualSortInstant(entity, clinicZone);
            merged.add(new MergedCompletedPhysicalTherapySession(
                    PhysicalTherapySessionSource.MANUAL,
                    visitDate,
                    sortInstant,
                    entity.getId().toString(),
                    entity.toReliefRating(),
                    null,
                    entity));
        }
        merged.sort(Comparator.comparing(MergedCompletedPhysicalTherapySession::visitDate, Comparator.reverseOrder())
                .thenComparing(MergedCompletedPhysicalTherapySession::sortInstant, Comparator.reverseOrder())
                .thenComparing(MergedCompletedPhysicalTherapySession::tieBreakId));
        return merged;
    }

    /**
     * Returns the sorting timestamp for a manual PT session entity, falling back to clinic-local
     * start-of-day when {@code createdAt} has not yet been populated by JPA auditing.
     */
    static Instant manualSortInstant(PhysicalTherapyManualSessionEntity entity, ZoneId clinicZone) {
        return entity.getCreatedAt() != null
                ? entity.getCreatedAt()
                : entity.getVisitDate().atStartOfDay(clinicZone).toInstant();
    }

    /**
     * Returns the first non-null symptom relief rating in the reverse-chronologically sorted
     * merged completed list, or {@code null} when zero sessions are rated.
     */
    static @Nullable PhysicalTherapyReliefRating findLatestReliefRating(
            List<MergedCompletedPhysicalTherapySession> mergedCompleted) {
        for (MergedCompletedPhysicalTherapySession entry : mergedCompleted) {
            if (entry.reliefRating() != null) {
                return entry.reliefRating();
            }
        }
        return null;
    }

    /**
     * Resolves the reverse-chronological {@code Visit #N} number for a specific Epic or manual
     * session within the merged completed list, or {@code null} if not present.
     */
    static @Nullable Integer findVisitNumber(
            List<MergedCompletedPhysicalTherapySession> mergedCompleted,
            PhysicalTherapySessionSource source,
            String identifier) {
        int total = mergedCompleted.size();
        for (int i = 0; i < total; i++) {
            MergedCompletedPhysicalTherapySession entry = mergedCompleted.get(i);
            if (entry.source() == source && entry.tieBreakId().equals(identifier)) {
                return total - i;
            }
        }
        return null;
    }

    /**
     * Derives deduplicated {@code Previous PT Locations} autocomplete suggestions from upcoming and
     * completed Epic PT appointments and recent manual sessions. When a normalized clinic name
     * appears in both sources, {@link PhysicalTherapySessionSource#EPIC} wins so the Epic badge and street
     * address are preserved; results are sorted newest-first, breaking same-date ties Epic before
     * Manual, then clinic name ascending.
     */
    static List<PhysicalTherapyLocationSuggestion> buildLocationSuggestions(
            List<FhirAppointmentSummary> matchedUpcoming,
            List<FhirAppointmentSummary> matchedCompleted,
            List<PhysicalTherapyManualSessionEntity> manualSessions,
            PractitionerDirectory practitioners,
            Map<String, FhirLocationDetails> locations,
            PhysicalTherapyVisitClassifier classifier,
            ZoneId clinicZone) {
        Map<String, List<ClinicVisitObservation>> grouped = new LinkedHashMap<>();

        Stream.concat(matchedUpcoming.stream(), matchedCompleted.stream()).forEach(appt -> {
            FhirLocationDetails location = FhirAppointments.locationFor(appt, locations);
            String clinicName = FhirAppointments.blankToNull(FhirAppointments.resolveClinicName(appt, location));
            if (clinicName == null) {
                return;
            }
            boolean telehealth = classifier.isTelehealthVisit(appt, location);
            String streetAddress = null;
            if (!telehealth && location != null) {
                streetAddress = FhirAppointments.firstNonBlank(location.formattedAddress(), location.streetAddress());
            }
            String resolvedClinician =
                    FhirAppointments.resolveClinicianName(appt, practitioners.practitionerFor(appt), "");
            String therapist = resolvedClinician.isBlank() ? null : resolvedClinician;
            Instant start = FhirAppointments.requireStart(appt);
            LocalDate visitDate = LocalDate.ofInstant(start, clinicZone);
            grouped.computeIfAbsent(normalizeClinicKey(clinicName), ignored -> new ArrayList<>())
                    .add(new ClinicVisitObservation(
                            clinicName, streetAddress, therapist, visitDate, start, PhysicalTherapySessionSource.EPIC));
        });

        for (PhysicalTherapyManualSessionEntity entity : manualSessions) {
            String clinicName = FhirAppointments.blankToNull(entity.getClinicName());
            if (clinicName == null) {
                continue;
            }
            grouped.computeIfAbsent(normalizeClinicKey(clinicName), ignored -> new ArrayList<>())
                    .add(new ClinicVisitObservation(
                            clinicName,
                            null,
                            FhirAppointments.blankToNull(entity.getTherapistName()),
                            entity.getVisitDate(),
                            manualSortInstant(entity, clinicZone),
                            PhysicalTherapySessionSource.MANUAL));
        }

        List<PhysicalTherapyLocationSuggestion> suggestions = new ArrayList<>(grouped.size());
        for (List<ClinicVisitObservation> observations : grouped.values()) {
            observations.sort(Comparator.comparing(ClinicVisitObservation::visitDate, Comparator.reverseOrder())
                    .thenComparingInt(obs -> obs.source() == PhysicalTherapySessionSource.EPIC ? 0 : 1)
                    .thenComparing(ClinicVisitObservation::sortInstant, Comparator.reverseOrder()));

            ClinicVisitObservation epicWinner = observations.stream()
                    .filter(obs -> obs.source() == PhysicalTherapySessionSource.EPIC)
                    .findFirst()
                    .orElse(null);
            ClinicVisitObservation primary = epicWinner != null ? epicWinner : observations.getFirst();
            String streetAddress = epicWinner != null
                    ? observations.stream()
                            .filter(obs ->
                                    obs.source() == PhysicalTherapySessionSource.EPIC && obs.streetAddress() != null)
                            .map(ClinicVisitObservation::streetAddress)
                            .findFirst()
                            .orElse(null)
                    : null;
            String lastTherapist = observations.stream()
                    .filter(obs -> obs.therapistName() != null)
                    .map(ClinicVisitObservation::therapistName)
                    .findFirst()
                    .orElse(null);
            LocalDate lastVisitDate = observations.getFirst().visitDate();

            suggestions.add(new PhysicalTherapyLocationSuggestion(
                    primary.clinicName(), streetAddress, lastTherapist, lastVisitDate, primary.source()));
        }

        suggestions.sort(
                Comparator.comparing(PhysicalTherapyLocationSuggestion::lastVisitDate, Comparator.reverseOrder())
                        .thenComparingInt(s -> s.source() == PhysicalTherapySessionSource.EPIC ? 0 : 1)
                        .thenComparing(PhysicalTherapyLocationSuggestion::clinicName, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(suggestions);
    }

    private static String normalizeClinicKey(String clinicName) {
        return clinicName.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private record ClinicVisitObservation(
            String clinicName,
            @Nullable String streetAddress,
            @Nullable String therapistName,
            LocalDate visitDate,
            Instant sortInstant,
            PhysicalTherapySessionSource source) {}
}
