package edu.jefferson.spine.fhir;

/**
 * Identifies the per-session FHIR R4 data source used for patient identity and outpatient reads.
 *
 * <p><strong>Data Provenance:</strong> Controls routing strictly from the server-side
 * {@code SpineUserPrincipal.isEpicAuthenticated()} flag — never from client parameters or
 * bearer-token string matching — so live Epic OAuth2 sessions and loopback demo HAPI sessions run
 * concurrently on the same server instance through {@link FhirClientFactory},
 * {@link HapiFhirPatientGateway}, and {@link HapiFhirOutpatientGateway}.
 */
public enum FhirDataSource {
    /** Live Epic FHIR R4 API with a server-side OAuth2 bearer token via {@link FhirClientFactory}. */
    EPIC,
    /** Loopback HAPI FHIR R4 demo server with no {@code Authorization} header via {@link FhirClientFactory}. */
    DEMO
}
