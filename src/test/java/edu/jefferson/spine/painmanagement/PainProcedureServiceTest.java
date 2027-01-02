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

import edu.jefferson.spine.audit.AuditActor;
import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spring integration tests for {@link PainProcedureService} covering {@code completed}-only
 * filtering, all-time retention, merged calendar-date ordering with local manual procedures,
 * decoupled clinic suggestions, optional deduplicated {@code Practitioner}/{@code Location}
 * enrichment, cross-field duration validation, ownership isolation, {@code PESSIMISTIC_WRITE}
 * locking, atomic non-PHI auditing, fail-fast HTTP {@code 401} sibling abort, and fail-closed
 * non-{@code 401} outage handling over WireMock FHIR R4 and Testcontainers PostgreSQL.
 */
class PainProcedureServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PainProcedureService painProcedureService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PainManagementManualProcedureRepository manualProcedureRepository;

    @Autowired
    private PainManagementManualVisitRepository manualVisitRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private TransactionTemplate tx;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void filtersCompletedOnlyAllTimeSortsNewestFirstAndSkipsEnrichmentWhenDisplaysExist() {
        PatientEntity patient = persistPatient("pat-elena", "Elena Vance");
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
                                "proc-mild-sedation",
                                "completed",
                                "Mild Sedation for Screening",
                                Instant.parse("2026-12-01T15:00:00Z"),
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

        PainProceduresOverview overview =
                painProcedureService.loadProcedures(patient.getId(), "pat-elena", FhirCallContext.epic("tok"));
        List<PainProcedure> results = overview.procedures();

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
        PatientEntity patient = persistPatient("pat-enrich", "Enrich Patient");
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

        List<PainProcedure> results = painProcedureService
                .loadProcedures(patient.getId(), "pat-enrich", FhirCallContext.epic("tok"))
                .procedures();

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
    void mergesManualProceduresBuildsDecoupledSuggestionsValidatesAndAuditsAtomically() {
        testClock.fixAt(Instant.parse("2026-12-30T15:00:00Z"));
        PatientEntity patient = persistPatient("pat-crud", "Elena Vance");
        PatientEntity otherPatient = persistPatient("pat-other", "Other Patient");
        authenticateAs(patient, "proxy-proc-actor");
        AuditActor actor =
                new AuditActor("urn:test", "proxy-proc-actor", "Patient/pat-crud", "ROLE_PATIENT", "10.0.0.1");

        // Seed a local manual pain visit strictly to verify Recent suggestion reuse without calling /Appointment
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patient.getId(),
                LocalDate.of(2026, 12, 1),
                LocalTime.of(10, 0),
                "Outside Visit Pain Clinic",
                "Dr. Visit Specialist",
                null));

        stubProcedures(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-crud",
                List.of(procedure(
                        "proc-epic-same-day",
                        "completed",
                        "Diagnostic L4\u2013L5 Medial Branch Block",
                        Instant.parse("2026-11-15T15:30:00Z"),
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center",
                        List.of("L4-L5"))));

        PainProceduresOverview created = painProcedureService.createManualProcedure(
                patient.getId(),
                "pat-crud",
                FhirCallContext.epic("tok"),
                new PainManagementManualProcedureInput(
                        PainProcedureType.MILD_PROCEDURE,
                        "  L4\u2013L5, L5\u2013S1,  ",
                        SpinalLaterality.BILATERAL,
                        LocalDate.of(2026, 11, 15),
                        PainReliefLevel.SIGNIFICANT,
                        false,
                        6,
                        PainReliefDurationUnit.WEEKS,
                        "  Rothman Pain\u00A0Center  ",
                        "  Dr. J. Morales, MD  "),
                actor);

        // Epic sorts before Manual on same calendar date; /Appointment is never invoked
        assertThat(created.procedures()).hasSize(2);
        assertThat(created.procedures().get(0).source()).isEqualTo(PainProcedureSource.EPIC);
        PainProcedure manual = created.procedures().get(1);
        assertThat(manual.source()).isEqualTo(PainProcedureSource.MANUAL);
        assertThat(manual.spinalLevel()).isEqualTo("L4\u2013L5, L5\u2013S1");
        assertThat(manual.locationName()).isEqualTo("Rothman Pain\u00A0Center");
        assertThat(manual.performerName()).isEqualTo("Dr. J. Morales, MD");
        UUID manualId = manual.manualProcedureId();
        assertThat(manualId).isNotNull();

        assertThat(created.clinicSuggestions())
                .extracting(PainClinicSuggestion::clinicName)
                .containsSubsequence("Jefferson Pain Center", "Outside Visit Pain Clinic", "Rothman Pain\u00A0Center");
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment")));

        // Cross-patient edit / update (even with invalid payload!) / delete all throw NotFound
        PainManagementManualProcedureInput invalidFuture = new PainManagementManualProcedureInput(
                PainProcedureType.UNSURE,
                null,
                null,
                LocalDate.of(2027, 1, 1),
                PainReliefLevel.NO_RELIEF,
                true,
                5,
                PainReliefDurationUnit.DAYS,
                null,
                null);
        assertThatThrownBy(() -> painProcedureService.loadManualProcedureForEdit(otherPatient.getId(), manualId))
                .isInstanceOf(PainManagementProcedureNotFoundException.class);
        assertThatThrownBy(() -> painProcedureService.updateManualProcedure(
                        otherPatient.getId(), "pat-other", FhirCallContext.epic("tok"), manualId, invalidFuture, actor))
                .isInstanceOf(PainManagementProcedureNotFoundException.class);
        assertThatThrownBy(() -> painProcedureService.deleteManualProcedure(
                        otherPatient.getId(), "pat-other", FhirCallContext.epic("tok"), manualId, actor))
                .isInstanceOf(PainManagementProcedureNotFoundException.class);

        // Domain cross-field duration validation rejects contradictory and out-of-bounds payloads
        assertThatThrownBy(() -> painProcedureService.createManualProcedure(
                        patient.getId(), "pat-crud", FhirCallContext.epic("tok"), invalidFuture, actor))
                .isInstanceOf(PainManagementProcedureValidationException.class);
        assertThatThrownBy(() -> painProcedureService.createManualProcedure(
                        patient.getId(),
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualProcedureInput(
                                PainProcedureType.EPIDURAL_STEROID_INJECTION,
                                null,
                                null,
                                LocalDate.of(2026, 10, 1),
                                PainReliefLevel.NO_RELIEF,
                                true,
                                null,
                                null,
                                null,
                                null),
                        actor))
                .isInstanceOf(PainManagementProcedureValidationException.class);
        assertThatThrownBy(() -> painProcedureService.createManualProcedure(
                        patient.getId(),
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualProcedureInput(
                                PainProcedureType.EPIDURAL_STEROID_INJECTION,
                                null,
                                null,
                                LocalDate.of(2026, 10, 1),
                                PainReliefLevel.PARTIAL,
                                false,
                                105,
                                PainReliefDurationUnit.WEEKS,
                                null,
                                null),
                        actor))
                .isInstanceOf(PainManagementProcedureValidationException.class);
        assertThatThrownBy(() -> painProcedureService.createManualProcedure(
                        patient.getId(),
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualProcedureInput(
                                PainProcedureType.EPIDURAL_STEROID_INJECTION,
                                null,
                                null,
                                LocalDate.of(1989, 12, 31),
                                PainReliefLevel.PARTIAL,
                                false,
                                null,
                                null,
                                null,
                                null),
                        actor))
                .isInstanceOf(PainManagementProcedureValidationException.class);

        // Update + delete commit and emit non-PHI audits
        PainProceduresOverview updated = painProcedureService.updateManualProcedure(
                patient.getId(),
                "pat-crud",
                FhirCallContext.epic("tok"),
                manualId,
                new PainManagementManualProcedureInput(
                        PainProcedureType.INTRACEPT_PROCEDURE,
                        "L4, L5",
                        null,
                        LocalDate.of(2026, 12, 10),
                        PainReliefLevel.PARTIAL,
                        true,
                        null,
                        null,
                        "Penn Pain Medicine",
                        null),
                actor);
        assertThat(updated.procedures().getFirst().source()).isEqualTo(PainProcedureSource.MANUAL);
        assertThat(updated.procedures().getFirst().reliefStillActive()).isTrue();

        PainProceduresOverview deleted = painProcedureService.deleteManualProcedure(
                patient.getId(), "pat-crud", FhirCallContext.epic("tok"), manualId, actor);
        assertThat(deleted.procedures()).hasSize(1);
        assertThat(deleted.procedures().getFirst().source()).isEqualTo(PainProcedureSource.EPIC);

        List<AuditEventEntity> audits = auditEventRepository.findAll();
        assertThat(audits)
                .extracting(AuditEventEntity::getEventType)
                .containsExactlyInAnyOrder(
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED,
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_UPDATED,
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_DELETED);
        for (AuditEventEntity audit : audits) {
            assertThat(audit.getDetails())
                    .containsKeys("procedureId", "procedureSource", "reliefLevel")
                    .doesNotContainKeys(
                            "procedureType",
                            "spinalLevel",
                            "laterality",
                            "clinicName",
                            "performerName",
                            "reliefStillActive",
                            "reliefDurationValue",
                            "reliefDurationUnit");
        }
    }

    @Test
    void concurrentDeletePreventsUpdateFromResurrectingManualProcedure() throws Exception {
        PatientEntity patient = persistPatient("pat-proc-race", "Race Patient");
        authenticateAs(patient, "race-proc-actor");
        LocalDate procDate = painProcedureService.today().minusDays(10);

        PainManagementManualProcedureEntity saved =
                manualProcedureRepository.saveAndFlush(new PainManagementManualProcedureEntity(
                        patient.getId(),
                        new PainManagementManualProcedureInput(
                                PainProcedureType.FACET_JOINT_INJECTION,
                                "L4\u2013L5",
                                SpinalLaterality.LEFT,
                                procDate,
                                PainReliefLevel.MINIMAL,
                                false,
                                2,
                                PainReliefDurationUnit.WEEKS,
                                "Rothman Pain",
                                "Dr. A")));
        UUID procedureId = saved.getId();

        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch updateStarted = new CountDownLatch(1);
        CountDownLatch allowDeleteCommit = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> deleteFuture = executor.submit(() -> tx.executeWithoutResult(_ -> {
                PainManagementManualProcedureEntity locked = manualProcedureRepository
                        .findLockedByIdAndPatientId(procedureId, patient.getId())
                        .orElseThrow();
                lockHeld.countDown();
                try {
                    assertThat(allowDeleteCommit.await(5, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                manualProcedureRepository.delete(locked);
                manualProcedureRepository.flush();
            }));

            assertThat(lockHeld.await(5, TimeUnit.SECONDS)).isTrue();

            Future<?> updateFuture = executor.submit(() -> {
                authenticateAs(patient, "race-proc-actor");
                try {
                    updateStarted.countDown();
                    painProcedureService.updateManualProcedure(
                            patient.getId(),
                            "pat-proc-race",
                            FhirCallContext.epic("unused-tok"),
                            procedureId,
                            new PainManagementManualProcedureInput(
                                    PainProcedureType.MILD_PROCEDURE,
                                    "L4\u2013L5",
                                    SpinalLaterality.RIGHT,
                                    procDate,
                                    PainReliefLevel.SIGNIFICANT,
                                    true,
                                    null,
                                    null,
                                    "Updated Clinic",
                                    "Dr. B"),
                            new AuditActor("urn:test", "race-proc-actor", null, "ROLE_PATIENT", "127.0.0.1"));
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });

            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            // Confirm update genuinely blocks on the PESSIMISTIC_WRITE lock held by the delete transaction.
            assertThatThrownBy(() -> updateFuture.get(200, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);

            allowDeleteCommit.countDown();
            deleteFuture.get(5, TimeUnit.SECONDS);

            assertThatThrownBy(() -> updateFuture.get(5, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(PainManagementProcedureNotFoundException.class);
        }

        assertThat(manualProcedureRepository.findByIdAndPatientId(procedureId, patient.getId()))
                .isEmpty();
        assertThat(auditEventRepository.findAll()).isEmpty();
    }

    @Test
    void propagates401FromEnrichmentAndAbortsSlowSibling() {
        PatientEntity patient = persistPatient("pat-401", "Auth Patient");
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
        assertThatThrownBy(() -> painProcedureService.loadProcedures(
                        patient.getId(), "pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .isLessThan(2_000);
    }

    @Test
    void failsClosedOnOutageAndCommitsCreateBeforePostCommitRefreshFailure() {
        PatientEntity patient = persistPatient("pat-500", "Outage Patient");
        authenticateAs(patient, "outage-proc-actor");
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Procedure")).willReturn(fhirStatus(500)));

        assertThatThrownBy(() ->
                        painProcedureService.loadProcedures(patient.getId(), "pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        assertThatThrownBy(() -> painProcedureService.createManualProcedure(
                        patient.getId(),
                        "pat-500",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualProcedureInput(
                                PainProcedureType.SACROILIAC_JOINT_INJECTION,
                                "SI joint",
                                SpinalLaterality.LEFT,
                                painProcedureService.today().minusDays(2),
                                PainReliefLevel.PARTIAL,
                                false,
                                10,
                                PainReliefDurationUnit.DAYS,
                                "Outside Clinic",
                                "Dr. M"),
                        new AuditActor("urn:test", "outage-proc-actor", null, "ROLE_PATIENT", "127.0.0.1")))
                .isInstanceOf(FhirDataUnavailableException.class);

        assertThat(manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(patient.getId()))
                .hasSize(1);
        assertThat(auditEventRepository.findAll())
                .extracting(AuditEventEntity::getEventType)
                .containsExactly(AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED);
    }

    private PatientEntity persistPatient(String fhirId, String name) {
        return patientRepository.saveAndFlush(
                new PatientEntity(fhirId, "urn:oid:jefferson", "MRN-" + UUID.randomUUID(), name));
    }

    private static void authenticateAs(PatientEntity patient, String actorSubject) {
        SpineUserPrincipal principal = SpineUserPrincipal.forMockPersona(
                patient.getId(),
                patient.getFhirPatientId(),
                actorSubject,
                SpineUserPrincipal.ROLE_PATIENT,
                patient.getDisplayName() != null ? patient.getDisplayName() : "Patient");
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }
}
