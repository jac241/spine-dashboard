package edu.jefferson.spine.painmanagement;

/**
 * Thrown by {@link PainProcedureService} when a patient-submitted outside spine pain procedure
 * field fails domain validation (for example, {@code procedureDate} outside
 * {@code [1990-01-01, today]}, contradictory relief/duration combinations, out-of-bounds durations,
 * or oversized text fields).
 *
 * <p><strong>Data Provenance:</strong> Represents validation rejection of user form input prior
 * to local PostgreSQL writes. Mapped to HTTP {@code 422} inline field errors by web controllers.
 */
public class PainManagementProcedureValidationException extends RuntimeException {

    private final String field;
    private final String userMessage;

    /**
     * Creates a field-scoped validation exception.
     *
     * @param field form field name associated with the validation error
     * @param message patient-facing safe error message (zero PHI)
     */
    public PainManagementProcedureValidationException(String field, String message) {
        super(message);
        this.field = field;
        this.userMessage = message;
    }

    /**
     * Returns the offending form field name.
     *
     * @return field name
     */
    public String field() {
        return field;
    }

    /**
     * Returns the guaranteed non-null patient-facing error message.
     *
     * @return safe validation message
     */
    public String userMessage() {
        return userMessage;
    }
}
