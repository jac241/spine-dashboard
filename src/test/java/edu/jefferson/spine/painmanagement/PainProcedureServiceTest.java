package edu.jefferson.spine.painmanagement;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static edu.jefferson.spine.support.FhirWireMockStubs.EPIC_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirOk;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirStatus;
import static edu.jefferson.spine.support.FhirWireMockStubs.location;
import static edu.jefferson.spine.support.FhirWireMockStubs.practitioner;
import static edu.jefferson.spine.support.FhirWireMockStubs.procedure;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubLocation;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubLocationNotFound;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubPractitioner;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubProcedures;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spring integration tests for {@link PainProcedureService} covering {@code completed}-only
 * filtering, all-time retention, reverse-chronological sorting with deterministic tie-breakers,
 * optional deduplicated {@code Practitioner}/{@code Location} enrichment, fail-fast HTTP
 * {@code 401} sibling abort, and non-{@code 401} outage wrapping over WireMock FHIR R4.
 */
class PainProcedureServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PainProcedureService painProcedureService;

    @Test
    void filtersCompletedOnlyAllTimeSortsNewestFirstAndSkipsEnrichmentWhenDisplaysExist() {
        stubProcedures(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-elena",
                List.of(
                        procedure(
                                "proc-esi-old",
                                "completed",
                                "Lumbar Epidural Steroid Injection",
                                Instant.parse("2024-03-10T15:00:00Z"),
                                "prac-nair",
                                "Dr. Priya Nair, MD",
                                "loc-pain",
                                "Jefferson Pain Center",
                                List.of("Lumbar spine")),
                        procedure(
                                "proc-mbb-new",
                                "completed",
                                "Diagnostic L4\u2013L5 Medial Branch Block",
                                Instant.parse("2026-11-15T15:30:00Z"),
                                "prac-nair",
                                "Dr. Priya Nair, MD",
                                "loc-pain",
                                "Jefferson Pain Center",
                                List.of("L4-L5", "Lumbar spine")),
                        procedure(
                                "proc-null-b",
                                "completed",
                                "Trigger Point Injection",
                                null,
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-null-a",
                                "completed",
                                "Facet Joint Injection",
                                null,
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-in-progress",
                                "in-progress",
                                "Lumbar RFA",
                                Instant.parse("2026-12-20T15:00:00Z"),
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-error",
                                "entered-in-error",
                                "Epidural Injection",
                                Instant.parse("2026-12-21T15:00:00Z"),
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-not-done",
                                "not-done",
                                "Nerve Block",
                                Instant.parse("2026-12-22T15:00:00Z"),
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-prep",
                                "preparation",
                                "Discogram",
                                Instant.parse("2026-12-23T15:00:00Z"),
                                null,
                                null,
                                null,
                                null,
                                List.of()),
                        procedure(
                                "proc-colonoscopy",
                                "completed",
                                "Screening Colonoscopy",
                                Instant.parse("2026-12-01T15:00:00Z"),
                                null,
                                null,
                                null,
                                null,
                                List.of())));

        List<PainProcedure> results = painProcedureService.loadProcedures("pat-elena", FhirCallContext.epic("tok"));

        assertThat(results)
                .extracting(PainProcedure::fhirProcedureId)
                .containsExactly("proc-mbb-new", "proc-esi-old", "proc-null-a", "proc-null-b");
        assertThat(results.getFirst().bodySite()).isEqualTo("L4-L5, Lumbar spine");
        assertThat(results.get(1).performedAt()).isEqualTo(Instant.parse("2024-03-10T15:00:00Z"));
        assertThat(results.get(2).performedAt()).isNull();
        WIRE_MOCK.verify(0, getRequestedFor(urlPathMatching(EPIC_BASE + "/Practitioner/.*")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathMatching(EPIC_BASE + "/Location/.*")));
    }

    @Test
    void enrichesMissingDisplaysConcurrentlyWithDeduplicationAndTolerates404() {
        stubProcedures(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-enrich",
                List.of(
                        procedure(
                                "proc-1",
                                "completed",
                                "Lumbar ESI",
                                Instant.parse("2026-11-01T15:00:00Z"),
                                "prac-nair",
                                null,
                                "loc-pain",
                                null,
                                List.of()),
                        procedure(
                                "proc-2",
                                "completed",
                                "Lumbar RFA",
                                Instant.parse("2026-10-01T15:00:00Z"),
                                "prac-nair",
                                "   ",
                                "loc-missing",
                                null,
                                List.of())));
        stubPractitioner(WIRE_MOCK, EPIC_BASE, practitioner("prac-nair", "Dr. Priya Nair, MD", List.of()));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-pain", "Jefferson Pain Center", null, null, null, null, null, false));
        stubLocationNotFound(WIRE_MOCK, EPIC_BASE, "loc-missing");

        List<PainProcedure> results = painProcedureService.loadProcedures("pat-enrich", FhirCallContext.epic("tok"));

        assertThat(results).hasSize(2);
        assertThat(results.getFirst().performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(results.getFirst().locationName()).isEqualTo("Jefferson Pain Center");
        assertThat(results.get(1).performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(results.get(1).locationName()).isNull();

        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-nair")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-pain")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-missing")));
    }

    @Test
    void propagates401FromEnrichmentAndAbortsSlowSibling() {
        stubProcedures(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-401",
                List.of(procedure(
                        "proc-1",
                        "completed",
                        "Lumbar ESI",
                        Instant.parse("2026-11-01T15:00:00Z"),
                        "prac-slow",
                        null,
                        "loc-401",
                        null,
                        List.of())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-slow"))
                .willReturn(fhirOk(practitioner("prac-slow", "Dr. Slow, MD", List.of()))
                        .withFixedDelay(5_000)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Location/loc-401")).willReturn(fhirStatus(401)));

        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> painProcedureService.loadProcedures("pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .isLessThan(2_000);
    }

    @Test
    void wrapsNon401FailureInFhirDataUnavailableException() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Procedure")).willReturn(fhirStatus(500)));

        assertThatThrownBy(() -> painProcedureService.loadProcedures("pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }
}
