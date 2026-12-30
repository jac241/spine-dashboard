package edu.jefferson.spine.painmanagement;

/**
 * Authoritative source of a Pain Management visit displayed to the patient.
 *
 * <p><strong>Data Provenance:</strong> Distinguishes read-only live Epic FHIR R4 (or loopback
 * demo HAPI FHIR R4) {@code Appointment} records from patient-entered rows persisted locally in
 * PostgreSQL table {@code pain_management_manual_visits}.
 */
public enum PainVisitSource {
    /** Read-only appointment synced from Epic FHIR R4 (or demo HAPI FHIR R4). */
    EPIC,
    /** Patient-entered outside pain clinic visit stored locally in PostgreSQL. */
    MANUAL
}
