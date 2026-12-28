package edu.jefferson.spine.fhir;

/**
 * Signals that an upstream FHIR R4 read stage failed with a non-{@code 401} error, timed out, or was
 * interrupted so web controllers can render a calm inline retry banner without exposing raw
 * exception payloads, bearer tokens, or PHI.
 *
 * <p><strong>Data Provenance:</strong> Raised internally by {@link FhirCallScope} when wrapping
 * non-authentication failures from live Epic FHIR R4 or the loopback HAPI FHIR R4 demo server.
 */
public class FhirDataUnavailableException extends RuntimeException {

    /**
     * Constructs the exception with a PHI-free diagnostic message.
     *
     * @param message safe message containing no PHI, bearer tokens, or clinical payloads
     */
    public FhirDataUnavailableException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a PHI-free diagnostic message and underlying cause.
     *
     * @param message safe message containing no PHI, bearer tokens, or clinical payloads
     * @param cause underlying non-{@code 401} failure, timeout, or interruption
     */
    public FhirDataUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
