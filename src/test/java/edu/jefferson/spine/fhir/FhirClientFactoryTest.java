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
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Unit tests for {@link FhirClientFactory} verifying dual-URL routing, zero {@code Authorization}
 * header on demo calls, timeout isolation, and disabled-mode rejection.
 */
class FhirClientFactoryTest {

    private WireMockServer wireMock;
    private FhirContext fhirContext;
    private FhirProperties fhirProperties;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(5), Duration.ofSeconds(7));
        fhirContext = new FhirConfig().fhirContextR4(fhirProperties);
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void routesEpicWithBearerTokenAndDemoWithoutAuthorizationHeader() throws IOException {
        String patientJson =
                new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        wireMock.stubFor(
                get(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3")).willReturn(jsonOk(patientJson)));
        wireMock.stubFor(
                get(urlEqualTo("/demo/FHIR/R4/Patient/mock-elena-vance")).willReturn(jsonOk(patientJson)));

        FhirClientFactory factory = new FhirClientFactory(
                fhirContext,
                fhirProperties,
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", true, Duration.ofSeconds(2)));

        Patient epicPatient = factory.newClient(FhirCallContext.epic("secret-epic-token"))
                .read()
                .resource(Patient.class)
                .withId("e0w0LEDCYOpLIy6rL5G5kQ3")
                .execute();
        Patient demoPatient = factory.newClient(FhirCallContext.demo())
                .read()
                .resource(Patient.class)
                .withId("mock-elena-vance")
                .execute();

        assertThat(epicPatient.getNameFirstRep().getText()).isEqualTo("Elena Vance");
        assertThat(demoPatient.getNameFirstRep().getText()).isEqualTo("Elena Vance");

        wireMock.verify(getRequestedFor(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .withHeader("Authorization", equalTo("Bearer secret-epic-token")));
        wireMock.verify(getRequestedFor(urlEqualTo("/demo/FHIR/R4/Patient/mock-elena-vance"))
                .withHeader("Authorization", absent()));

        // Shared FhirContext timeouts remain untouched after creating the seed factory
        assertThat(fhirContext.getRestfulClientFactory().getConnectTimeout()).isEqualTo(5_000);
        assertThat(fhirContext.getRestfulClientFactory().getSocketTimeout()).isEqualTo(7_000);
    }

    @Test
    void rejectsDemoClientsWhenDemoModeDisabled() {
        FhirClientFactory factory = new FhirClientFactory(
                fhirContext,
                fhirProperties,
                new DemoProperties(false, wireMock.baseUrl() + "/demo/FHIR/R4", true, Duration.ofSeconds(2)));

        assertThatThrownBy(() -> factory.newClient(FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
        assertThatThrownBy(factory::newDemoSeedClient)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
