package edu.jefferson.spine.pt;

/**
 * Raised when a non-{@code 401} upstream FHIR failure, timeout, or thread interruption prevents
 * {@link PhysicalTherapyService} from loading Physical Therapy data.
 *
 * <p><strong>Data Provenance:</strong> Wraps transient failures from {@code FhirOutpatientGateway}
 * without exposing raw bearer tokens, PHI, or upstream exception payloads to rendered UI banners.
 */
public class PhysicalTherapyDataUnavailableException extends RuntimeException {

    /**
     * Creates the exception with a safe internal diagnostic message and root cause.
     *
     * @param message safe non-PHI diagnostic message
     * @param cause underlying failure or timeout cause
     */
    public PhysicalTherapyDataUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
