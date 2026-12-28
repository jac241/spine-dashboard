package edu.jefferson.spine.fhir;

/**
 * Gateway boundary isolating outbound FHIR R4 {@code Patient} reads from controllers and domain
 * services.
 *
 * <p><strong>Data Provenance:</strong> Reads from live Epic FHIR R4 ({@code GET /Patient/{id}})
 * for {@link FhirDataSource#EPIC} contexts, or from the seeded loopback HAPI FHIR R4 demo server
 * for {@link FhirDataSource#DEMO} contexts when {@code spine.demo.enabled=true}.
 */
public interface FhirPatientGateway {

    /**
     * Reads a patient's identity profile from FHIR R4.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank and
     * {@code callContext} must be resolved strictly from server-side session state (carrying a valid
     * OAuth2 token for {@link FhirDataSource#EPIC}, or no token for {@link FhirDataSource#DEMO}).
     *
     * @param fhirPatientId FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return extracted {@link FhirPatientProfile}
     * @throws FhirUnauthorizedException if the upstream FHIR server responds with HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    FhirPatientProfile fetchPatient(String fhirPatientId, FhirCallContext callContext);
}
