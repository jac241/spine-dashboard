package edu.jefferson.spine.fhir;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.context.FhirContext;
import com.github.tomakehurst.wiremock.WireMockServer;
import edu.jefferson.spine.config.DemoProperties;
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
 * WireMock contract tests for {@link HapiFhirPatientGateway} covering both live Epic bearer-token
 * calls and tokenless demo HAPI calls.
 */
class HapiFhirPatientGatewayTest {

    private WireMockServer wireMock;
    private FhirContext fhirContext;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        fhirContext = new FhirConfig()
                .fhirContextR4(new FhirProperties(
                        wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5)));
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void fetchesPatientWithBearerTokenFromEpicAndWithoutAuthorizationFromDemo() throws IOException {
        String body = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(
                get(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3")).willReturn(jsonOk(body)));
        wireMock.stubFor(
                get(urlEqualTo("/demo/FHIR/R4/Patient/mock-elena-vance")).willReturn(jsonOk(body)));

        FhirProperties fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4",
                DemoPersonaFixtures.MOCK_MRN_SYSTEM,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5));
        DemoProperties demoProperties =
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(2));
        HapiFhirPatientGateway gateway = new HapiFhirPatientGateway(
                new FhirClientFactory(fhirContext, fhirProperties, demoProperties), fhirProperties);

        FhirPatientProfile epicProfile =
                gateway.fetchPatient("e0w0LEDCYOpLIy6rL5G5kQ3", FhirCallContext.epic("epic-access-token"));
        assertThat(epicProfile.fhirId()).isEqualTo("e0w0LEDCYOpLIy6rL5G5kQ3");
        assertThat(epicProfile.mrnSystem()).isEqualTo(DemoPersonaFixtures.MOCK_MRN_SYSTEM);
        assertThat(epicProfile.mrnValue()).isEqualTo("MRN987654");
        assertThat(epicProfile.displayName()).isEqualTo("Elena Vance");
        wireMock.verify(getRequestedFor(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .withHeader("Authorization", equalTo("Bearer epic-access-token")));

        FhirPatientProfile demoProfile =
                gateway.fetchPatient(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo());
        assertThat(demoProfile.fhirId()).isEqualTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID);
        assertThat(demoProfile.mrnValue()).isEqualTo("MRN987654");
        wireMock.verify(getRequestedFor(urlEqualTo("/demo/FHIR/R4/Patient/mock-elena-vance"))
                .withHeader("Authorization", absent()));
    }

    @Test
    void fallsBackToFirstMrIdentifierWhenPreferredSystemDiffers() throws IOException {
        String body = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(
                get(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3")).willReturn(jsonOk(body)));

        FhirProperties fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4",
                "urn:oid:different-system",
                Duration.ofSeconds(5),
                Duration.ofSeconds(5));
        HapiFhirPatientGateway gateway = new HapiFhirPatientGateway(
                new FhirClientFactory(
                        fhirContext,
                        fhirProperties,
                        new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(2))),
                fhirProperties);

        FhirPatientProfile profile =
                gateway.fetchPatient("e0w0LEDCYOpLIy6rL5G5kQ3", FhirCallContext.epic("epic-access-token"));

        assertThat(profile.mrnValue()).isEqualTo("MRN987654");
    }

    @Test
    void handlesMissingMrnIdentifierGracefully() throws IOException {
        String body = new ClassPathResource("fhir/patient-without-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(
                get(urlEqualTo("/epic/FHIR/R4/Patient/eSandboxNoMrn001")).willReturn(jsonOk(body)));

        FhirProperties fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5));
        HapiFhirPatientGateway gateway = new HapiFhirPatientGateway(
                new FhirClientFactory(
                        fhirContext,
                        fhirProperties,
                        new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(2))),
                fhirProperties);

        FhirPatientProfile profile =
                gateway.fetchPatient("eSandboxNoMrn001", FhirCallContext.epic("epic-access-token"));

        assertThat(profile.mrnSystem()).isNull();
        assertThat(profile.mrnValue()).isNull();
        assertThat(profile.displayName()).isEqualTo("Camila Lopez");
    }

    @Test
    void throwsFhirUnauthorizedExceptionOn401() {
        wireMock.stubFor(get(urlEqualTo("/epic/FHIR/R4/Patient/expired-patient"))
                .willReturn(aResponse().withStatus(401).withHeader("Content-Type", "application/fhir+json")));

        FhirProperties fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(5));
        HapiFhirPatientGateway gateway = new HapiFhirPatientGateway(
                new FhirClientFactory(
                        fhirContext,
                        fhirProperties,
                        new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(2))),
                fhirProperties);

        assertThatThrownBy(() -> gateway.fetchPatient("expired-patient", FhirCallContext.epic("expired-token")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
