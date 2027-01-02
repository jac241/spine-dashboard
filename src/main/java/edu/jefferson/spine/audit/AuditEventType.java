package edu.jefferson.spine.audit;

/**
 * Enumerates event types recorded in the append-only {@code audit_events} PostgreSQL table.
 *
 * <p><strong>Data Provenance:</strong> Locally owned security and identity audit taxonomy.
 */
public enum AuditEventType {
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    LOGOUT,
    ACCESS_DENIED,
    PATIENT_PROVISIONED,
    PHYSICAL_THERAPY_SESSION_LOGGED,
    PHYSICAL_THERAPY_SESSION_UPDATED,
    PHYSICAL_THERAPY_SESSION_DELETED,
    PHYSICAL_THERAPY_RELIEF_RATED,
    PAIN_MANAGEMENT_VISIT_LOGGED,
    PAIN_MANAGEMENT_VISIT_UPDATED,
    PAIN_MANAGEMENT_VISIT_DELETED,
    PAIN_MANAGEMENT_PROCEDURE_LOGGED,
    PAIN_MANAGEMENT_PROCEDURE_UPDATED,
    PAIN_MANAGEMENT_PROCEDURE_DELETED
}
