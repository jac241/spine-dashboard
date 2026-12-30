package edu.jefferson.spine.fhir;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.web.presenter.ClinicalDisplayFormatter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

/**
 * WireMock contract tests covering all seven operations of {@link HapiFhirOutpatientGateway} across
 * both {@link FhirCallContext#epic(String)} and {@link FhirCallContext#demo()}.
 */
class HapiFhirOutpatientGatewayTest {

    private WireMockServer wireMock;
    private FhirContext fhirContext;
    private FhirClientFactory clientFactory;
    private HapiFhirOutpatientGateway gateway;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        FhirProperties properties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5));
        DemoProperties demoProperties =
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(2));
        fhirContext = new FhirConfig().fhirContextR4(properties);
        clientFactory = new FhirClientFactory(fhirContext, properties, demoProperties);
        gateway = new HapiFhirOutpatientGateway(clientFactory, fhirContext);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void fetchAppointmentsQueriesCategoryStatusDateAndIgnoresOperationOutcome() throws IOException {
        String body = loadFixture("fhir/appointments-clinic-bundle.json");
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("date", equalTo("ge2027-01-01"))
                .willReturn(jsonOk(body)));

        List<FhirAppointmentSummary> results = gateway.fetchAppointments(
                "pat-123", FhirCallContext.epic("epic-bearer-token"), "appointment", LocalDate.of(2027, 1, 1));

        assertThat(results).hasSize(4);

        FhirAppointmentSummary booked = results.getFirst();
        assertThat(booked.fhirId()).isEqualTo("appt-spine-booked");
        assertThat(booked.status()).isEqualTo("booked");
        assertThat(booked.start()).isEqualTo(Instant.parse("2027-01-06T15:30:00Z"));
        assertThat(booked.end()).isEqualTo(Instant.parse("2027-01-06T16:00:00Z"));
        assertThat(booked.practitionerId()).isEqualTo("prac-thorne");
        assertThat(booked.practitionerDisplay()).isEqualTo("Dr. Marcus Thorne, MD");
        assertThat(booked.locationId()).isEqualTo("loc-jefferson-spine");
        assertThat(booked.locationDisplay()).isEqualTo("Jefferson Spine Clinic");
        assertThat(booked.serviceTypes()).containsExactly("Spine Consultation");
        assertThat(booked.specialties()).containsExactly("Orthopedic Spine");
        assertThat(booked.appointmentType()).isEqualTo("Follow-up & MRI review");
        assertThat(booked.virtualIndicator()).isFalse();

        FhirAppointmentSummary arrived = results.get(1);
        assertThat(arrived.fhirId()).isEqualTo("appt-spine-arrived");
        assertThat(arrived.end()).isNull();
        assertThat(arrived.practitionerId()).isEqualTo("prac-thorne");

        FhirAppointmentSummary telehealth = results.get(3);
        assertThat(telehealth.fhirId()).isEqualTo("appt-spine-telehealth");
        assertThat(telehealth.virtualIndicator()).isTrue();
        assertThat(telehealth.practitionerId()).isEqualTo("prac-patel");

        wireMock.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("status", equalTo("booked,arrived,checked-in"))
                .withQueryParam("date", equalTo("ge2027-01-01")));
    }

    @Test
    void fetchAppointmentsWithExplicitStatusesSupportsFulfilledLookbackToleratesOperationOutcomeAndMaps401() {
        String bundleWithFulfilledAndOutcome = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "OperationOutcome",
                        "issue": [{"severity": "information", "code": "informational", "diagnostics": "partial"}]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Appointment",
                        "id": "appt-pt-fulfilled-1",
                        "status": "fulfilled",
                        "serviceCategory": [{"coding": [{"system": "http://terminology.hl7.org/CodeSystem/service-category", "code": "appointment"}]}],
                        "serviceType": [{"text": "Physical Therapy"}],
                        "specialty": [{"text": "Physical Therapy"}],
                        "description": "McKenzie Extension & Core",
                        "start": "2026-12-18T15:00:00Z",
                        "end": "2026-12-18T15:45:00Z",
                        "participant": [
                          {"actor": {"reference": "Patient/pat-123"}, "status": "accepted"},
                          {"actor": {"reference": "Practitioner/prac-rivera", "display": "Alex Rivera, PT, DPT"}, "status": "accepted"},
                          {"actor": {"reference": "Location/loc-pt", "display": "Moss-Magee Spine PT"}, "status": "accepted"}
                        ]
                      }
                    }
                  ]
                }
                """;
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("status", equalTo("booked,arrived,checked-in,fulfilled"))
                .withQueryParam("date", equalTo("ge2026-07-05"))
                .willReturn(jsonOk(bundleWithFulfilledAndOutcome)));

        List<FhirAppointmentSummary> results = gateway.fetchAppointments(
                "pat-123",
                FhirCallContext.epic("epic-bearer-token"),
                "appointment",
                List.of("booked", "arrived", "checked-in", "fulfilled"),
                LocalDate.of(2026, 7, 5));

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().fhirId()).isEqualTo("appt-pt-fulfilled-1");
        assertThat(results.getFirst().status()).isEqualTo("fulfilled");
        assertThat(results.getFirst().description()).isEqualTo("McKenzie Extension & Core");

        wireMock.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token"))
                .withQueryParam("status", equalTo("booked,arrived,checked-in,fulfilled"))
                .withQueryParam("date", equalTo("ge2026-07-05")));

        assertThatThrownBy(() -> gateway.fetchAppointments(
                        "pat-123",
                        FhirCallContext.epic("epic-bearer-token"),
                        "appointment",
                        List.of("   "),
                        LocalDate.of(2026, 7, 5)))
                .isInstanceOf(IllegalArgumentException.class);

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        assertThatThrownBy(() -> gateway.fetchAppointments(
                        "pat-123",
                        FhirCallContext.epic("expired-token"),
                        "appointment",
                        List.of("booked", "fulfilled"),
                        LocalDate.of(2026, 7, 5)))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void demoContextRoutesToDemoPathWithoutAuthorizationHeader() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));

        List<FhirAppointmentSummary> results = gateway.fetchAppointments(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                FhirCallContext.demo(),
                "appointment",
                LocalDate.of(2027, 1, 1));

        assertThat(results).hasSize(4);
        wireMock.verify(getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withHeader("Authorization", absent())
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID)));
    }

    @Test
    void fetchAppointmentsSupportsSurgeryCategoryAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-surgery-bundle.json"))));

        List<FhirAppointmentSummary> surgeries = gateway.fetchAppointments(
                "pat-123", FhirCallContext.epic("epic-bearer-token"), "surgery", LocalDate.of(2027, 1, 1));
        assertThat(surgeries)
                .extracting(FhirAppointmentSummary::fhirId)
                .containsExactly("surg-spine-1", "surg-cataract-1");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        assertThatThrownBy(() -> gateway.fetchAppointments(
                        "pat-123", FhirCallContext.epic("expired-token"), "appointment", LocalDate.of(2027, 1, 1)))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchPractitionerExtractsNameAndQualificationsAndMaps404And401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));

        Optional<FhirPractitionerDetails> details =
                gateway.fetchPractitioner("prac-thorne", FhirCallContext.epic("epic-bearer-token"));
        assertThat(details).isPresent();
        assertThat(details.get().fhirId()).isEqualTo("prac-thorne");
        assertThat(details.get().displayName()).isEqualTo("Dr. Marcus Thorne, MD");
        assertThat(details.get().qualifications()).contains("MD");
        wireMock.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token")));

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/missing-prac"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
        assertThat(gateway.fetchPractitioner("missing-prac", FhirCallContext.epic("epic-bearer-token")))
                .isEmpty();

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/unauth-prac"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchPractitioner("unauth-prac", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchPractitionerRolesIgnoresOperationOutcomeAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));

        List<FhirPractitionerRoleDetails> roles =
                gateway.fetchPractitionerRoles("prac-thorne", FhirCallContext.epic("epic-bearer-token"));
        assertThat(roles).hasSize(1);
        assertThat(roles.getFirst().fhirId()).isEqualTo("role-thorne-spine");
        assertThat(roles.getFirst().practitionerId()).isEqualTo("prac-thorne");
        assertThat(roles.getFirst().roles()).containsExactly("Attending Surgeon");
        assertThat(roles.getFirst().specialties()).containsExactly("Neurosurgery", "Orthopedic Spine");
        assertThat(roles.getFirst().locationIds()).containsExactly("loc-jefferson-spine");
        assertThat(roles.getFirst().locationDisplays()).containsExactly("Jefferson Spine Clinic");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchPractitionerRoles("prac-thorne", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchLocationParsesPhysicalAndVirtualLocationsAndMaps404And401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-missing"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-unauth"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        Optional<FhirLocationDetails> physical =
                gateway.fetchLocation("loc-jefferson-spine", FhirCallContext.epic("epic-bearer-token"));
        assertThat(physical).isPresent();
        assertThat(physical.get().name()).isEqualTo("Jefferson Spine Clinic");
        assertThat(physical.get().streetAddress()).isEqualTo("111 S. 11th St, Suite 400");
        assertThat(physical.get().formattedAddress()).isEqualTo("111 S. 11th St, Suite 400, Philadelphia, PA 19107");
        assertThat(physical.get().phone()).isEqualTo("215-955-7000");
        assertThat(physical.get().virtualLocation()).isFalse();

        Optional<FhirLocationDetails> virtual =
                gateway.fetchLocation("loc-virtual-spine", FhirCallContext.epic("epic-bearer-token"));
        assertThat(virtual).isPresent();
        assertThat(virtual.get().streetAddress()).isNull();
        assertThat(virtual.get().virtualLocation()).isTrue();
        assertThat(virtual.get().phone()).isEqualTo("1-800-533-3669");

        assertThat(gateway.fetchLocation("loc-missing", FhirCallContext.epic("epic-bearer-token")))
                .isEmpty();
        assertThatThrownBy(() -> gateway.fetchLocation("loc-unauth", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchActiveReferralsParsesFieldsAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo("pat-jordan"))
                .withQueryParam("status", equalTo("active"))
                .willReturn(jsonOk(loadFixture("fhir/service-requests-bundle.json"))));

        List<FhirReferralSummary> referrals =
                gateway.fetchActiveReferrals("pat-jordan", FhirCallContext.epic("epic-bearer-token"));
        assertThat(referrals).hasSize(3);
        assertThat(referrals.get(1).fhirId()).isEqualTo("ref-spine-newer");
        assertThat(referrals.get(1).authoredOn()).isEqualTo(Instant.parse("2026-12-15T16:30:00Z"));
        assertThat(referrals.get(1).requesterDisplay()).isEqualTo("Dr. Hannah Lee, MD");
        assertThat(referrals.get(1).codes()).containsExactly("Neurosurgery Spine Consultation");
        assertThat(referrals.get(1).categories()).containsExactly("Referral");
        assertThat(referrals.get(1).performerDisplays()).containsExactly("Jefferson Spine (Dr. Marcus Thorne)");
        assertThat(referrals.get(1).reasonText()).isEqualTo("Cervical radiculopathy evaluation");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchActiveReferrals("pat-jordan", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchProceduresParsesDatePeriodStringFieldsIgnoresOperationOutcomeAndRoutesDemoAnd401() {
        String proceduresBundle = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "OperationOutcome",
                        "issue": [{"severity": "information", "code": "informational", "diagnostics": "partial"}]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-mbb-dt",
                        "status": "completed",
                        "code": {
                          "text": "Diagnostic L4\\u2013L5 Medial Branch Block",
                          "coding": [{"display": "Medial branch block"}]
                        },
                        "performedDateTime": "2026-11-15T15:30:00Z",
                        "performer": [
                          {"actor": {"reference": "Practitioner/prac-nair", "display": "Dr. Priya Nair, MD"}}
                        ],
                        "location": {"reference": "Location/loc-pain", "display": "Jefferson Pain Center"},
                        "bodySite": [{"text": "Lumbar spine"}]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-esi-day",
                        "status": "completed",
                        "code": {"coding": [{"display": "Lumbar Epidural Steroid Injection"}]},
                        "performedDateTime": "2026-10-15",
                        "performer": [{"actor": {"display": "Jefferson Pain Team"}}],
                        "location": {"reference": "Location/loc-pain"}
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-rfa-period",
                        "status": "completed",
                        "code": {"text": "Lumbar RFA"},
                        "performedPeriod": {"start": "2026-09-01T13:00:00Z"}
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-string-date",
                        "status": "in-progress",
                        "code": {"text": "Trigger Point Injection"},
                        "performedString": "Prior year"
                      }
                    }
                  ]
                }
                """;
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-123"))
                .willReturn(jsonOk(proceduresBundle)));

        List<FhirProcedureSummary> procedures =
                gateway.fetchProcedures("pat-123", FhirCallContext.epic("epic-bearer-token"));
        assertThat(procedures).hasSize(4);

        FhirProcedureSummary mbb = procedures.getFirst();
        assertThat(mbb.fhirId()).isEqualTo("proc-mbb-dt");
        assertThat(mbb.status()).isEqualTo("completed");
        assertThat(mbb.codeText()).isEqualTo("Diagnostic L4\u2013L5 Medial Branch Block");
        assertThat(mbb.codeLabels())
                .containsExactly("Diagnostic L4\u2013L5 Medial Branch Block", "Medial branch block");
        assertThat(mbb.performedAt()).isEqualTo(Instant.parse("2026-11-15T15:30:00Z"));
        assertThat(mbb.performerPractitionerId()).isEqualTo("prac-nair");
        assertThat(mbb.performerDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(mbb.locationId()).isEqualTo("loc-pain");
        assertThat(mbb.locationDisplay()).isEqualTo("Jefferson Pain Center");
        assertThat(mbb.bodySites()).containsExactly("Lumbar spine");

        FhirProcedureSummary esiDay = procedures.get(1);
        assertThat(esiDay.codeText()).isEqualTo("Lumbar Epidural Steroid Injection");
        assertThat(esiDay.performedAt()).isEqualTo(Instant.parse("2026-10-15T16:00:00Z"));
        assertThat(esiDay.performerPractitionerId()).isNull();
        assertThat(esiDay.performerDisplay()).isEqualTo("Jefferson Pain Team");
        assertThat(esiDay.locationId()).isEqualTo("loc-pain");
        assertThat(esiDay.locationDisplay()).isNull();

        FhirProcedureSummary rfaPeriod = procedures.get(2);
        assertThat(rfaPeriod.performedAt()).isEqualTo(Instant.parse("2026-09-01T13:00:00Z"));

        FhirProcedureSummary stringDate = procedures.get(3);
        assertThat(stringDate.status()).isEqualTo("in-progress");
        assertThat(stringDate.performedAt()).isNull();

        wireMock.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token"))
                .withQueryParam("patient", equalTo("pat-123")));

        wireMock.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .willReturn(jsonOk(proceduresBundle)));
        assertThat(gateway.fetchProcedures(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .hasSize(4);
        wireMock.verify(getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/Procedure"))
                .withHeader("Authorization", absent())
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID)));

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-123", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void followsPaginationNextLinksAcrossAllFourSearchesAndDeduplicatesEntries() {
        String procPage1 = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?patient=pat-123&page=2"}],
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-colonoscopy",
                        "status": "completed",
                        "code": {"text": "Screening Colonoscopy"}
                      }
                    }
                  ]
                }
                """.formatted(wireMock.baseUrl());
        String procPage2 = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "OperationOutcome",
                        "issue": [{"severity": "information", "code": "informational"}]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-colonoscopy",
                        "status": "completed",
                        "code": {"text": "Screening Colonoscopy"}
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-esi-p2",
                        "status": "completed",
                        "code": {"text": "Lumbar Epidural Steroid Injection"},
                        "performedDateTime": "2026-10-01T12:00:00Z"
                      }
                    }
                  ]
                }
                """;
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-123"))
                .willReturn(jsonOk(procPage1)));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(jsonOk(procPage2)));

        List<FhirProcedureSummary> procedures =
                gateway.fetchProcedures("pat-123", FhirCallContext.epic("page-bearer-tok"));
        assertThat(procedures)
                .extracting(FhirProcedureSummary::fhirId)
                .containsExactly("proc-colonoscopy", "proc-esi-p2");
        wireMock.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("page", equalTo("2"))
                .withHeader("Authorization", equalTo("Bearer page-bearer-tok")));

        // Standard absolute next links work for Appointment, PractitionerRole, and ServiceRequest too
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo("pat-123"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Appointment?patient=pat-123&page=2"}],
                          "entry": [{"resource": {"resourceType": "Appointment", "id": "appt-p1", "status": "booked"}}]
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [{"resource": {"resourceType": "Appointment", "id": "appt-p2", "status": "fulfilled"}}]
                        }
                        """)));
        assertThat(gateway.fetchAppointments(
                        "pat-123", FhirCallContext.epic("page-bearer-tok"), "appointment", LocalDate.of(2027, 1, 1)))
                .extracting(FhirAppointmentSummary::fhirId)
                .containsExactly("appt-p1", "appt-p2");

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-1"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4?_getpages=role-p2"}],
                          "entry": [{"resource": {"resourceType": "PractitionerRole", "id": "role-p1"}}]
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4"))
                .withQueryParam("_getpages", equalTo("role-p2"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [{"resource": {"resourceType": "PractitionerRole", "id": "role-p2"}}]
                        }
                        """)));
        assertThat(gateway.fetchPractitionerRoles("prac-1", FhirCallContext.epic("page-bearer-tok")))
                .extracting(FhirPractitionerRoleDetails::fhirId)
                .containsExactly("role-p1", "role-p2");

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo("pat-123"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/ServiceRequest?patient=pat-123&page=2"}],
                          "entry": [{"resource": {"resourceType": "ServiceRequest", "id": "ref-p1", "status": "active", "intent": "order"}}]
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [{"resource": {"resourceType": "ServiceRequest", "id": "ref-p2", "status": "active", "intent": "order"}}]
                        }
                        """)));
        assertThat(gateway.fetchActiveReferrals("pat-123", FhirCallContext.epic("page-bearer-tok")))
                .extracting(FhirReferralSummary::fhirId)
                .containsExactly("ref-p1", "ref-p2");
    }

    @Test
    void paginationEnforces401BlankNextUrlCycleDetectionPageCapAndHttp204FailClosed() {
        // 401 on page 2 propagates FhirUnauthorizedException
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-401"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?patient=pat-401&page=2"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-401"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-401", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        // Declared next link with blank URL fails closed instead of silently ending pagination
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure")).willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "   "}],
                          "entry": []
                        }
                        """)));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-blank-next", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("missing a URL");

        // Cyclic next link fails cleanly
        wireMock.resetAll();
        wireMock.stubFor(
                get(urlPathEqualTo("/epic/FHIR/R4/Procedure")).willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?page=loop"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-loop", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("cyclic");

        // Exceeding 20 pages fails cleanly instead of silently truncating
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-cap"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?patient=pat-cap&page=2"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        for (int page = 2; page <= 21; page++) {
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                    .withQueryParam("patient", equalTo("pat-cap"))
                    .withQueryParam("page", equalTo(String.valueOf(page)))
                    .willReturn(jsonOk("""
                            {
                              "resourceType": "Bundle",
                              "type": "searchset",
                              "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?patient=pat-cap&page=%d"}],
                              "entry": []
                            }
                            """.formatted(wireMock.baseUrl(), page + 1))));
        }
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-cap", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("20");

        // HTTP 204 on page 2 fails closed rather than silently returning partial page 1
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-204"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/Procedure?patient=pat-204&page=2"}],
                          "entry": [{
                            "resource": {
                              "resourceType": "Procedure",
                              "id": "proc-p1",
                              "status": "completed",
                              "code": {"text": "Screening Colonoscopy"}
                            }
                          }]
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-204"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(aResponse().withStatus(204)));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-204", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("empty bundle");

        // HTTP 204 on initial search fails closed too
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-204-first"))
                .willReturn(aResponse().withStatus(204)));
        assertThatThrownBy(() -> gateway.fetchProcedures("pat-204-first", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("empty bundle");
    }

    @Test
    void handlesPartialDatesExtensionOnlyStatusFirstPerformerExternalRefsAndBodySiteLabels() {
        String edgeCasesBundle = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-year-only",
                        "status": "completed",
                        "code": {"text": "Lumbar ESI"},
                        "performedDateTime": "2024",
                        "bodySite": [
                          {
                            "text": "Lumbar spine",
                            "coding": [{"system": "http://snomed.info/sct", "code": "12345", "display": "Lumbar vertebral column"}]
                          },
                          {
                            "coding": [{"system": "http://snomed.info/sct", "code": "67890", "display": "L4-L5"}]
                          },
                          {
                            "coding": [{"system": "http://snomed.info/sct", "code": "99999"}]
                          }
                        ]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-month-only",
                        "status": "completed",
                        "code": {"text": "Lumbar RFA"},
                        "performedDateTime": "2024-03"
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-period-month",
                        "status": "completed",
                        "code": {"text": "Facet Block"},
                        "performedPeriod": {"start": "2024-03"}
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-ext-status",
                        "_status": {
                          "extension": [{
                            "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
                            "valueCode": "unknown"
                          }]
                        },
                        "code": {"text": "Unknown Status Procedure"}
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-first-role-performer",
                        "status": "completed",
                        "code": {"text": "Nerve Block"},
                        "performer": [
                          {"actor": {"reference": "PractitionerRole/role-1", "display": "Dr. First, MD"}},
                          {"actor": {"reference": "Practitioner/prac-second", "display": "Dr. Second, MD"}}
                        ]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-first-display-performer",
                        "status": "completed",
                        "code": {"text": "Trigger Point Injection"},
                        "performer": [
                          {"actor": {"display": "Inline Pain Team"}},
                          {"actor": {"reference": "Practitioner/prac-second", "display": "Dr. Second, MD"}}
                        ]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-external-refs",
                        "status": "completed",
                        "code": {"text": "Outside ESI"},
                        "performer": [
                          {"actor": {"reference": "https://external.example/fhir/Practitioner/ext-1", "display": "Dr. External, MD"}}
                        ],
                        "location": {
                          "reference": "https://external.example/fhir/Location/ext-loc",
                          "display": "External Pain Center"
                        }
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Procedure",
                        "id": "proc-same-base-ref",
                        "status": "completed",
                        "code": {"text": "Local ESI"},
                        "location": {
                          "reference": "%s/epic/FHIR/R4/Location/loc-pain"
                        }
                      }
                    }
                  ]
                }
                """.formatted(wireMock.baseUrl());
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure")).willReturn(jsonOk(edgeCasesBundle)));

        List<FhirProcedureSummary> procedures = gateway.fetchProcedures("pat-edge", FhirCallContext.epic("tok"));
        assertThat(procedures).hasSize(8);

        FhirProcedureSummary yearOnly = procedures.get(0);
        assertThat(yearOnly.performedAt()).isNull();
        assertThat(yearOnly.bodySites()).containsExactly("Lumbar spine", "L4-L5");

        assertThat(procedures.get(1).performedAt()).isNull();
        assertThat(procedures.get(2).performedAt()).isNull();
        assertThat(procedures.get(3).status()).isEmpty();

        FhirProcedureSummary firstRole = procedures.get(4);
        assertThat(firstRole.performerPractitionerId()).isNull();
        assertThat(firstRole.performerDisplay()).isEqualTo("Dr. First, MD");

        FhirProcedureSummary firstDisplay = procedures.get(5);
        assertThat(firstDisplay.performerPractitionerId()).isNull();
        assertThat(firstDisplay.performerDisplay()).isEqualTo("Inline Pain Team");

        FhirProcedureSummary externalRefs = procedures.get(6);
        assertThat(externalRefs.performerPractitionerId()).isNull();
        assertThat(externalRefs.performerDisplay()).isEqualTo("Dr. External, MD");
        assertThat(externalRefs.locationId()).isNull();
        assertThat(externalRefs.locationDisplay()).isEqualTo("External Pain Center");

        FhirProcedureSummary sameBaseRef = procedures.get(7);
        assertThat(sameBaseRef.locationId()).isEqualTo("loc-pain");

        // Extension-only _status is also safe on Appointment and ServiceRequest
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk("""
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [{
                    "resource": {
                      "resourceType": "Appointment",
                      "id": "appt-ext-status",
                      "_status": {"extension": [{"url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason", "valueCode": "unknown"}]}
                    }
                  }]
                }
                """)));
        assertThat(gateway.fetchAppointments(
                        "pat-edge", FhirCallContext.epic("tok"), "appointment", LocalDate.of(2027, 1, 1)))
                .extracting(FhirAppointmentSummary::status)
                .containsExactly("");

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk("""
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [{
                    "resource": {
                      "resourceType": "ServiceRequest",
                      "id": "ref-ext-status",
                      "intent": "order",
                      "_status": {"extension": [{"url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason", "valueCode": "unknown"}]}
                    }
                  }]
                }
                """)));
        assertThat(gateway.fetchActiveReferrals("pat-edge", FhirCallContext.epic("tok")))
                .extracting(FhirReferralSummary::status)
                .containsExactly("");
    }

    @Test
    void excludesNonMatchBundleEntries() {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-elena"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "search": {"mode": "match"},
                              "resource": {
                                "resourceType": "Procedure",
                                "id": "proc-elena-match",
                                "status": "completed",
                                "subject": {"reference": "Patient/pat-elena"},
                                "code": {"text": "Lumbar Epidural Steroid Injection"}
                              }
                            },
                            {
                              "search": {"mode": "include"},
                              "resource": {
                                "resourceType": "Procedure",
                                "id": "proc-included-other",
                                "status": "completed",
                                "code": {"text": "Diagnostic L4\\u2013L5 Medial Branch Block"}
                              }
                            },
                            {
                              "search": {"mode": "outcome"},
                              "resource": {
                                "resourceType": "OperationOutcome",
                                "issue": [{"severity": "information", "code": "informational"}]
                              }
                            }
                          ]
                        }
                        """)));

        assertThat(gateway.fetchProcedures("pat-elena", FhirCallContext.epic("tok")))
                .extracting(FhirProcedureSummary::fhirId)
                .containsExactly("proc-elena-match");
    }

    @Test
    void anchorsDateOnlyProceduresInConfiguredClinicTimezone() {
        ZoneId aucklandZone = ZoneId.of("Pacific/Auckland");
        OutpatientProperties aucklandProps = new OutpatientProperties(
                aucklandZone, "1-800-JEFF-NOW", "18005333669", OutpatientProperties.Classification.defaults());
        HapiFhirOutpatientGateway aucklandGateway = new HapiFhirOutpatientGateway(clientFactory, aucklandProps);
        ClinicalDisplayFormatter aucklandFormatter =
                new ClinicalDisplayFormatter(aucklandProps, new MyChartProperties(null));
        ClinicalDisplayFormatter nyFormatter =
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(null));

        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo("pat-tz"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [{
                            "resource": {
                              "resourceType": "Procedure",
                              "id": "proc-tz",
                              "status": "completed",
                              "subject": {"reference": "Patient/pat-tz"},
                              "code": {"text": "Lumbar ESI"},
                              "performedDateTime": "2026-10-15"
                            }
                          }]
                        }
                        """)));

        Instant aucklandPerformed = aucklandGateway
                .fetchProcedures("pat-tz", FhirCallContext.epic("tok"))
                .getFirst()
                .performedAt();
        assertThat(aucklandPerformed).isNotNull();
        assertThat(aucklandFormatter.formatDate(aucklandPerformed)).isEqualTo("Oct 15, 2026");

        Instant nyPerformed = gateway.fetchProcedures("pat-tz", FhirCallContext.epic("tok"))
                .getFirst()
                .performedAt();
        assertThat(nyPerformed).isNotNull();
        assertThat(nyFormatter.formatDate(nyPerformed)).isEqualTo("Oct 15, 2026");
    }

    @Test
    void logsPhiSafeTimingForSuccessNotFoundAndUnauthorizedOutcomes() throws IOException {
        Logger logger = (Logger) LoggerFactory.getLogger(HapiFhirOutpatientGateway.class);
        @Nullable Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);

        try {
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                    .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-missing-secret"))
                    .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-unauth-secret"))
                    .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                    .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                    .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));

            FhirCallContext ctx = FhirCallContext.epic("super-secret-bearer");
            gateway.fetchAppointments("pat-secret-id", ctx, "appointment", LocalDate.of(2027, 1, 1));
            gateway.fetchProcedures("pat-secret-id", ctx);
            gateway.fetchMedicationRequests("pat-secret-id", ctx);
            assertThat(gateway.fetchPractitioner("prac-missing-secret", ctx)).isEmpty();
            assertThatThrownBy(() -> gateway.fetchLocation("loc-unauth-secret", ctx))
                    .isInstanceOf(FhirUnauthorizedException.class);

            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(messages)
                    .anyMatch(m -> m.contains("FHIR Appointment search completed:")
                            && m.contains("source=EPIC")
                            && m.contains("status=200")
                            && m.contains("durationMs="))
                    .anyMatch(m -> m.contains("FHIR Procedure search completed:")
                            && m.contains("source=EPIC")
                            && m.contains("status=200")
                            && m.contains("durationMs="))
                    .anyMatch(m -> m.contains("FHIR MedicationRequest search completed:")
                            && m.contains("source=EPIC")
                            && m.contains("status=200")
                            && m.contains("durationMs="))
                    .anyMatch(m -> m.contains("FHIR Practitioner read completed:")
                            && m.contains("status=404")
                            && m.contains("durationMs="))
                    .anyMatch(m -> m.contains("FHIR Location read failed:")
                            && m.contains("status=401")
                            && m.contains("durationMs="))
                    .noneMatch(m -> m.contains("super-secret-bearer")
                            || m.contains("pat-secret-id")
                            || m.contains("prac-missing-secret")
                            || m.contains("loc-unauth-secret")
                            || m.contains("Thorne"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
        }
    }

    @Test
    void fetchMedicationRequestsMapsFieldsContainedMedicationPartialDatesAndRoutesDemoAnd401() {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-meds"))
                .withQueryParam("status", equalTo("active"))
                .withQueryParam("category", equalTo("community,discharge"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "search": {"mode": "match"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-concept-full",
                                "status": "active",
                                "intent": "plan",
                                "category": [
                                  {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/medicationrequest-category", "code": "Community"}]}
                                ],
                                "medicationCodeableConcept": {
                                  "text": "Gabapentin 300 mg oral capsule",
                                  "coding": [{"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "310431", "display": "gabapentin 300 MG Oral Capsule"}]
                                },
                                "authoredOn": "2026-12-10T15:30:00Z",
                                "requester": {"reference": "Practitioner/prac-nair", "display": "Dr. Priya Nair, MD"},
                                "dosageInstruction": [
                                  {"text": "300 mg PO TID", "patientInstruction": "Take 1 capsule three times daily for nerve pain."}
                                ]
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-coding-display-only",
                                "status": "active",
                                "intent": "order",
                                "category": [
                                  {"coding": [{"code": "discharge"}]}
                                ],
                                "medicationCodeableConcept": {
                                  "coding": [{"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "200031", "display": "Meloxicam 15 mg oral tablet"}]
                                },
                                "authoredOn": "2026-11-20",
                                "dosageInstruction": [
                                  {"text": "Take 1 tablet daily with food."}
                                ],
                                "requester": {
                                  "_display": {
                                    "extension": [{
                                      "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
                                      "valueCode": "unknown"
                                    }]
                                  }
                                }
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-raw-code-only",
                                "status": "active",
                                "medicationCodeableConcept": {
                                  "coding": [{"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "310431"}]
                                },
                                "authoredOn": "2024-03"
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-contained-no-ref-display",
                                "status": "active",
                                "intent": "order",
                                "contained": [
                                  {
                                    "resourceType": "Medication",
                                    "id": "med1",
                                    "code": {
                                      "text": "Cyclobenzaprine 5 mg oral tablet",
                                      "coding": [{"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "966529", "display": "Cyclobenzaprine 5 mg"}]
                                    }
                                  }
                                ],
                                "medicationReference": {"reference": "#med1"},
                                "authoredOn": "2025"
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-contained-with-ref-display",
                                "status": "active",
                                "intent": "order",
                                "contained": [
                                  {
                                    "resourceType": "Medication",
                                    "id": "med2",
                                    "code": {
                                      "coding": [{"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "836358", "display": "Pregabalin 75 mg"}]
                                    }
                                  }
                                ],
                                "medicationReference": {"reference": "#med2", "display": "Lyrica 75 mg capsule"}
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-external-ref",
                                "status": "active",
                                "intent": "order",
                                "medicationReference": {
                                  "reference": "Medication/ext-med-123",
                                  "display": "Lidocaine 5% patch"
                                }
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-ext-primitives",
                                "_status": {
                                  "extension": [{
                                    "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
                                    "valueCode": "unknown"
                                  }]
                                },
                                "_intent": {
                                  "extension": [{
                                    "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
                                    "valueCode": "unknown"
                                  }]
                                },
                                "medicationCodeableConcept": {"text": "Baclofen 10 mg oral tablet"}
                              }
                            },
                            {
                              "search": {"mode": "include"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-include-skip",
                                "status": "active",
                                "medicationCodeableConcept": {"text": "Included noise"}
                              }
                            },
                            {
                              "search": {"mode": "outcome"},
                              "resource": {
                                "resourceType": "OperationOutcome",
                                "issue": [{"severity": "information", "code": "informational"}]
                              }
                            }
                          ]
                        }
                        """)));

        List<FhirMedicationRequestSummary> meds =
                gateway.fetchMedicationRequests("pat-meds", FhirCallContext.epic("med-bearer-tok"));

        assertThat(meds).hasSize(7);
        wireMock.verify(
                1,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                        .withHeader("Authorization", equalTo("Bearer med-bearer-tok"))
                        .withQueryParam("patient", equalTo("pat-meds"))
                        .withQueryParam("status", equalTo("active"))
                        .withQueryParam("category", equalTo("community,discharge")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Medication/ext-med-123")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Medication/med1")));
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Medication/med2")));

        FhirMedicationRequestSummary full = meds.get(0);
        assertThat(full.fhirId()).isEqualTo("med-concept-full");
        assertThat(full.status()).isEqualTo("active");
        assertThat(full.intent()).isEqualTo("plan");
        assertThat(full.categories()).containsExactly("community");
        assertThat(full.medicationDisplay()).isEqualTo("Gabapentin 300 mg oral capsule");
        assertThat(full.medicationLabels())
                .containsExactly("Gabapentin 300 mg oral capsule", "gabapentin 300 MG Oral Capsule", "310431");
        assertThat(full.dosageInstruction()).isEqualTo("Take 1 capsule three times daily for nerve pain.");
        assertThat(full.authoredOn()).isEqualTo(Instant.parse("2026-12-10T15:30:00Z"));
        assertThat(full.requesterDisplay()).isEqualTo("Dr. Priya Nair, MD");

        FhirMedicationRequestSummary codingOnly = meds.get(1);
        assertThat(codingOnly.categories()).containsExactly("discharge");
        assertThat(codingOnly.medicationDisplay()).isEqualTo("Meloxicam 15 mg oral tablet");
        assertThat(codingOnly.dosageInstruction()).isEqualTo("Take 1 tablet daily with food.");
        assertThat(codingOnly.requesterDisplay()).isNull();
        ClinicalDisplayFormatter nyFormatter =
                new ClinicalDisplayFormatter(OutpatientProperties.defaults(), new MyChartProperties(null));
        assertThat(codingOnly.authoredOn()).isNotNull();
        assertThat(nyFormatter.formatDate(codingOnly.authoredOn())).isEqualTo("Nov 20, 2026");

        FhirMedicationRequestSummary rawCode = meds.get(2);
        assertThat(rawCode.medicationDisplay()).isNull();
        assertThat(rawCode.medicationLabels()).containsExactly("310431");
        assertThat(rawCode.authoredOn()).isNull();

        FhirMedicationRequestSummary containedNoDisplay = meds.get(3);
        assertThat(containedNoDisplay.medicationDisplay()).isEqualTo("Cyclobenzaprine 5 mg oral tablet");
        assertThat(containedNoDisplay.medicationLabels())
                .containsExactly("Cyclobenzaprine 5 mg oral tablet", "Cyclobenzaprine 5 mg", "966529");
        assertThat(containedNoDisplay.authoredOn()).isNull();

        FhirMedicationRequestSummary containedWithDisplay = meds.get(4);
        assertThat(containedWithDisplay.medicationDisplay()).isEqualTo("Lyrica 75 mg capsule");
        assertThat(containedWithDisplay.medicationLabels())
                .containsExactly("Lyrica 75 mg capsule", "Pregabalin 75 mg", "836358");

        FhirMedicationRequestSummary externalRef = meds.get(5);
        assertThat(externalRef.medicationDisplay()).isEqualTo("Lidocaine 5% patch");
        assertThat(externalRef.medicationLabels()).containsExactly("Lidocaine 5% patch");

        FhirMedicationRequestSummary extPrimitives = meds.get(6);
        assertThat(extPrimitives.status()).isEmpty();
        assertThat(extPrimitives.intent()).isNull();

        // Demo routing omits Authorization header and hits demo base URL
        wireMock.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .withQueryParam("status", equalTo("active"))
                .withQueryParam("category", equalTo("community,discharge"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        assertThat(gateway.fetchMedicationRequests(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isEmpty();
        wireMock.verify(
                1,
                getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/MedicationRequest"))
                        .withHeader("Authorization", absent()));

        // Date-only authoredOn anchors in configured clinic timezone
        ZoneId aucklandZone = ZoneId.of("Pacific/Auckland");
        OutpatientProperties aucklandProps = new OutpatientProperties(
                aucklandZone, "1-800-JEFF-NOW", "18005333669", OutpatientProperties.Classification.defaults());
        HapiFhirOutpatientGateway aucklandGateway = new HapiFhirOutpatientGateway(clientFactory, aucklandProps);
        ClinicalDisplayFormatter aucklandFormatter =
                new ClinicalDisplayFormatter(aucklandProps, new MyChartProperties(null));
        Instant aucklandAuthored = aucklandGateway
                .fetchMedicationRequests("pat-meds", FhirCallContext.epic("med-bearer-tok"))
                .get(1)
                .authoredOn();
        assertThat(aucklandAuthored).isNotNull();
        assertThat(aucklandFormatter.formatDate(aucklandAuthored)).isEqualTo("Nov 20, 2026");

        // HTTP 401 maps to FhirUnauthorizedException
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-401"))
                .willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-401", FhirCallContext.epic("expired-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchMedicationRequestsHandlesDoNotPerformTextOnlyCategoriesAndNumericDisplays() {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-safety"))
                .withQueryParam("status", equalTo("active"))
                .withQueryParam("category", equalTo("community,discharge"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-do-not-perform-true",
                                "status": "active",
                                "intent": "order",
                                "doNotPerform": true,
                                "category": [{"coding": [{"code": "community"}]}],
                                "medicationCodeableConcept": {"text": "Ibuprofen 400 mg oral tablet"}
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-do-not-perform-false",
                                "status": "active",
                                "intent": "order",
                                "doNotPerform": false,
                                "category": [{"text": "Inpatient"}],
                                "medicationCodeableConcept": {
                                  "text": "310431",
                                  "coding": [
                                    {"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "310431", "display": "00071-0805-24"},
                                    {"system": "http://www.nlm.nih.gov/research/umls/rxnorm", "code": "310431", "display": "Gabapentin 300 mg oral capsule"}
                                  ]
                                }
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-do-not-perform-ext",
                                "status": "active",
                                "intent": "order",
                                "_doNotPerform": {
                                  "extension": [{
                                    "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
                                    "valueCode": "unknown"
                                  }]
                                },
                                "category": [{"coding": [{"display": "Outpatient"}]}],
                                "contained": [
                                  {
                                    "resourceType": "Medication",
                                    "id": "med-num",
                                    "code": {
                                      "text": "966529",
                                      "coding": [{"code": "966529", "display": "Cyclobenzaprine 5 mg oral tablet"}]
                                    }
                                  }
                                ],
                                "medicationReference": {"reference": "#med-num", "display": "966529"}
                              }
                            },
                            {
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-numeric-only-no-display",
                                "status": "active",
                                "intent": "order",
                                "medicationCodeableConcept": {
                                  "text": "00071-0805-24",
                                  "coding": [{"code": "310431", "display": "310431"}]
                                }
                              }
                            }
                          ]
                        }
                        """)));

        List<FhirMedicationRequestSummary> meds =
                gateway.fetchMedicationRequests("pat-med-safety", FhirCallContext.epic("tok"));
        assertThat(meds).hasSize(4);

        FhirMedicationRequestSummary negated = meds.get(0);
        assertThat(negated.doNotPerform()).isTrue();
        assertThat(negated.categories()).containsExactly("community");

        FhirMedicationRequestSummary textCategoryAndNumericConcept = meds.get(1);
        assertThat(textCategoryAndNumericConcept.doNotPerform()).isFalse();
        assertThat(textCategoryAndNumericConcept.categories()).containsExactly("inpatient");
        assertThat(textCategoryAndNumericConcept.medicationDisplay()).isEqualTo("Gabapentin 300 mg oral capsule");
        assertThat(textCategoryAndNumericConcept.medicationLabels())
                .contains("310431", "00071-0805-24", "Gabapentin 300 mg oral capsule");

        FhirMedicationRequestSummary extDoNotPerformAndNumericRef = meds.get(2);
        assertThat(extDoNotPerformAndNumericRef.doNotPerform()).isFalse();
        assertThat(extDoNotPerformAndNumericRef.categories()).containsExactly("outpatient");
        assertThat(extDoNotPerformAndNumericRef.medicationDisplay()).isEqualTo("Cyclobenzaprine 5 mg oral tablet");
        assertThat(extDoNotPerformAndNumericRef.medicationLabels())
                .contains("966529", "Cyclobenzaprine 5 mg oral tablet");

        FhirMedicationRequestSummary numericOnly = meds.get(3);
        assertThat(numericOnly.categories()).isEmpty();
        assertThat(numericOnly.medicationDisplay()).isNull();
        assertThat(numericOnly.medicationLabels()).containsExactly("00071-0805-24", "310431");
    }

    @Test
    void fetchMedicationRequestsPaginatesDeduplicatesAndFailsClosed() {
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-pages"))
                .withQueryParam("status", equalTo("active"))
                .withQueryParam("category", equalTo("community,discharge"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/MedicationRequest?patient=pat-med-pages&page=2"}],
                          "entry": [
                            {
                              "search": {"mode": "match"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-p1",
                                "status": "active",
                                "medicationCodeableConcept": {"text": "Gabapentin 300 mg"}
                              }
                            },
                            {
                              "search": {"mode": "include"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-included",
                                "status": "active",
                                "medicationCodeableConcept": {"text": "Included noise"}
                              }
                            }
                          ]
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-pages"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "search": {"mode": "match"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-p1",
                                "status": "active",
                                "medicationCodeableConcept": {"text": "Gabapentin 300 mg"}
                              }
                            },
                            {
                              "search": {"mode": "match"},
                              "resource": {
                                "resourceType": "MedicationRequest",
                                "id": "med-p2",
                                "status": "active",
                                "medicationCodeableConcept": {"text": "Meloxicam 15 mg"}
                              }
                            }
                          ]
                        }
                        """)));

        assertThat(gateway.fetchMedicationRequests("pat-med-pages", FhirCallContext.epic("page-tok")))
                .extracting(FhirMedicationRequestSummary::fhirId)
                .containsExactly("med-p1", "med-p2");

        // Page 2 HTTP 401 propagates FhirUnauthorizedException
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-p2-401"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/MedicationRequest?patient=pat-med-p2-401&page=2"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-p2-401"))
                .withQueryParam("page", equalTo("2"))
                .willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-p2-401", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        // Blank next.url fails closed
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest")).willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "   "}],
                          "entry": []
                        }
                        """)));
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-blank", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("missing a URL");

        // Cyclic next link fails closed
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/MedicationRequest?page=loop"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-loop", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("cyclic");

        // Exceeding 20 pages fails closed
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-cap"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/MedicationRequest?patient=pat-med-cap&page=2"}],
                          "entry": []
                        }
                        """.formatted(wireMock.baseUrl()))));
        for (int page = 2; page <= 21; page++) {
            wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                    .withQueryParam("patient", equalTo("pat-med-cap"))
                    .withQueryParam("page", equalTo(String.valueOf(page)))
                    .willReturn(jsonOk("""
                            {
                              "resourceType": "Bundle",
                              "type": "searchset",
                              "link": [{"relation": "next", "url": "%s/epic/FHIR/R4/MedicationRequest?patient=pat-med-cap&page=%d"}],
                              "entry": []
                            }
                            """.formatted(wireMock.baseUrl(), page + 1))));
        }
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-cap", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("20");

        // HTTP 204 fails closed
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-med-204"))
                .willReturn(aResponse().withStatus(204)));
        assertThatThrownBy(() -> gateway.fetchMedicationRequests("pat-med-204", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessageContaining("empty bundle");
    }

    private static String loadFixture(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
