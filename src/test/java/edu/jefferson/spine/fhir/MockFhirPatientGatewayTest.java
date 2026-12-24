package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MockFhirPatientGateway}.
 */
class MockFhirPatientGatewayTest {

    @Test
    void returnsSeededElenaVanceProfileAndMockPersonaNames() {
        MockFhirPatientGateway gateway = new MockFhirPatientGateway();

        FhirPatientProfile patient = gateway.fetchPatient(MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID, "ignored");

        assertThat(patient.fhirId()).isEqualTo(MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID);
        assertThat(patient.mrnValue()).isEqualTo(MockFhirPatientGateway.MOCK_PATIENT_MRN);
        assertThat(patient.displayName()).isEqualTo("Elena Vance");
        assertThat(MockFhirPatientGateway.MOCK_SURGEON_NAME).isEqualTo("Dr. Marcus Thorne");
        assertThat(MockFhirPatientGateway.MOCK_NAVIGATOR_NAME).isEqualTo("Spine Care Coordinator");
    }
}
