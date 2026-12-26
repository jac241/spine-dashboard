package edu.jefferson.spine.fhir;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

/**
 * WireMock contract tests covering all five operations of {@link EpicFhirOutpatientGateway}.
 */
class EpicFhirOutpatientGatewayTest {

    private WireMockServer wireMock;
    private FhirContext fhirContext;
    private FhirProperties properties;
    private EpicFhirOutpatientGateway gateway;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        properties = new FhirProperties(
                wireMock.baseUrl() + "/api/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5));
        fhirContext = new FhirConfig().fhirContextR4(properties);
        gateway = new EpicFhirOutpatientGateway(fhirContext, properties);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void fetchAppointmentsQueriesCategoryStatusDateAndIgnoresOperationOutcome() throws IOException {
        String body = loadFixture("fhir/appointments-clinic-bundle.json");
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("date", equalTo("ge2027-01-01"))
                .willReturn(jsonOk(body)));

        List<FhirAppointmentSummary> results =
                gateway.fetchAppointments("pat-123", "epic-bearer-token", "appointment", LocalDate.of(2027, 1, 1));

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

        wireMock.verify(getRequestedFor(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token"))
                .withQueryParam("patient", equalTo("pat-123"))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("status", equalTo("booked,arrived,checked-in"))
                .withQueryParam("date", equalTo("ge2027-01-01")));
    }

    @Test
    void fetchAppointmentsSupportsSurgeryCategoryAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-surgery-bundle.json"))));

        List<FhirAppointmentSummary> surgeries =
                gateway.fetchAppointments("pat-123", "epic-bearer-token", "surgery", LocalDate.of(2027, 1, 1));
        assertThat(surgeries)
                .extracting(FhirAppointmentSummary::fhirId)
                .containsExactly("surg-spine-1", "surg-cataract-1");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        assertThatThrownBy(() ->
                        gateway.fetchAppointments("pat-123", "expired-token", "appointment", LocalDate.of(2027, 1, 1)))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchPractitionerExtractsNameAndQualificationsAndMaps404And401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));

        Optional<FhirPractitionerDetails> details = gateway.fetchPractitioner("prac-thorne", "epic-bearer-token");
        assertThat(details).isPresent();
        assertThat(details.get().fhirId()).isEqualTo("prac-thorne");
        assertThat(details.get().displayName()).isEqualTo("Dr. Marcus Thorne, MD");
        assertThat(details.get().qualifications()).contains("MD");
        wireMock.verify(getRequestedFor(urlPathEqualTo("/api/FHIR/R4/Practitioner/prac-thorne"))
                .withHeader("Authorization", equalTo("Bearer epic-bearer-token")));

        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/missing-prac"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
        assertThat(gateway.fetchPractitioner("missing-prac", "epic-bearer-token"))
                .isEmpty();

        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/unauth-prac"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchPractitioner("unauth-prac", "expired-token"))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchPractitionerRolesIgnoresOperationOutcomeAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));

        List<FhirPractitionerRoleDetails> roles = gateway.fetchPractitionerRoles("prac-thorne", "epic-bearer-token");
        assertThat(roles).hasSize(1);
        assertThat(roles.getFirst().fhirId()).isEqualTo("role-thorne-spine");
        assertThat(roles.getFirst().practitionerId()).isEqualTo("prac-thorne");
        assertThat(roles.getFirst().roles()).containsExactly("Attending Surgeon");
        assertThat(roles.getFirst().specialties()).containsExactly("Neurosurgery", "Orthopedic Spine");
        assertThat(roles.getFirst().locationIds()).containsExactly("loc-jefferson-spine");
        assertThat(roles.getFirst().locationDisplays()).containsExactly("Jefferson Spine Clinic");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/PractitionerRole"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchPractitionerRoles("prac-thorne", "expired-token"))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchLocationParsesPhysicalAndVirtualLocationsAndMaps404And401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-missing"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-unauth"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        Optional<FhirLocationDetails> physical = gateway.fetchLocation("loc-jefferson-spine", "epic-bearer-token");
        assertThat(physical).isPresent();
        assertThat(physical.get().name()).isEqualTo("Jefferson Spine Clinic");
        assertThat(physical.get().streetAddress()).isEqualTo("111 S. 11th St, Suite 400");
        assertThat(physical.get().formattedAddress()).isEqualTo("111 S. 11th St, Suite 400, Philadelphia, PA 19107");
        assertThat(physical.get().phone()).isEqualTo("215-955-7000");
        assertThat(physical.get().virtualLocation()).isFalse();

        Optional<FhirLocationDetails> virtual = gateway.fetchLocation("loc-virtual-spine", "epic-bearer-token");
        assertThat(virtual).isPresent();
        assertThat(virtual.get().streetAddress()).isNull();
        assertThat(virtual.get().virtualLocation()).isTrue();
        assertThat(virtual.get().phone()).isEqualTo("1-800-533-3669");

        assertThat(gateway.fetchLocation("loc-missing", "epic-bearer-token")).isEmpty();
        assertThatThrownBy(() -> gateway.fetchLocation("loc-unauth", "expired-token"))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fetchActiveReferralsParsesFieldsAndPropagates401() throws IOException {
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo("pat-jordan"))
                .withQueryParam("status", equalTo("active"))
                .willReturn(jsonOk(loadFixture("fhir/service-requests-bundle.json"))));

        List<FhirReferralSummary> referrals = gateway.fetchActiveReferrals("pat-jordan", "epic-bearer-token");
        assertThat(referrals).hasSize(3);
        assertThat(referrals.get(1).fhirId()).isEqualTo("ref-spine-newer");
        assertThat(referrals.get(1).authoredOn()).isEqualTo(Instant.parse("2026-12-15T16:30:00Z"));
        assertThat(referrals.get(1).requesterDisplay()).isEqualTo("Dr. Hannah Lee, MD");
        assertThat(referrals.get(1).codes()).containsExactly("Neurosurgery Spine Consultation");
        assertThat(referrals.get(1).categories()).containsExactly("Referral");
        assertThat(referrals.get(1).performerDisplays()).containsExactly("Jefferson Spine (Dr. Marcus Thorne)");
        assertThat(referrals.get(1).reasonText()).isEqualTo("Cervical radiculopathy evaluation");

        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/ServiceRequest"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));
        assertThatThrownBy(() -> gateway.fetchActiveReferrals("pat-jordan", "expired-token"))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void logsPhiSafeTimingForSuccessNotFoundAndUnauthorizedOutcomes() throws IOException {
        Logger logger = (Logger) LoggerFactory.getLogger(EpicFhirOutpatientGateway.class);
        @Nullable Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);

        try {
            wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                    .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
            wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/prac-missing-secret"))
                    .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/fhir+json")));
            wireMock.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-unauth-secret"))
                    .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

            gateway.fetchAppointments("pat-secret-id", "super-secret-bearer", "appointment", LocalDate.of(2027, 1, 1));
            assertThat(gateway.fetchPractitioner("prac-missing-secret", "super-secret-bearer"))
                    .isEmpty();
            assertThatThrownBy(() -> gateway.fetchLocation("loc-unauth-secret", "super-secret-bearer"))
                    .isInstanceOf(FhirUnauthorizedException.class);

            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(messages)
                    .anyMatch(m -> m.contains("FHIR Appointment search completed:")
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
