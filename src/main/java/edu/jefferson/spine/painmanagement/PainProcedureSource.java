package edu.jefferson.spine.painmanagement;

/**
 * Provenance source distinguishing read-only Epic FHIR R4 {@code Procedure} records from locally
 * logged patient-entered outside pain procedures.
 *
 * <p><strong>Data Provenance:</strong> {@link #EPIC} originates live from Epic FHIR R4 (or the
 * loopback demo HAPI FHIR R4 server when {@code spine.demo.enabled=true}); {@link #MANUAL}
 * originates from local PostgreSQL table {@code pain_management_manual_procedures}.
 */
public enum PainProcedureSource {
    /** Read-only completed procedure synced from Epic FHIR R4 {@code Procedure}. */
    EPIC,

    /** Patient-entered outside procedure persisted in local PostgreSQL. */
    MANUAL
}
