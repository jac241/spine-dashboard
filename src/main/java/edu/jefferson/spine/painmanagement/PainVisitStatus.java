package edu.jefferson.spine.painmanagement;

/**
 * Derived upcoming-visit scheduling status for a patient's Pain Management care.
 *
 * <p><strong>Data Provenance:</strong> Computed transiently in memory by {@link PainVisitService}
 * from live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment} and conditional
 * {@code ServiceRequest} reads. Not stored in PostgreSQL.
 */
public enum PainVisitStatus {
    /** At least one upcoming matched Pain Management or PM&amp;R appointment exists. */
    VISIT_SCHEDULED,
    /** No upcoming Pain Management visits exist, and at least one active matching referral exists. */
    READY_TO_SCHEDULE,
    /** No upcoming Pain Management visits and no active matching referrals exist. */
    NOT_SCHEDULED
}
