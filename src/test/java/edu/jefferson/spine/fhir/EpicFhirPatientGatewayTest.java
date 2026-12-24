package edu.jefferson.spine.fhir;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import com.github.tomakehurst.wiremock.WireMockServer;
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * WireMock contract tests for {@link EpicFhirPatientGateway}.
 */
class EpicFhirPatientGatewayTest {

    private WireMockServer wireMock;
    private FhirContext fhirContext;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        fhirContext = new FhirConfig()
                .fhirContextR4(new FhirProperties(
                        wireMock.baseUrl() + "/api/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5)));
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void fetchesPatientWithBearerTokenAndExtractsMrnAndName() throws IOException {
        String body = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(body)));

        EpicFhirPatientGateway gateway = new EpicFhirPatientGateway(
                fhirContext,
                new FhirProperties(
                        wireMock.baseUrl() + "/api/FHIR/R4",
                        "urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14",
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5)));

        FhirPatientProfile profile = gateway.fetchPatient("e0w0LEDCYOpLIy6rL5G5kQ3", "epic-access-token");

        assertThat(profile.fhirId()).isEqualTo("e0w0LEDCYOpLIy6rL5G5kQ3");
        assertThat(profile.mrnSystem()).isEqualTo("urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14");
        assertThat(profile.mrnValue()).isEqualTo("MRN987654");
        assertThat(profile.displayName()).isEqualTo("Elena Vance");
        wireMock.verify(getRequestedFor(urlEqualTo("/api/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .withHeader("Authorization", equalTo("Bearer epic-access-token")));
    }

    @Test
    void fallsBackToFirstMrIdentifierWhenPreferredSystemDiffers() throws IOException {
        String body = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(body)));

        EpicFhirPatientGateway gateway = new EpicFhirPatientGateway(
                fhirContext,
                new FhirProperties(
                        wireMock.baseUrl() + "/api/FHIR/R4",
                        "urn:oid:different-system",
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5)));

        FhirPatientProfile profile = gateway.fetchPatient("e0w0LEDCYOpLIy6rL5G5kQ3", "epic-access-token");

        assertThat(profile.mrnValue()).isEqualTo("MRN987654");
    }

    @Test
    void handlesMissingMrnIdentifierGracefully() throws IOException {
        String body = new ClassPathResource("fhir/patient-without-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/eSandboxNoMrn001"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(body)));

        EpicFhirPatientGateway gateway = new EpicFhirPatientGateway(
                fhirContext,
                new FhirProperties(
                        wireMock.baseUrl() + "/api/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5)));

        FhirPatientProfile profile = gateway.fetchPatient("eSandboxNoMrn001", "epic-access-token");

        assertThat(profile.mrnSystem()).isNull();
        assertThat(profile.mrnValue()).isNull();
        assertThat(profile.displayName()).isEqualTo("Camila Lopez");
    }

    @Test
    void throwsFhirUnauthorizedExceptionOn401() {
        wireMock.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/expired-patient"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        EpicFhirPatientGateway gateway = new EpicFhirPatientGateway(
                fhirContext,
                new FhirProperties(
                        wireMock.baseUrl() + "/api/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5)));

        assertThatThrownBy(() -> gateway.fetchPatient("expired-patient", "expired-token"))
                .isInstanceOf(FhirUnauthorizedException.class);
    }
}
