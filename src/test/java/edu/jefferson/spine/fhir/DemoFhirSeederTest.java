package edu.jefferson.spine.fhir;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import com.github.tomakehurst.wiremock.WireMockServer;
import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.FhirConfig;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for lazy {@link DemoFhirSeeder} caching, failure degradation, {@code markUnseeded()}
 * recovery, and {@code autoSeed=false} bypass.
 */
class DemoFhirSeederTest {

    private static final String TRANSACTION_RESPONSE =
            "{\"resourceType\":\"Bundle\",\"type\":\"transaction-response\",\"entry\":[]}";

    private WireMockServer wireMock;
    private FhirContext fhirContext;
    private FhirProperties fhirProperties;
    private DemoFhirSeedBundleBuilder bundleBuilder;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();
        fhirProperties = new FhirProperties(
                wireMock.baseUrl() + "/epic/FHIR/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(2));
        fhirContext = new FhirConfig().fhirContextR4(fhirProperties);
        bundleBuilder = new DemoFhirSeedBundleBuilder(
                Clock.fixed(Instant.parse("2027-01-01T14:00:00Z"), ZoneOffset.UTC), OutpatientProperties.defaults());
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void seedsLazilyOnceWithoutAuthorizationHeaderAndReSeedsAfterMarkUnseeded() {
        wireMock.stubFor(post(urlEqualTo("/demo/FHIR/R4"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(TRANSACTION_RESPONSE)));

        DemoProperties demoProperties =
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", true, Duration.ofSeconds(2));
        DemoFhirSeeder seeder = new DemoFhirSeeder(
                demoProperties, new FhirClientFactory(fhirContext, fhirProperties, demoProperties), bundleBuilder);

        assertThat(seeder.isSeeded()).isFalse();
        assertThat(seeder.ensureSeeded()).isTrue();
        assertThat(seeder.isSeeded()).isTrue();
        assertThat(seeder.ensureSeeded()).isTrue();

        wireMock.verify(1, postRequestedFor(urlEqualTo("/demo/FHIR/R4")).withHeader("Authorization", absent()));

        seeder.markUnseeded();
        assertThat(seeder.isSeeded()).isFalse();
        assertThat(seeder.ensureSeeded()).isTrue();

        wireMock.verify(2, postRequestedFor(urlEqualTo("/demo/FHIR/R4")).withHeader("Authorization", absent()));
    }

    @Test
    void returnsFalseWhenDemoServerUnavailableAndBypassesWhenAutoSeedFalse() {
        wireMock.stubFor(
                post(urlEqualTo("/demo/FHIR/R4")).willReturn(aResponse().withStatus(503)));

        DemoProperties enabled =
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", true, Duration.ofSeconds(1));
        DemoFhirSeeder failingSeeder =
                new DemoFhirSeeder(enabled, new FhirClientFactory(fhirContext, fhirProperties, enabled), bundleBuilder);

        assertThat(failingSeeder.ensureSeeded()).isFalse();
        assertThat(failingSeeder.isSeeded()).isFalse();

        DemoProperties autoSeedOff =
                new DemoProperties(true, wireMock.baseUrl() + "/demo/FHIR/R4", false, Duration.ofSeconds(1));
        DemoFhirSeeder bypassedSeeder = new DemoFhirSeeder(
                autoSeedOff, new FhirClientFactory(fhirContext, fhirProperties, autoSeedOff), bundleBuilder);

        wireMock.resetRequests();
        assertThat(bypassedSeeder.ensureSeeded()).isTrue();
        wireMock.verify(0, postRequestedFor(urlEqualTo("/demo/FHIR/R4")));
    }
}
