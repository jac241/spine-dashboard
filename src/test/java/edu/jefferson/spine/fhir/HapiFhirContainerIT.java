package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.ReferenceClientParam;
import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.outpatient.OutpatientDashboardView;
import edu.jefferson.spine.outpatient.OutpatientStatus;
import edu.jefferson.spine.outpatient.SpineVisitCardView;
import edu.jefferson.spine.outpatient.SpineVisitClassifier;
import java.time.Clock;
import java.time.Duration;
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

        HapiFhirOutpatientGateway outpatientGateway = new HapiFhirOutpatientGateway(clientFactory, fhirContext);
        OutpatientCareService outpatientService = new OutpatientCareService(
                outpatientGateway,
                new SpineVisitClassifier(outpatientProperties),
                outpatientProperties,
                new MyChartProperties(null),
                fhirProperties,
                clock);

        // Elena Vance -> Visit Scheduled (2 matched visits, PCP/PT/Pain/cancelled/Ophthalmology filtered out)
        OutpatientDashboardView elena = outpatientService.loadOutpatientDashboard(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_PATIENT_NAME,
                FhirCallContext.demo());
        assertThat(elena.statusBanner().status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(elena.statusBanner().pillLabel()).isEqualTo("Visit Scheduled");
        assertThat(elena.statusBanner().message()).doesNotContainIgnoringCase("surgery");
        assertThat(elena.spineVisits()).hasSize(2);
        assertThat(elena.spineVisits())
                .extracting(SpineVisitCardView::clinicianName)
                .containsExactly("Dr. Marcus Thorne, MD", "Maya Patel, PA-C");
        assertThat(elena.spineVisits().getFirst().mapsUrl()).startsWith("https://maps.google.com/?q=");
        assertThat(elena.spineVisits().get(1).telehealth()).isTrue();

        // Jordan Ellis -> Ready to Schedule (PCP visit, PT referral, and completed referral filtered out)
        OutpatientDashboardView jordan = outpatientService.loadOutpatientDashboard(
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME,
                FhirCallContext.demo());
        assertThat(jordan.statusBanner().status()).isEqualTo(OutpatientStatus.READY_TO_SCHEDULE);
        assertThat(jordan.statusBanner().message()).doesNotContainIgnoringCase("surgery");
        assertThat(jordan.spineVisits()).isEmpty();
        assertThat(jordan.activeReferral()).isNotNull();
        assertThat(jordan.activeReferral().fhirReferralId()).isEqualTo("mock-ref-jordan-spine-new");
        assertThat(jordan.activeReferral().referralDescription()).isEqualTo("Neurosurgery Spine Consultation");

        // Robert Chen -> Surgery Scheduled (1 matched pre-op spine visit, Ophthalmology/PT/PCP filtered out)
        OutpatientDashboardView robert = outpatientService.loadOutpatientDashboard(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME,
                FhirCallContext.demo());
        assertThat(robert.statusBanner().status()).isEqualTo(OutpatientStatus.SURGERY_SCHEDULED);
        assertThat(robert.spineVisits()).hasSize(1);
        assertThat(robert.spineVisits().getFirst().clinicianName()).isEqualTo("Dr. Marcus Thorne, MD");

        // Verify remaining Phase 1 clinical resource categories are searchable by patient on real HAPI JPA
        IGenericClient demoClient = clientFactory.newClient(FhirCallContext.demo());
        assertThat(countByPatient(demoClient, MedicationRequest.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
        assertThat(countByPatient(demoClient, DiagnosticReport.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
        assertThat(countByPatient(demoClient, Observation.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(3);
        assertThat(countByPatient(demoClient, Procedure.class, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .isEqualTo(2);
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
