package edu.jefferson.spine.fhir;

/**
 * Shared synthetic identifiers, MRNs, display names, and reference IDs for Demo Mode personas and
 * the seeded loopback HAPI FHIR R4 server.
 *
 * <p><strong>Data Provenance:</strong> Contains compile-time synthetic fixture constants only —
 * zero real patient PHI, zero Epic identifiers, and zero database or network access.
 *
 * <p><strong>Preconditions:</strong> Referenced strictly by demo authentication flows,
 * {@link DemoFhirSeedBundleBuilder}, and tests when {@code spine.demo.enabled=true}.
 */
public final class DemoPersonaFixtures {

    public static final String MOCK_MRN_SYSTEM = "urn:oid:1.2.840.114350.1.13.861.1.7.5.737384.14";

    public static final String MOCK_PATIENT_FHIR_ID = "mock-elena-vance";
    public static final String MOCK_PATIENT_MRN = "MRN987654";
    public static final String MOCK_PATIENT_NAME = "Elena Vance";

    public static final String MOCK_UNSCHEDULED_PATIENT_FHIR_ID = "mock-jordan-ellis";
    public static final String MOCK_UNSCHEDULED_PATIENT_MRN = "MRN654321";
    public static final String MOCK_UNSCHEDULED_PATIENT_NAME = "Jordan Ellis";

    public static final String MOCK_SURGERY_PATIENT_FHIR_ID = "mock-robert-chen";
    public static final String MOCK_SURGERY_PATIENT_MRN = "MRN445566";
    public static final String MOCK_SURGERY_PATIENT_NAME = "Robert Chen";

    public static final String MOCK_NO_PT_PATIENT_FHIR_ID = "mock-maya-brooks";
    public static final String MOCK_NO_PT_PATIENT_MRN = "MRN778899";
    public static final String MOCK_NO_PT_PATIENT_NAME = "Maya Brooks";

    public static final String MOCK_SURGEON_NAME = "Dr. Marcus Thorne";
    public static final String MOCK_NAVIGATOR_NAME = "Spine Care Coordinator";

    public static final String PRAC_THORNE_ID = "mock-prac-thorne";
    public static final String PRAC_PATEL_ID = "mock-prac-patel";
    public static final String PRAC_LEE_ID = "mock-prac-lee";
    public static final String PRAC_RIVERA_ID = "mock-prac-rivera";
    public static final String PRAC_NAIR_ID = "mock-prac-nair";
    public static final String PRAC_GRANT_ID = "mock-prac-grant";

    public static final String LOC_SPINE_CLINIC_ID = "mock-loc-jefferson-spine";
    public static final String LOC_SPINE_OR_ID = "mock-loc-jefferson-or";
    public static final String LOC_TELEHEALTH_ID = "mock-loc-jefferson-video";
    public static final String LOC_PCP_ID = "mock-loc-pcp";
    public static final String LOC_PT_ID = "mock-loc-pt";
    public static final String LOC_PT_CHESTNUT_ID = "mock-loc-pt-chestnut";
    public static final String LOC_PAIN_ID = "mock-loc-pain";
    public static final String LOC_EYE_OR_ID = "mock-loc-eye-or";

    private DemoPersonaFixtures() {}
}
