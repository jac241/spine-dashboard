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

        FhirPatientProfile unscheduled =
                gateway.fetchPatient(MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, "ignored");
        assertThat(unscheduled.fhirId()).isEqualTo(MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID);
        assertThat(unscheduled.mrnValue()).isEqualTo(MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_MRN);
        assertThat(unscheduled.displayName()).isEqualTo("Jordan Ellis");
        assertThat(unscheduled.fhirId()).isNotEqualTo(patient.fhirId());
        assertThat(unscheduled.mrnValue()).isNotEqualTo(patient.mrnValue());

        assertThat(MockFhirPatientGateway.MOCK_SURGEON_NAME).isEqualTo("Dr. Marcus Thorne");
        assertThat(MockFhirPatientGateway.MOCK_NAVIGATOR_NAME).isEqualTo("Spine Care Coordinator");
    }
}
