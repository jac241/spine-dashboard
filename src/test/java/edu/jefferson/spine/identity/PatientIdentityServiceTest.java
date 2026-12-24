package edu.jefferson.spine.identity;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Integration tests for {@link PatientIdentityService} against real PostgreSQL and WireMock.
 */
@RecordApplicationEvents
class PatientIdentityServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PatientIdentityService identityService;

    @Autowired
    private PatientRepository patientRepository;

    @Test
    void provisionsNewPatientFromEpicFhirAndPublishesEvent(ApplicationEvents events) throws IOException {
        stubPatient("e0w0LEDCYOpLIy6rL5G5kQ3", "fhir/patient-with-mrn.json");

        PatientEntity saved = identityService.resolveOrProvisionPatient(
                "e0w0LEDCYOpLIy6rL5G5kQ3",
                "bearer-token",
                "https://issuer.example",
                "proxy-sub",
                "RelatedPerson/p1",
                SpineUserPrincipal.ROLE_PATIENT);

        PatientEntity reloaded = patientRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getFhirPatientId()).isEqualTo("e0w0LEDCYOpLIy6rL5G5kQ3");
        assertThat(reloaded.getMrnSystem()).isEqualTo("urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14");
        assertThat(reloaded.getMrnValue()).isEqualTo("MRN987654");
        assertThat(reloaded.getDisplayName()).isEqualTo("Elena Vance");
        assertThat(reloaded.getLastLoginAt()).isNotNull();

        assertThat(events.stream(PatientProvisionedEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.patientId()).isEqualTo(saved.getId());
            assertThat(event.actorSubject()).isEqualTo("proxy-sub");
        });
    }

    @Test
    void convergesOntoPreExistingMrnRowAndRefreshesDisplayName(ApplicationEvents events) throws IOException {
        PatientEntity preExisting = patientRepository.saveAndFlush(new PatientEntity(
                null, "urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14", "MRN987654", "Elena OldName"));
        stubPatient("e-linked-456", "fhir/patient-with-mrn.json");

        PatientEntity resolved = identityService.resolveOrProvisionPatient(
                "e-linked-456",
                "bearer-token",
                "https://issuer.example",
                "e-linked-456",
                null,
                SpineUserPrincipal.ROLE_PATIENT);

        assertThat(resolved.getId()).isEqualTo(preExisting.getId());
        assertThat(patientRepository.count()).isEqualTo(1);
        assertThat(resolved.getFhirPatientId()).isEqualTo("e-linked-456");
        assertThat(resolved.getDisplayName()).isEqualTo("Elena Vance");
        assertThat(events.stream(PatientProvisionedEvent.class)).isEmpty();
    }

    @Test
    void existingLinkedPatientUpdatesLastLoginWithoutCallingEpic() {
        patientRepository.saveAndFlush(
                new PatientEntity("e-existing-789", "urn:oid:jefferson", "MRN111", "Elena Vance"));

        PatientEntity resolved = identityService.resolveOrProvisionPatient(
                "e-existing-789",
                "bearer-token",
                "https://issuer.example",
                "e-existing-789",
                null,
                SpineUserPrincipal.ROLE_PATIENT);

        assertThat(resolved.getLastLoginAt()).isNotNull();
        WIRE_MOCK.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void provisionsPatientWithoutMrnAndRefreshesDisplayNameFromFhir() throws IOException {
        stubPatient("eSandboxNoMrn001", "fhir/patient-without-mrn.json");

        PatientEntity saved = identityService.resolveOrProvisionPatient(
                "eSandboxNoMrn001",
                "bearer-token",
                "https://issuer.example",
                "eSandboxNoMrn001",
                null,
                SpineUserPrincipal.ROLE_PATIENT);
        assertThat(saved.getMrnSystem()).isNull();
        assertThat(saved.getMrnValue()).isNull();
        assertThat(saved.getDisplayName()).isEqualTo("Camila Lopez");

        WIRE_MOCK.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/eSandboxNoMrn001"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody("""
                                {"resourceType":"Patient","id":"eSandboxNoMrn001","name":[{"use":"official","text":"Camila Lopez-Rivera"}]}
                                """)));

        PatientEntity refreshed = identityService.refreshFromFhir("eSandboxNoMrn001", "bearer-token");
        assertThat(refreshed.getId()).isEqualTo(saved.getId());
        assertThat(refreshed.getDisplayName()).isEqualTo("Camila Lopez-Rivera");
    }

    private static void stubPatient(String fhirId, String fixturePath) throws IOException {
        String body = new ClassPathResource(fixturePath).getContentAsString(StandardCharsets.UTF_8);
        WIRE_MOCK.stubFor(get(urlEqualTo("/api/FHIR/R4/Patient/" + fhirId))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(body)));
    }
}
