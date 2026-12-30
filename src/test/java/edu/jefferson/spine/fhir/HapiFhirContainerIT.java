package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ReferenceClientParam;
import edu.jefferson.spine.audit.AuditService;
import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.outpatient.OutpatientSchedule;
import edu.jefferson.spine.outpatient.OutpatientStatus;
import edu.jefferson.spine.outpatient.SpineVisit;
import edu.jefferson.spine.outpatient.SpineVisitClassifier;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitRepository;
import edu.jefferson.spine.painmanagement.PainManagementVisitClassifier;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainMedicationClassifier;
import edu.jefferson.spine.painmanagement.PainMedicationService;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainProcedureClassifier;
import edu.jefferson.spine.painmanagement.PainProcedureService;
import edu.jefferson.spine.painmanagement.PainVisitService;
import edu.jefferson.spine.painmanagement.PainVisitStatus;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyCompletedPage;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyEpicSessionRatingRepository;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionRepository;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySession;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessions;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyVisitClassifier;
import java.time.Clock;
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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Opt-in end-to-end integration test against a real {@code hapiproject/hapi:v8.12.0-1} R4 JPA
 * container verifying atomic transaction seeding, JPA search parameters, and live
 * {@link SpineVisitClassifier} filtering for all three demo patient personas.
 *
 * <p>Excluded from default {@code ./mvnw verify}; execute on demand via
 * {@code ./mvnw test -Phapi-it -Dskip.frontend=true}.
 */
@Tag("hapi-container")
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

    @Test
    void seedsRealHapiServerAndFiltersAllThreeDemoPersonas() {
        String demoBaseUrl = "http://" + HAPI.getHost() + ":" + HAPI.getMappedPort(HAPI_PORT) + "/fhir";
        FhirProperties fhirProperties = new FhirProperties(
                "https://unused.example/epic/FHIR/R4", null, Duration.ofSeconds(10), Duration.ofSeconds(15));
        DemoProperties demoProperties = new DemoProperties(true, demoBaseUrl, true, Duration.ofSeconds(10));
        OutpatientProperties outpatientProperties = OutpatientProperties.defaults();
        Clock clock = Clock.systemUTC();

        FhirContext fhirContext = new FhirConfig().fhirContextR4(fhirProperties);
        FhirClientFactory clientFactory = new FhirClientFactory(fhirContext, fhirProperties, demoProperties);
        DemoFhirSeedBundleBuilder bundleBuilder = new DemoFhirSeedBundleBuilder(clock, outpatientProperties);
        DemoFhirSeeder seeder = new DemoFhirSeeder(demoProperties, clientFactory, bundleBuilder);

        assertThat(seeder.ensureSeeded()).isTrue();
        assertThat(seeder.isSeeded()).isTrue();
        // Idempotent re-seed check
        seeder.markUnseeded();
        assertThat(seeder.ensureSeeded()).isTrue();

        HapiFhirPatientGateway patientGateway = new HapiFhirPatientGateway(clientFactory, fhirProperties);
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

        HapiFhirOutpatientGateway outpatientGateway = new HapiFhirOutpatientGateway(clientFactory, fhirContext);
        FhirAppointmentLoader appointmentLoader =
                new FhirAppointmentLoader(outpatientGateway, new FhirCallScope(fhirProperties));
        OutpatientCareService outpatientService = new OutpatientCareService(
                appointmentLoader, new SpineVisitClassifier(outpatientProperties), outpatientProperties, clock);
        PhysicalTherapyProperties ptProperties = PhysicalTherapyProperties.defaults();
        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(epicRatingRepo.findByPatientId(any())).thenReturn(List.of());
        PhysicalTherapyService ptService = new PhysicalTherapyService(
                appointmentLoader,
                new PhysicalTherapyVisitClassifier(ptProperties),
                ptProperties,
                outpatientProperties,
                clock,
                manualRepo,
                epicRatingRepo,
                mock(AuditService.class));
        PainManagementProperties painProperties = PainManagementProperties.defaults();
        FhirCallScope callScope = new FhirCallScope(fhirProperties);
        PainManagementManualVisitRepository painManualRepo = mock(PainManagementManualVisitRepository.class);
        when(painManualRepo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(any()))
                .thenReturn(List.of());
        PainVisitService painService = new PainVisitService(
                appointmentLoader,
                new PainManagementVisitClassifier(painProperties),
                outpatientProperties,
                painProperties,
                painManualRepo,
                mock(AuditService.class),
                clock);
        PainProcedureService painProcedureService =
                new PainProcedureService(outpatientGateway, callScope, new PainProcedureClassifier(painProperties));
        PainMedicationService painMedicationService =
                new PainMedicationService(outpatientGateway, callScope, new PainMedicationClassifier(painProperties));
        UUID elenaUuid = UUID.randomUUID();
        UUID jordanUuid = UUID.randomUUID();
        UUID robertUuid = UUID.randomUUID();
        UUID mayaUuid = UUID.randomUUID();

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
        List<PainProcedure> elenaProcedures =
                painProcedureService.loadProcedures(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(elenaProcedures)
                .extracting(PainProcedure::title)
                .containsExactly("Diagnostic L4\u2013L5 Medial Branch Block", "Lumbar Epidural Steroid Injection");
        assertThat(elenaProcedures.getFirst().performerName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(elenaProcedures.getFirst().locationName()).isEqualTo("Jefferson Pain Center");

        assertThat(painProcedureService.loadProcedures(
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isEmpty();

        List<PainProcedure> robertProcedures = painProcedureService.loadProcedures(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(robertProcedures).extracting(PainProcedure::title).containsExactly("Diagnostic Lumbar Discogram");

        assertThat(painProcedureService.loadProcedures(
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, FhirCallContext.demo()))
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
