package edu.jefferson.spine.config;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.apache.ApacheRestfulClientFactory;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Verifies HAPI FHIR R4 {@link FhirContext} initialization and JSON parsing alongside
 * Spring Boot 4.2.1 / Jackson 3 dependencies.
 */
class FhirConfigTest {

    @Test
    void parsesEpicR4PatientFixtureWithoutJacksonConflicts() throws IOException {
        FhirProperties properties = new FhirProperties(
                "https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4",
                null,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10));
        FhirContext context = new FhirConfig().fhirContextR4(properties);

        String json = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        Patient patient = context.newJsonParser().parseResource(Patient.class, json);

        assertThat(patient.getIdElement().getIdPart()).isEqualTo("e0w0LEDCYOpLIy6rL5G5kQ3");
        assertThat(patient.getNameFirstRep().getText()).isEqualTo("Elena Vance");
        assertThat(patient.getIdentifierFirstRep().getValue()).isEqualTo("MRN987654");
    }

    @Test
    void parsesEpicR4PatientFixtureWithoutMrn() throws IOException {
        FhirProperties properties = new FhirProperties(
                "https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4",
                null,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10));
        FhirContext context = new FhirConfig().fhirContextR4(properties);

        String json = new ClassPathResource("fhir/patient-without-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        Patient patient = context.newJsonParser().parseResource(Patient.class, json);

        assertThat(patient.getIdElement().getIdPart()).isEqualTo("eSandboxNoMrn001");
        assertThat(patient.getNameFirstRep().getNameAsSingleString()).isEqualTo("Camila Lopez");
    }

    @Test
    void configuresNonRetryingApacheClientFactoryWithTimeoutsAndNoServerValidation() {
        FhirProperties properties = new FhirProperties(
                "https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4",
                null,
                Duration.ofSeconds(3),
                Duration.ofSeconds(7));
        FhirContext context = new FhirConfig().fhirContextR4(properties);

        assertThat(context.getRestfulClientFactory()).isInstanceOf(ApacheRestfulClientFactory.class);
        assertThat(context.getRestfulClientFactory().getServerValidationMode())
                .isEqualTo(ServerValidationModeEnum.NEVER);
        assertThat(context.getRestfulClientFactory().getConnectTimeout()).isEqualTo(3_000);
        assertThat(context.getRestfulClientFactory().getSocketTimeout()).isEqualTo(7_000);
    }
}
