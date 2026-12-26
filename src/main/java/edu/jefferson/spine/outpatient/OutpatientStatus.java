package edu.jefferson.spine.outpatient;

/**
 * Pure scheduling status rendered on the patient outpatient banner.
 *
 * <p><strong>Data Provenance:</strong> Derived strictly from live FHIR R4 (or {@code dev,mock})
 * {@code Appointment} and {@code ServiceRequest} classifications — never from {@code Condition}
 * or diagnosis text.
 */
public enum OutpatientStatus {
    /** An upcoming {@code service-category=surgery} appointment matches spine rules. */
    SURGERY_SCHEDULED,
    /** One or more upcoming clinic appointments match spine rules (no matched spine surgery). */
    VISIT_SCHEDULED,
    /** Zero upcoming Spine Visits, and at least one active referral matches spine rules. */
    READY_TO_SCHEDULE,
    /** Zero upcoming Spine Visits and zero active referrals matching spine rules. */
    OUTPATIENT_CARE
}
