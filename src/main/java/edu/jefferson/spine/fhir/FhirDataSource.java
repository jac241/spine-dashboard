package edu.jefferson.spine.fhir;

/**
 * Identifies the per-session FHIR R4 data source used for patient identity and outpatient reads.
 *
 * <p><strong>Data Provenance:</strong> Controls routing strictly from the server-side
 * {@code SpineUserPrincipal.isEpicAuthenticated()} flag — never from client parameters or
 * bearer-token string matching — so live Epic OAuth2 sessions and seeded demo persona sessions run
 * concurrently on the same server instance without cross-talk or thread-local state.
 */
public enum FhirDataSource {
    /** Live Epic FHIR R4 API via {@link EpicFhirPatientGateway} and {@link EpicFhirOutpatientGateway}. */
    EPIC,
    /** Seeded offline demo fixtures via {@link MockFhirPatientGateway} and {@link MockFhirOutpatientGateway}. */
    DEMO
}
