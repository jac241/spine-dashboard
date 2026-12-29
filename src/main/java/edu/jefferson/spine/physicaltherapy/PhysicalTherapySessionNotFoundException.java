package edu.jefferson.spine.physicaltherapy;

/**
 * Thrown when a requested manual PT session or Epic PT appointment rating target does not exist,
 * belongs to a different patient, fails ID format checks, or is not a matched {@code fulfilled} PT
 * appointment in the patient's lookback window.
 *
 * <p><strong>Data Provenance:</strong> Signals absence or ownership mismatch across local
 * PostgreSQL {@code physical_therapy_manual_sessions} or live Epic FHIR R4 {@code Appointment} reads without
 * leaking cross-patient existence. Mapped to HTTP {@code 404} by web controllers.
 */
public class PhysicalTherapySessionNotFoundException extends RuntimeException {

    /**
     * Creates a new not-found exception with a non-PHI diagnostic message.
     *
     * @param message non-PHI reason code or summary
     */
    public PhysicalTherapySessionNotFoundException(String message) {
        super(message);
    }
}
