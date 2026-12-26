package edu.jefferson.spine.outpatient;

/**
 * Signals that the primary Stage 1 clinic {@code Appointment} search failed with a non-{@code 401}
 * error or timed out so the patient fragment can render a calm inline retry banner without exposing
 * raw exception details.
 *
 * <p><strong>Data Provenance:</strong> Raised internally by {@link OutpatientCareService} from
 * non-authentication upstream FHIR failures.
 */
public class OutpatientDataUnavailableException extends RuntimeException {

    /**
     * Constructs the exception with a PHI-free diagnostic message.
     *
     * @param message safe message containing no PHI or bearer tokens
     */
    public OutpatientDataUnavailableException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a PHI-free diagnostic message and root cause.
     *
     * @param message safe message containing no PHI or bearer tokens
     * @param cause underlying non-{@code 401} failure
     */
    public OutpatientDataUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
