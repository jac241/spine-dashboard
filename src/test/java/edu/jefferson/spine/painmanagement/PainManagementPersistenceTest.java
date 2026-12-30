package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.audit.AuditActor;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests verifying JPA persistence, automatic {@code AuditingEntityListener} metadata,
 * optional nullable columns, chronological ordering, cross-patient isolation, and deletion for
 * {@link PainManagementManualVisitEntity}.
 */
class PainManagementPersistenceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PainManagementManualVisitRepository manualVisitRepository;

    @Autowired
    private PainVisitService painVisitService;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private TransactionTemplate tx;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void persistsManualVisitsWithAuditingChronologicalOrderingAndPatientIsolation() {
        PatientEntity patientA = patientRepository.saveAndFlush(
                new PatientEntity("fhir-pain-persist-a", "urn:oid:jefferson", "MRN-PM-A", "Patient A"));
        PatientEntity patientB = patientRepository.saveAndFlush(
                new PatientEntity("fhir-pain-persist-b", "urn:oid:jefferson", "MRN-PM-B", "Patient B"));

        authenticateAs(patientA, "proxy-actor-a");
        LocalDate baseDate = LocalDate.of(2027, 1, 10);

        PainManagementManualVisitEntity olderVisit =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientA.getId(),
                        baseDate.minusDays(5),
                        null,
                        "Rothman Orthopaedics — Pain Management",
                        null,
                        null));
        PainManagementManualVisitEntity sameDayFirst =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientA.getId(),
                        baseDate.plusDays(4),
                        LocalTime.of(9, 30),
                        "Penn Pain Medicine — Tuttleman",
                        "Dr. J. Morales, MD",
                        "Initial pain consult"));
        PainManagementManualVisitEntity sameDaySecond =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientA.getId(),
                        baseDate.plusDays(4),
                        LocalTime.of(14, 0),
                        "Jefferson Pain Center — Center City",
                        "Dr. Priya Nair, MD",
                        "Follow-up"));

        assertThat(olderVisit.getVisitTime()).isNull();
        assertThat(olderVisit.getSpecialistName()).isNull();
        assertThat(olderVisit.getNotes()).isNull();
        assertThat(sameDaySecond.getCreatedAt()).isNotNull();
        assertThat(sameDaySecond.getUpdatedAt()).isNotNull();
        assertThat(sameDaySecond.getCreatedBy()).isEqualTo("proxy-actor-a");
        assertThat(sameDaySecond.getUpdatedBy()).isEqualTo("proxy-actor-a");

        List<PainManagementManualVisitEntity> ordered =
                manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientA.getId());
        assertThat(ordered)
                .extracting(PainManagementManualVisitEntity::getId)
                .containsExactly(sameDaySecond.getId(), sameDayFirst.getId(), olderVisit.getId());

        assertThat(manualVisitRepository.findByIdAndPatientId(sameDayFirst.getId(), patientB.getId()))
                .isEmpty();
        assertThat(manualVisitRepository.findByIdAndPatientId(sameDayFirst.getId(), patientA.getId()))
                .isPresent();

        authenticateAs(patientA, "patient-self-a");
        sameDayFirst.update(new PainManagementManualVisitInput(
                baseDate.plusDays(5),
                LocalTime.of(11, 15),
                "Penn Pain Medicine — Tuttleman",
                "Dr. A. Patel, MD",
                "Updated focus"));
        PainManagementManualVisitEntity updated = manualVisitRepository.saveAndFlush(sameDayFirst);
        assertThat(updated.getCreatedBy()).isEqualTo("proxy-actor-a");
        assertThat(updated.getUpdatedBy()).isEqualTo("patient-self-a");
        assertThat(updated.getVisitDate()).isEqualTo(baseDate.plusDays(5));
        assertThat(updated.getVisitTime()).isEqualTo(LocalTime.of(11, 15));
        assertThat(updated.getSpecialistName()).isEqualTo("Dr. A. Patel, MD");
        assertThat(updated.getNotes()).isEqualTo("Updated focus");

        manualVisitRepository.delete(olderVisit);
        manualVisitRepository.flush();
        assertThat(manualVisitRepository.findByIdAndPatientId(olderVisit.getId(), patientA.getId()))
                .isEmpty();
    }

    @Test
    void concurrentDeletePreventsUpdateFromResurrectingRow() throws Exception {
        PatientEntity patient = patientRepository.saveAndFlush(
                new PatientEntity("fhir-pain-race", "urn:oid:jefferson", "MRN-PM-RACE", "Race Patient"));
        authenticateAs(patient, "race-actor");
        LocalDate visitDate = painVisitService.today().plusDays(3);

        PainManagementManualVisitEntity saved = manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patient.getId(), visitDate, LocalTime.of(10, 0), "Rothman Pain", "Dr. A", null));
        UUID visitId = saved.getId();

        // Thread 1 holds a FOR UPDATE lock while deleting the row; Thread 2 attempts updateManualVisit concurrently.
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch allowDeleteCommit = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> deleteFuture = executor.submit(() -> tx.executeWithoutResult(status -> {
                PainManagementManualVisitEntity locked = manualVisitRepository
                        .findLockedByIdAndPatientId(visitId, patient.getId())
                        .orElseThrow();
                lockHeld.countDown();
                try {
                    assertThat(allowDeleteCommit.await(5, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                manualVisitRepository.delete(locked);
                manualVisitRepository.flush();
            }));

            assertThat(lockHeld.await(5, TimeUnit.SECONDS)).isTrue();
            allowDeleteCommit.countDown();
            deleteFuture.get(5, TimeUnit.SECONDS);
        }

        // Update after concurrent delete MUST throw 404 (not resurrect the row via detached merge) and emit zero
        // audits.
        assertThatThrownBy(() -> painVisitService.updateManualVisit(
                        patient.getId(),
                        "fhir-pain-race",
                        FhirCallContext.epic("unused-tok"),
                        visitId,
                        new PainManagementManualVisitInput(
                                visitDate, LocalTime.of(11, 0), "Updated Clinic", "Dr. B", null),
                        new AuditActor("urn:test", "race-actor", null, "ROLE_PATIENT", "127.0.0.1")))
                .isInstanceOf(PainManagementVisitNotFoundException.class);
        assertThat(manualVisitRepository.findByIdAndPatientId(visitId, patient.getId()))
                .isEmpty();
        assertThat(auditEventRepository.findAll()).isEmpty();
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
