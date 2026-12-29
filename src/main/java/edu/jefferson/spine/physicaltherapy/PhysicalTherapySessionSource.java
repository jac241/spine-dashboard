package edu.jefferson.spine.physicaltherapy;

/**
 * Identifies the authoritative system of record for a Physical Therapy session or autocomplete
 * clinic suggestion.
 *
 * <p><strong>Data Provenance:</strong> {@link #EPIC} denotes read-only resources sourced from Epic
 * FHIR R4 (or the loopback demo HAPI FHIR R4 server); {@link #MANUAL} denotes patient-entered
 * records persisted locally in PostgreSQL table {@code physical_therapy_manual_sessions}.
 */
public enum PhysicalTherapySessionSource {
    /** Sourced live from read-only Epic FHIR R4 (or loopback demo HAPI FHIR R4). */
    EPIC,

    /** Entered by the patient and stored locally in PostgreSQL {@code physical_therapy_manual_sessions}. */
    MANUAL
}
