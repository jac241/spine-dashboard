package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates read-only retrieval, classification, optional enrichment, and reverse-chronological
 * ordering of completed spine pain procedures via {@link FhirOutpatientGateway}.
 *
 * <p><strong>Data Provenance:</strong> Executes live FHIR R4 reads routed by
 * {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the seeded
 * loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}): {@code GET /Procedure?patient={id}} plus optional deduplicated
 * {@code GET /Practitioner/{id}} and {@code GET /Location/{id}} enrichment reads strictly when
 * referenced IDs exist on matched procedures without inline display text. Performs all-time
 * lookback (no date cutoff), keeps {@code completed} status only, and performs zero PostgreSQL
 * reads or writes. Presentation formatting lives in {@code edu.jefferson.spine.web.presenter}.
 */
@Service
public class PainProcedureService {

    private static final Logger log = LoggerFactory.getLogger(PainProcedureService.class);
    private static final String DEFAULT_PROCEDURE_TITLE = "Spine Pain Procedure";

    private final FhirOutpatientGateway outpatientGateway;
    private final FhirCallScope callScope;
    private final PainProcedureClassifier classifier;

    public PainProcedureService(
            FhirOutpatientGateway outpatientGateway, FhirCallScope callScope, PainProcedureClassifier classifier) {
        this.outpatientGateway = outpatientGateway;
        this.callScope = callScope;
        this.classifier = classifier;
    }

    /**
     * Loads and classifies all completed spine pain procedures for the authenticated patient,
     * sorted newest-first by performed timestamp (nulls last, deterministic FHIR ID tie-breaker).
     *
     * <p><strong>Data Provenance:</strong> Queries FHIR R4 {@code GET /Procedure?patient={id}},
     * followed by optional concurrent, deduplicated {@code GET /Practitioner/{id}} and
     * {@code GET /Location/{id}} enrichment reads only when matched procedures carry references
     * without display text. HTTP {@code 404} enrichment misses omit the missing name without
     * failing the list.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never from client-supplied request parameters).
     * {@code callContext} is propagated explicitly into virtual-thread subtasks without relying on
     * thread-local {@code SecurityContextHolder}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable list of completed spine pain procedures sorted newest-first
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401} (cancelling
     *     in-flight sibling subtasks immediately)
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    public List<PainProcedure> loadProcedures(String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        List<FhirProcedureSummary> rawProcedures = callScope.runSingle(
                "pain-procedures", () -> outpatientGateway.fetchProcedures(fhirPatientId, callContext));

        List<FhirProcedureSummary> matched = rawProcedures.stream()
                .filter(proc -> "completed".equalsIgnoreCase(proc.status()))
                .filter(classifier::isPainProcedure)
                .sorted(Comparator.comparing(
                                FhirProcedureSummary::performedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(FhirProcedureSummary::fhirId))
                .toList();

        Enrichment enrichment = fetchMissingDisplayDetails(matched, callContext);

        List<PainProcedure> results =
                matched.stream().map(proc -> toPainProcedure(proc, enrichment)).toList();

        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        log.debug(
                "Pain Management procedures pipeline completed: dataSource={}, totalMs={}, fetched={}, matched={}, enrichedPractitioners={}, enrichedLocations={}",
                callContext.dataSource(),
                totalMs,
                rawProcedures.size(),
                results.size(),
                enrichment.practitioners().size(),
                enrichment.locations().size());

        return results;
    }

    private Enrichment fetchMissingDisplayDetails(List<FhirProcedureSummary> procedures, FhirCallContext callContext) {
        Set<String> practitionerIds = new LinkedHashSet<>();
        Set<String> locationIds = new LinkedHashSet<>();
        for (FhirProcedureSummary proc : procedures) {
            String practitionerId = proc.performerPractitionerId();
            if (isBlank(proc.performerDisplay()) && practitionerId != null && !practitionerId.isBlank()) {
                practitionerIds.add(practitionerId);
            }
            String locationId = proc.locationId();
            if (isBlank(proc.locationDisplay()) && locationId != null && !locationId.isBlank()) {
                locationIds.add(locationId);
            }
        }
        if (practitionerIds.isEmpty() && locationIds.isEmpty()) {
            return Enrichment.empty();
        }

        return callScope.run("pain-procedure-enrichment", scope -> {
            Map<String, StructuredTaskScope.Subtask<Optional<FhirPractitionerDetails>>> practitionerTasks =
                    new LinkedHashMap<>();
            for (String practitionerId : practitionerIds) {
                practitionerTasks.put(
                        practitionerId,
                        scope.fork(() -> outpatientGateway.fetchPractitioner(practitionerId, callContext)));
            }
            Map<String, StructuredTaskScope.Subtask<Optional<FhirLocationDetails>>> locationTasks =
                    new LinkedHashMap<>();
            for (String locationId : locationIds) {
                locationTasks.put(
                        locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, callContext)));
            }
            scope.join();

            Map<String, FhirPractitionerDetails> practitioners = new LinkedHashMap<>();
            practitionerTasks.forEach((id, task) -> task.get().ifPresent(details -> practitioners.put(id, details)));
            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            locationTasks.forEach((id, task) -> task.get().ifPresent(details -> locations.put(id, details)));
            return new Enrichment(Map.copyOf(practitioners), Map.copyOf(locations));
        });
    }

    private static PainProcedure toPainProcedure(FhirProcedureSummary proc, Enrichment enrichment) {
        String title = resolveTitle(proc);
        String performerName = resolvePerformerName(proc, enrichment.practitioners());
        String locationName = resolveLocationName(proc, enrichment.locations());
        String bodySite = joinBodySites(proc.bodySites());
        return new PainProcedure(proc.fhirId(), title, proc.performedAt(), performerName, locationName, bodySite);
    }

    private static String resolveTitle(FhirProcedureSummary proc) {
        String codeText = proc.codeText();
        if (codeText != null && !codeText.isBlank()) {
            return codeText.trim();
        }
        for (String label : proc.codeLabels()) {
            if (!label.isBlank()) {
                return label.trim();
            }
        }
        return DEFAULT_PROCEDURE_TITLE;
    }

    private static @Nullable String resolvePerformerName(
            FhirProcedureSummary proc, Map<String, FhirPractitionerDetails> practitioners) {
        String performerDisplay = proc.performerDisplay();
        if (performerDisplay != null && !performerDisplay.isBlank()) {
            return performerDisplay.trim();
        }
        String practitionerId = proc.performerPractitionerId();
        if (practitionerId != null && !practitionerId.isBlank()) {
            FhirPractitionerDetails details = practitioners.get(practitionerId);
            String displayName = details != null ? details.displayName() : null;
            if (displayName != null && !displayName.isBlank()) {
                return displayName.trim();
            }
        }
        return null;
    }

    private static @Nullable String resolveLocationName(
            FhirProcedureSummary proc, Map<String, FhirLocationDetails> locations) {
        String locationDisplay = proc.locationDisplay();
        if (locationDisplay != null && !locationDisplay.isBlank()) {
            return locationDisplay.trim();
        }
        String locationId = proc.locationId();
        if (locationId != null && !locationId.isBlank()) {
            FhirLocationDetails details = locations.get(locationId);
            String locationName = details != null ? details.name() : null;
            if (locationName != null && !locationName.isBlank()) {
                return locationName.trim();
            }
        }
        return null;
    }

    private static @Nullable String joinBodySites(List<String> bodySites) {
        List<String> cleaned = bodySites.stream()
                .filter(site -> !site.isBlank())
                .map(String::trim)
                .toList();
        return cleaned.isEmpty() ? null : String.join(", ", cleaned);
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    private record Enrichment(
            Map<String, FhirPractitionerDetails> practitioners, Map<String, FhirLocationDetails> locations) {

        static Enrichment empty() {
            return new Enrichment(Map.of(), Map.of());
        }
    }
}
