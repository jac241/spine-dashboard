package edu.jefferson.spine.painmanagement;

/**
 * Thrown by {@link PainVisitService} when a patient-submitted outside Pain Management visit field
 * fails domain validation (for example, {@code visitDate} outside {@code [today - 730d, today +
 * 365d]} or oversized text fields).
 *
 * <p><strong>Data Provenance:</strong> Represents validation rejection of user form input prior to
 * local PostgreSQL writes. Mapped to HTTP {@code 422} inline field errors by web controllers.
 */
public class PainManagementVisitValidationException extends RuntimeException {

    private final String field;
    private final String userMessage;

    /**
     * Creates a field-scoped validation exception.
     *
     * @param field form field name associated with the validation error
     * @param message patient-facing safe error message (zero PHI)
     */
    public PainManagementVisitValidationException(String field, String message) {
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
