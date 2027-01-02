package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ReferenceClientParam;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.outpatient.OutpatientSchedule;
import edu.jefferson.spine.outpatient.OutpatientStatus;
import edu.jefferson.spine.outpatient.SpineVisit;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainMedicationService;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainProcedureService;
import edu.jefferson.spine.painmanagement.PainVisitService;
import edu.jefferson.spine.painmanagement.PainVisitStatus;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyCompletedPage;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySession;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessions;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import edu.jefferson.spine.support.TestcontainersConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.MedicationRequest;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Procedure;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Opt-in Spring Boot end-to-end integration test against a real {@code hapiproject/hapi:v8.12.0-1}
 * R4 JPA container and Testcontainers PostgreSQL, verifying atomic transaction seeding, JPA search
 * parameters, and live Spring-wired service orchestration across all four demo patient personas
 * with zero mocked repositories.
 *
 * <p>Excluded from default {@code ./mvnw verify}; execute on demand via
 * {@code ./mvnw test -Phapi-it -Dskip.frontend=true}.
 */
@Tag("hapi-container")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {"spine.demo.auto-seed=true", "spine.demo.seed-timeout=10s"})
@Testcontainers
class HapiFhirContainerIT {

    private static final int HAPI_PORT = 8080;

    @Container
    @SuppressWarnings("resource")
    private static final GenericContainer<?> HAPI = new GenericContainer<>("hapiproject/hapi:v8.12.0-1")
            .withExposedPorts(HAPI_PORT)
            .withEnv("hapi.fhir.fhir_version", "R4")
            .withEnv("hapi.fhir.client_id_strategy", "ANY")
            .waitingFor(Wait.forHttp("/fhir/metadata").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(3)));

    @DynamicPropertySource
    static void configureHapiEndpoints(DynamicPropertyRegistry registry) {
        registry.add(
                "spine.demo.fhir-base-url",
                () -> "http://" + HAPI.getHost() + ":" + HAPI.getMappedPort(HAPI_PORT) + "/fhir");
        registry.add("spine.fhir.base-url", () -> "https://unused.example/epic/FHIR/R4");
        registry.add("spine.epic.client-id", () -> "test-epic-client-id");
        registry.add("spine.epic.client-secret", () -> "test-epic-client-secret");
        registry.add("spine.epic.authorization-uri", () -> "https://unused.example/oauth2/authorize");
        registry.add("spine.epic.token-uri", () -> "https://unused.example/oauth2/token");
        registry.add("spine.epic.jwk-set-uri", () -> "https://unused.example/oauth2/.well-known/jwks.json");
        registry.add("spine.epic.issuer-uri", () -> "https://unused.example/oauth2");
    }

    @Autowired
    private DemoFhirSeeder seeder;

    @Autowired
    private HapiFhirPatientGateway patientGateway;

    @Autowired
    private FhirClientFactory clientFactory;

    @Autowired
    private OutpatientCareService outpatientService;

    @Autowired
    private PhysicalTherapyService ptService;

    @Autowired
    private PainVisitService painService;

    @Autowired
    private PainProcedureService painProcedureService;

    @Autowired
    private PainMedicationService painMedicationService;

    @Autowired
    private PatientRepository patientRepository;

    @Test
    void seedsRealHapiServerAndFiltersAllFourDemoPersonasThroughSpringServices() {
        assertThat(seeder.ensureSeeded()).isTrue();
        assertThat(seeder.isSeeded()).isTrue();
        // Idempotent re-seed check
        seeder.markUnseeded();
        assertThat(seeder.ensureSeeded()).isTrue();

        assertThat(patientGateway
                        .fetchPatient(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo())
                        .displayName())
                .isEqualTo(DemoPersonaFixtures.MOCK_PATIENT_NAME);
        assertThat(patientGateway
                        .fetchPatient(DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, FhirCallContext.demo())
                        .displayName())
                .isEqualTo(DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME);
        assertThat(patientGateway
                        .fetchPatient(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo())
                        .displayName())
                .isEqualTo(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME);
        assertThat(patientGateway
                        .fetchPatient(DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo())
                        .displayName())
                .isEqualTo(DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME);

        UUID elenaUuid =
                persistPatient(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, DemoPersonaFixtures.MOCK_PATIENT_NAME);
        UUID jordanUuid = persistPatient(
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME);
        UUID robertUuid = persistPatient(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME);
        UUID mayaUuid = persistPatient(
                DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME);

        // Elena Vance -> Visit Scheduled (2 matched visits, PCP/PT/Pain/cancelled/Ophthalmology filtered out)
        OutpatientSchedule elena =
                outpatientService.loadSchedule(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(elena.status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(elena.nextSurgeryAt()).isNull();
        assertThat(elena.spineVisits()).hasSize(2);
        assertThat(elena.spineVisits())
                .extracting(SpineVisit::clinicianName)
                .containsExactly("Dr. Marcus Thorne, MD", "Maya Patel, PA-C");
        assertThat(elena.spineVisits().getFirst().streetAddress()).isNotBlank();
        assertThat(elena.spineVisits().get(1).telehealth()).isTrue();

        // Elena Vance PT -> 2 upcoming + 12 completed (5 + 5 + 2 pagination)
        PhysicalTherapySessions elenaPt =
                ptService.loadSessions(elenaUuid, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(elenaPt.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_AND_COMPLETED);
        assertThat(elenaPt.upcomingVisits()).hasSize(2);
        assertThat(elenaPt.firstCompletedPage().totalCompletedCount()).isEqualTo(12);
        assertThat(elenaPt.firstCompletedPage().sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(12, 11, 10, 9, 8);
        assertThat(elenaPt.firstCompletedPage().remainingCount()).isEqualTo(7);
        PhysicalTherapyCompletedPage elenaPtPage2 = ptService.loadCompletedPage(
                elenaUuid, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo(), 2);
        assertThat(elenaPtPage2.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(7, 6, 5, 4, 3);
        assertThat(elenaPtPage2.remainingCount()).isEqualTo(2);
        PhysicalTherapyCompletedPage elenaPtPage3 = ptService.loadCompletedPage(
                elenaUuid, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo(), 3);
        assertThat(elenaPtPage3.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(2, 1);
        assertThat(elenaPtPage3.hasMore()).isFalse();

        // Jordan Ellis -> Ready to Schedule (PCP visit, PT referral, and completed referral filtered out)
        OutpatientSchedule jordan = outpatientService.loadSchedule(
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(jordan.status()).isEqualTo(OutpatientStatus.READY_TO_SCHEDULE);
        assertThat(jordan.nextSurgeryAt()).isNull();
        assertThat(jordan.spineVisits()).isEmpty();
        assertThat(jordan.activeReferral()).isNotNull();
        assertThat(jordan.activeReferral().fhirReferralId()).isEqualTo("mock-ref-jordan-spine-new");
        assertThat(jordan.activeReferral().description()).isEqualTo("Neurosurgery Spine Consultation");

        PhysicalTherapySessions jordanPt = ptService.loadSessions(
                jordanUuid, DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(jordanPt.status()).isEqualTo(PhysicalTherapyStatus.REFERRAL_ACTIVE);
        assertThat(jordanPt.activeReferral()).isNotNull();
        assertThat(jordanPt.activeReferral().fhirReferralId()).isEqualTo("mock-ref-jordan-pt");

        // Robert Chen -> Surgery Scheduled (1 matched pre-op spine visit, Ophthalmology/PT/PCP filtered out)
        OutpatientSchedule robert = outpatientService.loadSchedule(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(robert.status()).isEqualTo(OutpatientStatus.SURGERY_SCHEDULED);
        assertThat(robert.spineVisits()).hasSize(1);
        assertThat(robert.spineVisits().getFirst().clinicianName()).isEqualTo("Dr. Marcus Thorne, MD");

        PhysicalTherapySessions robertPt = ptService.loadSessions(
                robertUuid, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(robertPt.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_ONLY);
        assertThat(robertPt.upcomingVisits()).hasSize(1);
        assertThat(robertPt.firstCompletedPage().totalCompletedCount()).isEqualTo(0);

        // Maya Brooks -> Visit Scheduled (1 Spine Visit, 0 PT appointments, 0 PT referrals)
        OutpatientSchedule maya =
                outpatientService.loadSchedule(DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(maya.status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(maya.spineVisits()).hasSize(1);
        assertThat(maya.spineVisits().getFirst().clinicianName()).isEqualTo("Dr. Marcus Thorne, MD");

        PhysicalTherapySessions mayaPt = ptService.loadSessions(
                mayaUuid, DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(mayaPt.status()).isEqualTo(PhysicalTherapyStatus.NO_RECORDS);
        assertThat(mayaPt.upcomingVisits()).isEmpty();
        assertThat(mayaPt.firstCompletedPage().totalCompletedCount()).isEqualTo(0);
        assertThat(mayaPt.activeReferral()).isNull();

        // Pain Management states across all four demo personas
        PainVisitsOverview elenaPain =
                painService.loadVisits(elenaUuid, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(elenaPain.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(elenaPain.upcomingVisits()).hasSize(1);
        assertThat(elenaPain.upcomingVisits().getFirst().clinicName()).isEqualTo("Jefferson Pain Center");
        assertThat(elenaPain.upcomingVisits().getFirst().clinicianName()).isEqualTo("Dr. Priya Nair, MD");

        PainVisitsOverview jordanPain = painService.loadVisits(
                jordanUuid, DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(jordanPain.status()).isEqualTo(PainVisitStatus.READY_TO_SCHEDULE);
        assertThat(jordanPain.upcomingVisits()).isEmpty();
        assertThat(jordanPain.activeReferral()).isNotNull();
        assertThat(jordanPain.activeReferral().fhirReferralId()).isEqualTo("mock-ref-jordan-pain-active");

        PainVisitsOverview robertPain = painService.loadVisits(
                robertUuid, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(robertPain.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThat(robertPain.upcomingVisits()).isEmpty();
        assertThat(robertPain.activeReferral()).isNull();

        PainVisitsOverview mayaPain = painService.loadVisits(
                mayaUuid, DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(mayaPain.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThat(mayaPain.upcomingVisits()).isEmpty();
        assertThat(mayaPain.activeReferral()).isNull();

        // Pain Management procedures across all four demo personas
        List<PainProcedure> elenaProcedures = painProcedureService
                .loadProcedures(elenaUuid, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo())
                .procedures();
        assertThat(elenaProcedures)
                .extracting(PainProcedure::title)
                .containsExactly("Diagnostic L4\u2013L5 Medial Branch Block", "Lumbar Epidural Steroid Injection");
        assertThat(elenaProcedures.getFirst().performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(elenaProcedures.getFirst().locationName()).isEqualTo("Jefferson Pain Center");

        assertThat(painProcedureService
                        .loadProcedures(
                                jordanUuid,
                                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                                FhirCallContext.demo())
                        .procedures())
                .isEmpty();

        List<PainProcedure> robertProcedures = painProcedureService
                .loadProcedures(robertUuid, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo())
                .procedures();
        assertThat(robertProcedures).extracting(PainProcedure::title).containsExactly("Diagnostic Lumbar Discogram");

        assertThat(painProcedureService
                        .loadProcedures(
                                mayaUuid, DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo())
                        .procedures())
                .isEmpty();

        // Pain Management active medications across Elena Vance and Maya Brooks
        List<PainMedication> elenaMedications =
                painMedicationService.loadMedications(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(elenaMedications)
                .extracting(PainMedication::title)
                .containsExactly("Gabapentin 300 mg oral capsule", "Meloxicam 15 mg oral tablet");
        assertThat(elenaMedications.getFirst().dosageInstruction()).isNotBlank();
        assertThat(elenaMedications.getFirst().authoredOn()).isNotNull();
        assertThat(elenaMedications.getFirst().requesterDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(elenaMedications.get(1).dosageInstruction()).isNotBlank();
        assertThat(elenaMedications.get(1).authoredOn()).isNotNull();
        assertThat(elenaMedications.get(1).requesterDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(elenaMedications.getFirst().authoredOn())
                .isAfter(elenaMedications.get(1).authoredOn());

        assertThat(painMedicationService.loadMedications(
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isEmpty();

        // Verify remaining clinical resource categories are searchable by patient on real HAPI JPA
        IGenericClient demoClient = clientFactory.newClient(FhirCallContext.demo());
        assertThat(countByPatient(demoClient, MedicationRequest.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(6);
        assertThat(countByPatient(demoClient, DiagnosticReport.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
        assertThat(countByPatient(demoClient, Observation.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
        assertThat(countByPatient(demoClient, Procedure.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
    }

    private UUID persistPatient(String fhirPatientId, String displayName) {
        return patientRepository
                .saveAndFlush(new PatientEntity(fhirPatientId, null, null, displayName))
                .getId();
    }

    private static int countByPatient(
            IGenericClient client, Class<? extends org.hl7.fhir.r4.model.Resource> type, String patientId) {
        Bundle bundle = client.search()
                .forResource(type)
                .where(new ReferenceClientParam("patient").hasId(patientId))
                .returnBundle(Bundle.class)
                .execute();
        return bundle.getEntry().size();
    }
}
