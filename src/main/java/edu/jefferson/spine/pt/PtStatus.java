package edu.jefferson.spine.pt;

/**
 * High-level patient Physical Therapy scheduling and history state derived from live FHIR R4
 * {@code Appointment} and active {@code ServiceRequest} reads.
 *
 * <p><strong>Data Provenance:</strong> Computed per request by {@link PhysicalTherapyService}
 * from live Epic FHIR R4 or loopback demo HAPI FHIR R4 resources; never persisted locally in
 * PostgreSQL.
 */
public enum PtStatus {
    /** At least one upcoming PT visit and at least one completed PT session exist. */
    UPCOMING_AND_COMPLETED,

    /** At least one upcoming PT visit exists and zero completed PT sessions exist. */
    UPCOMING_ONLY,

    /** Zero upcoming PT visits exist, and at least one active matching PT referral exists. */
    REFERRAL_ACTIVE,

    /** Zero upcoming PT visits and zero active matching PT referrals exist. */
    NO_RECORDS
}
