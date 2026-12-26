package edu.jefferson.spine.fhir;

/**
 * Signals that an upstream Epic FHIR R4 API call returned HTTP {@code 401 Unauthorized}, indicating
 * the server-side bearer token is no longer valid and the user's session must be invalidated.
 *
 * <p><strong>Data Provenance:</strong> Raised from live Epic FHIR R4 HTTP responses.
 */
public class FhirUnauthorizedException extends RuntimeException {

    /**
     * Constructs the exception without an upstream cause (for example, when an Epic-authenticated
     * session's server-side OAuth2 access token is missing or expired).
     *
     * @param message safe diagnostic message without tokens or PHI
     */
    public FhirUnauthorizedException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a non-PHI diagnostic message.
     *
     * @param message safe diagnostic message without tokens or PHI
     * @param cause upstream HAPI FHIR exception
     */
    public FhirUnauthorizedException(String message, Throwable cause) {
        super(message, cause);
    }
}
