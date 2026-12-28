package edu.jefferson.spine.fhir;

/**
 * Gateway boundary isolating outbound FHIR R4 {@code Patient} reads from controllers and domain
 * services.
 *
 * <p><strong>Data Provenance:</strong> Reads live from Epic FHIR R4 ({@code GET /Patient/{id}})
 * for {@link FhirDataSource#EPIC} sessions, or returns seeded synthetic profiles for
 * {@link FhirDataSource#DEMO} sessions when {@code spine.demo.enabled=true}.
 */
public interface FhirPatientGateway {

    /**
     * Reads a patient's identity profile from FHIR R4.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank and
     * {@code bearerToken} must be a valid OAuth2 access token scoped to read the patient record.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @return extracted {@link FhirPatientProfile}
     * @throws FhirUnauthorizedException if Epic responds with HTTP {@code 401}
     */
    FhirPatientProfile fetchPatient(String fhirPatientId, String bearerToken);
}
