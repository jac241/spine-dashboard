package edu.jefferson.spine.physicaltherapy;

/**
 * High-level patient Physical Therapy scheduling and history state derived from live FHIR R4
 * {@code Appointment} and active {@code ServiceRequest} reads merged with local PostgreSQL manual
 * sessions.
 *
 * <p><strong>Data Provenance:</strong> Computed per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) resources combined with local PostgreSQL table
 * {@code physical_therapy_manual_sessions}; never persisted as a status column in PostgreSQL.
 */
public enum PhysicalTherapyStatus {
    /** At least one upcoming PT visit and at least one completed Epic or manual PT session exist. */
    UPCOMING_AND_COMPLETED,

    /** At least one upcoming PT visit exists and zero completed Epic or manual PT sessions exist. */
    UPCOMING_ONLY,

    /** Zero upcoming PT visits exist, and at least one active matching PT referral exists. */
    REFERRAL_ACTIVE,

    /**
     * Zero upcoming PT visits and zero active matching PT referrals exist, and at least one
     * completed Epic or manual PT session exists within the lookback window.
     */
    COMPLETED_ONLY,

    /**
     * Zero upcoming PT visits, zero active matching PT referrals, and zero completed Epic or
     * manual PT sessions exist within the lookback window.
     */
    NO_RECORDS
}
