package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Shared pure in-memory builder deduplicating and ranking Pain Management clinic autocomplete
 * suggestions across {@link PainVisitAggregator} and {@link PainProcedureAggregator}.
 *
 * <p><strong>Data Provenance:</strong> Operates solely on already-loaded observation snapshots
 * from Epic FHIR R4 (or demo HAPI FHIR R4) visits/referrals/procedures, local PostgreSQL
 * {@code pain_management_manual_visits} and/or {@code pain_management_manual_procedures}, and
 * static configured defaults ({@code spine.outpatient.pain.suggested-clinics}). Performs zero
 * network, database, or web-layer calls.
 */
final class PainClinicSuggestionBuilder {

    private PainClinicSuggestionBuilder() {}

    /**
     * Builds deduplicated clinic suggestions normalized via
     * {@link FhirAppointments#normalizeClinicKey(String)} with precedence {@code EPIC} &gt;
     * {@code RECENT} &gt; {@code SUGGESTED}.
     *
     * <p>When an {@code EPIC} clinic has no clinician name, falls back to the newest clinician name
     * from matching {@code RECENT} observations. {@code EPIC} and {@code RECENT} tiers sort by most
     * recent date descending (nulls last), then clinic name case-insensitively ascending.
     *
     * @param epicObservations observations derived from Epic visits, referrals, or procedures
     * @param recentObservations observations derived from local manual visits and/or procedures
     * @param configuredSuggestedClinics static configured default clinic names
     * @return immutable ranked list of {@link PainClinicSuggestion} entries
     */
    static List<PainClinicSuggestion> build(
            List<ClinicObservation> epicObservations,
            List<ClinicObservation> recentObservations,
            List<String> configuredSuggestedClinics) {
        Map<String, List<ClinicObservation>> epicByKey = groupByClinicKey(epicObservations);
        Map<String, List<ClinicObservation>> recentByKey = groupByClinicKey(recentObservations);

        List<RankedSuggestion> epicSuggestions = new ArrayList<>(epicByKey.size());
        Set<String> seenKeys = new LinkedHashSet<>();

        for (Map.Entry<String, List<ClinicObservation>> entry : epicByKey.entrySet()) {
            String key = entry.getKey();
            seenKeys.add(key);
            List<ClinicObservation> epicObs = sortObservationsNewestFirst(entry.getValue());
            List<ClinicObservation> recentObs =
                    recentByKey.containsKey(key) ? sortObservationsNewestFirst(recentByKey.get(key)) : List.of();
            ClinicObservation primary = epicObs.getFirst();
            String streetAddress = firstStreetAddress(epicObs);
            String clinician = firstClinician(epicObs);
            if (clinician == null) {
                clinician = firstClinician(recentObs);
            }
            epicSuggestions.add(new RankedSuggestion(
                    new PainClinicSuggestion(
                            primary.clinicName(), streetAddress, clinician, PainClinicSuggestion.Source.EPIC),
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

    private static Map<String, List<ClinicObservation>> groupByClinicKey(List<ClinicObservation> observations) {
        Map<String, List<ClinicObservation>> grouped = new LinkedHashMap<>();
        for (ClinicObservation obs : observations) {
            grouped.computeIfAbsent(FhirAppointments.normalizeClinicKey(obs.clinicName()), _ -> new ArrayList<>())
                    .add(obs);
        }
        return grouped;
    }

    private static @Nullable String firstStreetAddress(List<ClinicObservation> observations) {
        for (ClinicObservation obs : observations) {
            if (obs.streetAddress() != null) {
                return obs.streetAddress();
            }
        }
        return null;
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
                .thenComparingInt(obs -> obs.prioritizeOverReferral() ? 0 : 1)
                .thenComparing(ClinicObservation::observedTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ClinicObservation::sortInstant, Comparator.nullsLast(Comparator.reverseOrder())));
        return copy;
    }

    private static Comparator<RankedSuggestion> rankedSuggestionComparator() {
        return Comparator.comparing(RankedSuggestion::lastDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ranked -> ranked.suggestion().clinicName(), String.CASE_INSENSITIVE_ORDER);
    }

    /**
     * Normalized single-source observation contributing to clinic autocomplete deduplication.
     *
     * @param clinicName trimmed non-blank clinic display name
     * @param streetAddress physical street/mailing address for physical Epic locations, or
     *     {@code null}
     * @param clinicianName trimmed non-blank clinician/specialist name, or {@code null}
     * @param observedDate clinic-local date used as primary recency key, or {@code null}
     * @param observedTime clinic-local time breaking same-date ties, or {@code null}
     * @param sortInstant fallback timestamp breaking date/time ties, or {@code null}
     * @param prioritizeOverReferral {@code true} for visit/procedure records ordered ahead of
     *     same-date referral entries
     */
    record ClinicObservation(
            String clinicName,
            @Nullable String streetAddress,
            @Nullable String clinicianName,
            @Nullable LocalDate observedDate,
            @Nullable LocalTime observedTime,
            @Nullable Instant sortInstant,
            boolean prioritizeOverReferral) {}

    private record RankedSuggestion(
            PainClinicSuggestion suggestion, @Nullable LocalDate lastDate) {}
}
