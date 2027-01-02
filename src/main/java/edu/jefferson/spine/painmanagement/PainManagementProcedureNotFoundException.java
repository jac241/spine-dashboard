package edu.jefferson.spine.painmanagement;

/**
 * Thrown when a requested manual outside spine pain procedure does not exist or belongs to a
 * different patient.
 *
 * <p><strong>Data Provenance:</strong> Signals absence or ownership mismatch in local PostgreSQL
 * table {@code pain_management_manual_procedures} without leaking cross-patient existence. Mapped
 * to HTTP {@code 404} by web controllers.
 */
public class PainManagementProcedureNotFoundException extends RuntimeException {

    /**
     * Creates a new not-found exception with a non-PHI diagnostic message.
     *
     * @param message non-PHI reason summary
     */
    public PainManagementProcedureNotFoundException(String message) {
        super(message);
    }
}
