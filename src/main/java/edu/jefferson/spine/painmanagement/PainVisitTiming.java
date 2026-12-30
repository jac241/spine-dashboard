package edu.jefferson.spine.painmanagement;

/**
 * Transient timing classification derived at read or audit time for a manual outside Pain
 * Management visit.
 *
 * <p><strong>Data Provenance:</strong> Computed in memory from {@code visit_date} (and optional
 * {@code visit_time}) against the configured clinic timezone clock. Intentionally not persisted as
 * a column in PostgreSQL table {@code pain_management_manual_visits} to prevent stale rollovers.
 */
public enum PainVisitTiming {
    /** Visit is dated after today, or dated today with no time or a time at or after current clinic time. */
    UPCOMING,
    /** Visit is dated before today, or dated today with a time strictly before current clinic time. */
    PAST
}
