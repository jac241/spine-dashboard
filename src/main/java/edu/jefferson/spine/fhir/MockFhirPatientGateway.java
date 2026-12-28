package edu.jefferson.spine.fhir;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Seeded offline FHIR patient gateway active whenever {@code spine.demo.enabled=true} (default in
 * both {@code dev} and {@code prod}).
 *
 * <p><strong>Data Provenance:</strong> Returns synthetic local fixture profiles (no external Epic
 * API calls). Selected per session only for {@link FhirDataSource#DEMO} requests.
 */
@Component
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
public class MockFhirPatientGateway implements FhirPatientGateway {

    public static final String MOCK_PATIENT_FHIR_ID = "mock-elena-vance";
    public static final String MOCK_MRN_SYSTEM = "urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14";
    public static final String MOCK_PATIENT_MRN = "MRN987654";
    public static final String MOCK_PATIENT_NAME = "Elena Vance";
    public static final String MOCK_UNSCHEDULED_PATIENT_FHIR_ID = "mock-jordan-ellis";
    public static final String MOCK_UNSCHEDULED_PATIENT_MRN = "MRN654321";
    public static final String MOCK_UNSCHEDULED_PATIENT_NAME = "Jordan Ellis";
    public static final String MOCK_SURGEON_NAME = "Dr. Marcus Thorne";
    public static final String MOCK_NAVIGATOR_NAME = "Spine Care Coordinator";

    private static final Map<String, FhirPatientProfile> PROFILES = Map.of(
            MOCK_PATIENT_FHIR_ID,
            new FhirPatientProfile(MOCK_PATIENT_FHIR_ID, MOCK_MRN_SYSTEM, MOCK_PATIENT_MRN, MOCK_PATIENT_NAME),
            MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
            new FhirPatientProfile(
                    MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                    MOCK_MRN_SYSTEM,
                    MOCK_UNSCHEDULED_PATIENT_MRN,
                    MOCK_UNSCHEDULED_PATIENT_NAME));

    /**
     * Returns the seeded synthetic patient profile for {@code fhirPatientId}.
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     *
     * @param fhirPatientId synthetic patient ID
     * @param bearerToken ignored in mock mode
     * @return seeded {@link FhirPatientProfile}
     */
    @Override
    public FhirPatientProfile fetchPatient(String fhirPatientId, String bearerToken) {
        return PROFILES.getOrDefault(
                fhirPatientId, new FhirPatientProfile(fhirPatientId, MOCK_MRN_SYSTEM, "MRN-MOCK", MOCK_PATIENT_NAME));
    }
}
