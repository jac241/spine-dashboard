package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainProcedureService} covering {@code completed}-only filtering, all-time
 * retention, reverse-chronological sorting with deterministic tie-breakers, optional deduplicated
 * {@code Practitioner}/{@code Location} enrichment, fail-fast {@code 401} sibling cancellation, and
 * non-{@code 401} outage wrapping.
 */
class PainProcedureServiceTest {

    @Test
    void filtersCompletedOnlyAllTimeSortsNewestFirstAndSkipsEnrichmentWhenDisplaysExist() {
        StubGateway gateway = new StubGateway();
        gateway.procedures = List.of(
                proc(
                        "proc-esi-old",
                        "completed",
                        "Lumbar Epidural Steroid Injection",
                        Instant.parse("2024-03-10T15:00:00Z"),
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center",
                        List.of("Lumbar spine")),
                proc(
                        "proc-mbb-new",
                        "completed",
                        "Diagnostic L4\u2013L5 Medial Branch Block",
                        Instant.parse("2026-11-15T15:30:00Z"),
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center",
                        List.of("L4-L5", "Lumbar spine")),
                proc("proc-null-b", "completed", "Trigger Point Injection", null, null, null, null, null, List.of()),
                proc("proc-null-a", "completed", "Facet Joint Injection", null, null, null, null, null, List.of()),
                proc(
                        "proc-in-progress",
                        "in-progress",
                        "Lumbar RFA",
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        null,
                        null,
                        null,
                        List.of()),
                proc(
                        "proc-error",
                        "entered-in-error",
                        "Epidural Injection",
                        Instant.parse("2026-12-21T15:00:00Z"),
                        null,
                        null,
                        null,
                        null,
                        List.of()),
                proc(
                        "proc-not-done",
                        "not-done",
                        "Nerve Block",
                        Instant.parse("2026-12-22T15:00:00Z"),
                        null,
                        null,
                        null,
                        null,
                        List.of()),
                proc(
                        "proc-prep",
                        "preparation",
                        "Discogram",
                        Instant.parse("2026-12-23T15:00:00Z"),
                        null,
                        null,
                        null,
                        null,
                        List.of()),
                proc(
                        "proc-colonoscopy",
                        "completed",
                        "Screening Colonoscopy",
                        Instant.parse("2026-12-01T15:00:00Z"),
                        null,
                        null,
                        null,
                        null,
                        List.of()));

        PainProcedureService service = newService(gateway);
        List<PainProcedure> results = service.loadProcedures("pat-elena", FhirCallContext.epic("tok"));

        assertThat(results)
                .extracting(PainProcedure::fhirProcedureId)
                .containsExactly("proc-mbb-new", "proc-esi-old", "proc-null-a", "proc-null-b");
        assertThat(results.getFirst().bodySite()).isEqualTo("L4-L5, Lumbar spine");
        assertThat(results.get(1).performedAt()).isEqualTo(Instant.parse("2024-03-10T15:00:00Z"));
        assertThat(results.get(2).performedAt()).isNull();
        assertThat(gateway.practitionerCalls).isEmpty();
        assertThat(gateway.locationCalls).isEmpty();
    }

    @Test
    void enrichesMissingDisplaysConcurrentlyWithDeduplicationAndTolerates404() {
        StubGateway gateway = new StubGateway();
        gateway.procedures = List.of(
                proc(
                        "proc-1",
                        "completed",
                        "Lumbar ESI",
                        Instant.parse("2026-11-01T15:00:00Z"),
                        "prac-nair",
                        null,
                        "loc-pain",
                        null,
                        List.of()),
                proc(
                        "proc-2",
                        "completed",
                        "Lumbar RFA",
                        Instant.parse("2026-10-01T15:00:00Z"),
                        "prac-nair",
                        "   ",
                        "loc-missing",
                        null,
                        List.of()));
        gateway.practitioners.put(
                "prac-nair", new FhirPractitionerDetails("prac-nair", "Dr. Priya Nair, MD", List.of()));
        gateway.locations.put(
                "loc-pain", new FhirLocationDetails("loc-pain", "Jefferson Pain Center", null, null, null, false));

        PainProcedureService service = newService(gateway);
        List<PainProcedure> results = service.loadProcedures("pat-enrich", FhirCallContext.epic("tok"));

        assertThat(results).hasSize(2);
        assertThat(results.getFirst().performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(results.getFirst().locationName()).isEqualTo("Jefferson Pain Center");
        assertThat(results.get(1).performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(results.get(1).locationName()).isNull();

        AtomicInteger nairCalls = gateway.practitionerCallCount.get("prac-nair");
        assertThat(nairCalls).isNotNull();
        assertThat(nairCalls.get()).isEqualTo(1);
        assertThat(gateway.locationCalls).containsExactlyInAnyOrder("loc-pain", "loc-missing");
    }

    @Test
    void propagates401FromEnrichmentAndCancelsInFlightSibling() {
        StubGateway gateway = new StubGateway();
        gateway.procedures = List.of(proc(
                "proc-1",
                "completed",
                "Lumbar ESI",
                Instant.parse("2026-11-01T15:00:00Z"),
                "prac-slow",
                null,
                "loc-401",
                null,
                List.of()));

        CountDownLatch siblingStarted = new CountDownLatch(1);
        AtomicBoolean siblingInterrupted = new AtomicBoolean(false);
        gateway.onFetchPractitioner = id -> {
            siblingStarted.countDown();
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException ex) {
                siblingInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        };
        gateway.onFetchLocation = id -> {
            try {
                siblingStarted.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            throw new FhirUnauthorizedException("Expired token");
        };

        PainProcedureService service = newService(gateway);
        assertThatThrownBy(() -> service.loadProcedures("pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(siblingInterrupted.get()).isTrue();
    }

    @Test
    void wrapsNon401FailureInFhirDataUnavailableException() {
        StubGateway gateway = new StubGateway();
        gateway.onFetchProcedures = () -> {
            throw new RuntimeException("Upstream 500");
        };

        PainProcedureService service = newService(gateway);
        assertThatThrownBy(() -> service.loadProcedures("pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private static PainProcedureService newService(StubGateway gateway) {
        FhirProperties fhirProps = new FhirProperties(
                "https://example.invalid/FHIR/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(5));
        return new PainProcedureService(
                gateway,
                new FhirCallScope(fhirProps),
                new PainProcedureClassifier(PainManagementProperties.defaults()));
    }

    private static FhirProcedureSummary proc(
            String id,
            String status,
            String codeText,
            @Nullable Instant performedAt,
            @Nullable String practitionerId,
            @Nullable String performerDisplay,
            @Nullable String locationId,
            @Nullable String locationDisplay,
            List<String> bodySites) {
        return new FhirProcedureSummary(
                id,
                status,
                codeText,
                List.of(codeText),
                performedAt,
                practitionerId,
                performerDisplay,
                locationId,
                locationDisplay,
                bodySites);
    }

    private static final class StubGateway implements FhirOutpatientGateway {
        List<FhirProcedureSummary> procedures = List.of();
        Map<String, FhirPractitionerDetails> practitioners = new ConcurrentHashMap<>();
        Map<String, FhirLocationDetails> locations = new ConcurrentHashMap<>();
        List<String> practitionerCalls = new CopyOnWriteArrayList<>();
        Map<String, AtomicInteger> practitionerCallCount = new ConcurrentHashMap<>();
        List<String> locationCalls = new CopyOnWriteArrayList<>();

        @Nullable
        Runnable onFetchProcedures;

        @Nullable
        Function<String, Optional<FhirPractitionerDetails>> onFetchPractitioner;

        @Nullable
        Function<String, Optional<FhirLocationDetails>> onFetchLocation;

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId,
                FhirCallContext callContext,
                String serviceCategory,
                Collection<String> statuses,
                LocalDate fromDate) {
            return List.of();
        }

        @Override
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
            practitionerCalls.add(practitionerId);
            practitionerCallCount
                    .computeIfAbsent(practitionerId, k -> new AtomicInteger())
                    .incrementAndGet();
            if (onFetchPractitioner != null) {
                return onFetchPractitioner.apply(practitionerId);
            }
            return Optional.ofNullable(practitioners.get(practitionerId));
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
                String practitionerId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
            locationCalls.add(locationId);
            if (onFetchLocation != null) {
                return onFetchLocation.apply(locationId);
            }
            return Optional.ofNullable(locations.get(locationId));
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext) {
            if (onFetchProcedures != null) {
                onFetchProcedures.run();
            }
            return procedures;
        }

        @Override
        public List<FhirMedicationRequestSummary> fetchMedicationRequests(
                String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }
    }
}
