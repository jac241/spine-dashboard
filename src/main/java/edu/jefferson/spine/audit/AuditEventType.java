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
    PHYSICAL_THERAPY_RELIEF_RATED
}
