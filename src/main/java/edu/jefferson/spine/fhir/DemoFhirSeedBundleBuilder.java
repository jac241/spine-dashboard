package edu.jefferson.spine.fhir;

import edu.jefferson.spine.config.OutpatientProperties;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import org.hl7.fhir.r4.model.Address;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.Dosage;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.MedicationRequest;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.PractitionerRole;
import org.hl7.fhir.r4.model.Procedure;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.StringType;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Programmatically builds an atomic, idempotent FHIR R4 {@link Bundle.BundleType#TRANSACTION} seed
 * bundle for the loopback demo HAPI FHIR R4 JPA server across all 10 read-only FHIR R4 resource
 * types.
 *
 * <p><strong>Data Provenance:</strong> Generates 100% synthetic demo clinical charts relative to
 * the injected {@link Clock} and {@link OutpatientProperties#clinicTimezone()} for
 * {@code Elena Vance}, {@code Jordan Ellis}, {@code Robert Chen}, and {@code Maya Brooks},
 * including deliberate non-spine and excluded noise records (Primary Care, Physical Therapy
 * upcoming and completed history, Pain Management, Ophthalmology surgery, cancelled visits, and
 * completed referrals) so Demo Mode exercises live HAPI JPA search, {@code SpineVisitClassifier},
 * and {@code PhysicalTherapyVisitClassifier} filtering. Contains zero real PHI and never auto-computes
 * anticoagulant or medication holds.
 */
@Component
public class DemoFhirSeedBundleBuilder {

    private static final String SERVICE_CATEGORY_SYSTEM = "http://terminology.hl7.org/CodeSystem/service-category";
    private static final String IDENTIFIER_TYPE_SYSTEM = "http://terminology.hl7.org/CodeSystem/v2-0203";
    private static final String APPOINTMENT_TYPE_SYSTEM = "http://terminology.hl7.org/CodeSystem/v2-0276";
    private static final String LOCATION_PHYSICAL_TYPE_SYSTEM =
            "http://terminology.hl7.org/CodeSystem/location-physical-type";
    private static final String MEDICATION_REQUEST_CATEGORY_SYSTEM =
            "http://terminology.hl7.org/CodeSystem/medicationrequest-category";
    private static final String UCUM_SYSTEM = "http://unitsofmeasure.org";

    private final Clock clock;
    private final OutpatientProperties outpatientProperties;

    /**
     * Creates the seed bundle builder.
     *
     * @param clock injectable UTC clock used to anchor upcoming and recent fixture timestamps
     * @param outpatientProperties clinic timezone configuration for appointment scheduling times
     */
    public DemoFhirSeedBundleBuilder(Clock clock, OutpatientProperties outpatientProperties) {
        this.clock = clock;
        this.outpatientProperties = outpatientProperties;
    }

    /**
     * Builds the idempotent {@link Bundle.BundleType#TRANSACTION} seed bundle with deterministic
     * {@code PUT {ResourceType}/{id}} entries in referential dependency order.
     *
     * <p><strong>Preconditions:</strong> Target HAPI FHIR R4 server must enable
     * {@code hapi.fhir.client_id_strategy=ANY} so client-assigned string IDs are accepted on
     * {@code PUT}.
     *
     * @return transaction bundle covering {@code Location}, {@code Practitioner}, {@code Patient},
     *     {@code PractitionerRole}, {@code Appointment}, {@code ServiceRequest},
     *     {@code MedicationRequest}, {@code DiagnosticReport}, {@code Observation}, and
     *     {@code Procedure}
     */
    public Bundle build() {
        ZoneId zone = outpatientProperties.clinicTimezone();
        LocalDate baseDate = LocalDate.ofInstant(clock.instant(), zone);

        Bundle bundle = new Bundle();
        bundle.setType(Bundle.BundleType.TRANSACTION);

        addLocations(bundle);
        addPractitioners(bundle);
        addPatients(bundle);
        addPractitionerRoles(bundle);

        addElenaAppointments(bundle, baseDate, zone);
        addJordanAppointments(bundle, baseDate, zone);
        addRobertAppointments(bundle, baseDate, zone);
        addMayaAppointments(bundle, baseDate, zone);

        addJordanReferrals(bundle, baseDate, zone);

        addElenaClinicalRecords(bundle, baseDate, zone);
        addJordanClinicalRecords(bundle, baseDate, zone);
        addRobertClinicalRecords(bundle, baseDate, zone);
        addMayaClinicalRecords(bundle, baseDate, zone);

        return bundle;
    }

    private static void addLocations(Bundle bundle) {
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic",
                        "111 S. 11th St",
                        "Suite 400",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-7000",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_SPINE_OR_ID,
                        "Jefferson Spine OR",
                        "111 S. 11th St",
                        "OR Suite 6",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-7010",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_TELEHEALTH_ID,
                        "Jefferson Video Visit — Spine",
                        null,
                        null,
                        null,
                        null,
                        null,
                        "1-800-533-3669",
                        true));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care",
                        "833 Chestnut St",
                        "Suite 301",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-6000",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_PT_ID,
                        "Moss-Magee Spine PT",
                        "1513 Race St",
                        null,
                        "Philadelphia",
                        "PA",
                        "19102",
                        "215-587-3000",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_PT_CHESTNUT_ID,
                        "Moss-Magee PT — Chestnut St",
                        "833 Chestnut St",
                        "Suite 210",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-587-3100",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_PAIN_ID,
                        "Jefferson Pain Center",
                        "909 Walnut St",
                        "Suite 200",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-6500",
                        false));
        put(
                bundle,
                location(
                        DemoPersonaFixtures.LOC_EYE_OR_ID,
                        "Wills Eye Surgery Center",
                        "840 Walnut St",
                        null,
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-928-3000",
                        false));
    }

    private static void addPractitioners(Bundle bundle) {
        put(
                bundle,
                practitioner(DemoPersonaFixtures.PRAC_THORNE_ID, "Dr. Marcus Thorne, MD", "Thorne", "Marcus", "MD"));
        put(bundle, practitioner(DemoPersonaFixtures.PRAC_PATEL_ID, "Maya Patel, PA-C", "Patel", "Maya", "PA-C"));
        put(bundle, practitioner(DemoPersonaFixtures.PRAC_LEE_ID, "Dr. Hannah Lee, MD", "Lee", "Hannah", "MD"));
        put(bundle, practitioner(DemoPersonaFixtures.PRAC_RIVERA_ID, "Alex Rivera, PT, DPT", "Rivera", "Alex", "DPT"));
        put(bundle, practitioner(DemoPersonaFixtures.PRAC_NAIR_ID, "Dr. Priya Nair, MD", "Nair", "Priya", "MD"));
        put(bundle, practitioner(DemoPersonaFixtures.PRAC_GRANT_ID, "Dr. Samuel Grant, MD", "Grant", "Samuel", "MD"));
    }

    private static void addPatients(Bundle bundle) {
        put(
                bundle,
                patient(
                        DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_PATIENT_NAME,
                        "Vance",
                        "Elena"));
        put(
                bundle,
                patient(
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME,
                        "Ellis",
                        "Jordan"));
        put(
                bundle,
                patient(
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME,
                        "Chen",
                        "Robert"));
        put(
                bundle,
                patient(
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME,
                        "Brooks",
                        "Maya"));
    }

    private static void addPractitionerRoles(Bundle bundle) {
        PractitionerRole thorne = practitionerRole(
                "mock-role-thorne",
                DemoPersonaFixtures.PRAC_THORNE_ID,
                "Attending Spine Surgeon",
                "Orthopedic Spine",
                DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                "Jefferson Spine Clinic");
        thorne.addLocation(ref("Location", DemoPersonaFixtures.LOC_SPINE_OR_ID, "Jefferson Spine OR"));
        put(bundle, thorne);

        put(
                bundle,
                practitionerRole(
                        "mock-role-patel",
                        DemoPersonaFixtures.PRAC_PATEL_ID,
                        "Spine Physician Assistant",
                        "Orthopedic Spine",
                        DemoPersonaFixtures.LOC_TELEHEALTH_ID,
                        "Jefferson Video Visit — Spine"));
        put(
                bundle,
                practitionerRole(
                        "mock-role-lee",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Primary Care Physician",
                        "Internal Medicine",
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care"));
        PractitionerRole rivera = practitionerRole(
                "mock-role-rivera",
                DemoPersonaFixtures.PRAC_RIVERA_ID,
                "Physical Therapist",
                "Physical Therapy",
                DemoPersonaFixtures.LOC_PT_ID,
                "Moss-Magee Spine PT");
        rivera.addLocation(ref("Location", DemoPersonaFixtures.LOC_PT_CHESTNUT_ID, "Moss-Magee PT — Chestnut St"));
        put(bundle, rivera);
        put(
                bundle,
                practitionerRole(
                        "mock-role-nair",
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Pain Specialist",
                        "Pain Management",
                        DemoPersonaFixtures.LOC_PAIN_ID,
                        "Jefferson Pain Center"));
        put(
                bundle,
                practitionerRole(
                        "mock-role-grant",
                        DemoPersonaFixtures.PRAC_GRANT_ID,
                        "Ophthalmic Surgeon",
                        "Ophthalmology",
                        DemoPersonaFixtures.LOC_EYE_OR_ID,
                        "Wills Eye Surgery Center"));
    }

    private static void addElenaAppointments(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String elenaId = DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID;
        String elenaName = DemoPersonaFixtures.MOCK_PATIENT_NAME;

        put(
                bundle,
                appointment(
                        "mock-appt-elena-md",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Spine Consultation",
                        "Orthopedic Spine",
                        "Follow-up & imaging review",
                        "Follow-up & imaging review",
                        null,
                        at(baseDate, 5, 10, 30, zone),
                        30,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic"));

        put(
                bundle,
                appointment(
                        "mock-appt-elena-pa",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Spine Telehealth Follow-Up",
                        "Orthopedic Spine",
                        "Care plan & recovery check-in",
                        "Video Visit",
                        "VIDEO",
                        at(baseDate, 14, 14, 0, zone),
                        30,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_PATEL_ID,
                        "Maya Patel, PA-C",
                        DemoPersonaFixtures.LOC_TELEHEALTH_ID,
                        "Jefferson Video Visit — Spine"));

        put(
                bundle,
                appointment(
                        "mock-appt-elena-pcp",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Primary Care",
                        "Internal Medicine",
                        "Annual physical",
                        "Routine Visit",
                        null,
                        at(baseDate, 3, 9, 0, zone),
                        30,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care"));

        put(
                bundle,
                appointment(
                        "mock-appt-elena-pt",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Spine Physical Therapy",
                        "Physical Therapy",
                        "Spine PT Session",
                        "Therapy Session",
                        null,
                        at(baseDate, 6, 11, 0, zone),
                        45,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_RIVERA_ID,
                        "Alex Rivera, PT, DPT",
                        DemoPersonaFixtures.LOC_PT_ID,
                        "Moss-Magee Spine PT"));

        put(
                bundle,
                appointment(
                        "mock-appt-elena-pt-2",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Physical Therapy",
                        "Physical Therapy",
                        "Lumbar Stabilization & Core",
                        "Therapy Session",
                        null,
                        at(baseDate, 13, 10, 30, zone),
                        45,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_RIVERA_ID,
                        "Alex Rivera, PT, DPT",
                        DemoPersonaFixtures.LOC_PT_CHESTNUT_ID,
                        "Moss-Magee PT — Chestnut St"));

        int[] pastOffsets = {-4, -8, -12, -16, -21, -25, -30, -35, -42, -49, -56, -63};
        String[] pastModalities = {
            "McKenzie Extension & Core",
            "Lumbar Stabilization",
            "Manual Therapy & Traction",
            "Nerve Gliding & Mobility",
            "Core Endurance & Posture",
            "Hip Mobility & Stabilization",
            "McKenzie Extension Progression",
            "Soft Tissue & Manual Therapy",
            "Functional Gait & Balance",
            "Lumbar Stabilization & Core",
            "Thoracic & Lumbar Mobility",
            "Initial PT Evaluation & Home Program"
        };
        for (int i = 0; i < pastOffsets.length; i++) {
            boolean useChestnut = (i % 2) == 1;
            String locId = useChestnut ? DemoPersonaFixtures.LOC_PT_CHESTNUT_ID : DemoPersonaFixtures.LOC_PT_ID;
            String locDisplay = useChestnut ? "Moss-Magee PT — Chestnut St" : "Moss-Magee Spine PT";
            String id = String.format("mock-appt-elena-pt-past-%02d", i + 1);
            put(
                    bundle,
                    appointment(
                            id,
                            Appointment.AppointmentStatus.FULFILLED,
                            "appointment",
                            "Appointment",
                            "Physical Therapy",
                            "Physical Therapy",
                            pastModalities[i],
                            "Therapy Session",
                            null,
                            at(baseDate, pastOffsets[i], 10 + (i % 3), 0, zone),
                            45,
                            elenaId,
                            elenaName,
                            DemoPersonaFixtures.PRAC_RIVERA_ID,
                            "Alex Rivera, PT, DPT",
                            locId,
                            locDisplay));
        }

        put(
                bundle,
                appointment(
                        "mock-appt-elena-pain",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Pain Management",
                        "Pain Management",
                        "Injection follow-up",
                        "Follow-up Visit",
                        null,
                        at(baseDate, 9, 13, 30, zone),
                        30,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Dr. Priya Nair, MD",
                        DemoPersonaFixtures.LOC_PAIN_ID,
                        "Jefferson Pain Center"));

        put(
                bundle,
                appointment(
                        "mock-appt-elena-cancelled",
                        Appointment.AppointmentStatus.CANCELLED,
                        "appointment",
                        "Appointment",
                        "Spine Consultation",
                        "Orthopedic Spine",
                        "Cancelled spine follow-up",
                        "Follow-up Visit",
                        null,
                        at(baseDate, 8, 10, 0, zone),
                        30,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic"));

        put(
                bundle,
                appointment(
                        "mock-surg-elena-eye",
                        Appointment.AppointmentStatus.BOOKED,
                        "surgery",
                        "Surgery",
                        "Ophthalmology",
                        "Ophthalmology",
                        "Cataract Extraction",
                        "Outpatient Procedure",
                        null,
                        at(baseDate, 20, 8, 0, zone),
                        60,
                        elenaId,
                        elenaName,
                        DemoPersonaFixtures.PRAC_GRANT_ID,
                        "Dr. Samuel Grant, MD",
                        DemoPersonaFixtures.LOC_EYE_OR_ID,
                        "Wills Eye Surgery Center"));
    }

    private static void addJordanAppointments(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        put(
                bundle,
                appointment(
                        "mock-appt-jordan-pcp",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Primary Care",
                        "Internal Medicine",
                        "Annual wellness visit",
                        "Routine Visit",
                        null,
                        at(baseDate, 4, 9, 30, zone),
                        30,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME,
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care"));
    }

    private static void addRobertAppointments(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String robertId = DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID;
        String robertName = DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME;

        put(
                bundle,
                appointment(
                        "mock-surg-robert-spine",
                        Appointment.AppointmentStatus.BOOKED,
                        "surgery",
                        "Surgery",
                        "Spine Surgery",
                        "Orthopedic Spine",
                        "Lumbar Laminectomy & Fusion",
                        "Scheduled Surgery",
                        null,
                        at(baseDate, 18, 7, 30, zone),
                        150,
                        robertId,
                        robertName,
                        DemoPersonaFixtures.PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        DemoPersonaFixtures.LOC_SPINE_OR_ID,
                        "Jefferson Spine OR"));

        put(
                bundle,
                appointment(
                        "mock-surg-robert-eye",
                        Appointment.AppointmentStatus.BOOKED,
                        "surgery",
                        "Surgery",
                        "Ophthalmology",
                        "Ophthalmology",
                        "Cataract Extraction",
                        "Outpatient Procedure",
                        null,
                        at(baseDate, 25, 8, 30, zone),
                        60,
                        robertId,
                        robertName,
                        DemoPersonaFixtures.PRAC_GRANT_ID,
                        "Dr. Samuel Grant, MD",
                        DemoPersonaFixtures.LOC_EYE_OR_ID,
                        "Wills Eye Surgery Center"));

        put(
                bundle,
                appointment(
                        "mock-appt-robert-preop",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Pre-Op Spine Clinic Visit",
                        "Orthopedic Spine",
                        "Pre-Op Spine Clinic Visit",
                        "Pre-Op Visit",
                        null,
                        at(baseDate, 7, 9, 0, zone),
                        45,
                        robertId,
                        robertName,
                        DemoPersonaFixtures.PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic"));

        put(
                bundle,
                appointment(
                        "mock-appt-robert-pt",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Spine Physical Therapy",
                        "Physical Therapy",
                        "Moss-Magee Spine PT session",
                        "Therapy Session",
                        null,
                        at(baseDate, 10, 11, 0, zone),
                        45,
                        robertId,
                        robertName,
                        DemoPersonaFixtures.PRAC_RIVERA_ID,
                        "Alex Rivera, PT, DPT",
                        DemoPersonaFixtures.LOC_PT_ID,
                        "Moss-Magee Spine PT"));

        put(
                bundle,
                appointment(
                        "mock-appt-robert-pcp",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Primary Care",
                        "Internal Medicine",
                        "Primary Care clearance visit",
                        "Medical Clearance",
                        null,
                        at(baseDate, 11, 14, 0, zone),
                        30,
                        robertId,
                        robertName,
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care"));
    }

    private static void addMayaAppointments(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String mayaId = DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID;
        String mayaName = DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME;

        put(
                bundle,
                appointment(
                        "mock-appt-maya-md",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Spine Consultation",
                        "Orthopedic Spine",
                        "Initial lumbar evaluation",
                        "Office Visit",
                        null,
                        at(baseDate, 8, 10, 0, zone),
                        30,
                        mayaId,
                        mayaName,
                        DemoPersonaFixtures.PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        DemoPersonaFixtures.LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic"));

        put(
                bundle,
                appointment(
                        "mock-appt-maya-pcp",
                        Appointment.AppointmentStatus.BOOKED,
                        "appointment",
                        "Appointment",
                        "Primary Care",
                        "Internal Medicine",
                        "Routine follow-up",
                        "Routine Visit",
                        null,
                        at(baseDate, 4, 11, 0, zone),
                        30,
                        mayaId,
                        mayaName,
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        DemoPersonaFixtures.LOC_PCP_ID,
                        "Jefferson Primary Care"));
    }

    private static void addJordanReferrals(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String jordanId = DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID;
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-spine-old",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.ACTIVE,
                        at(baseDate, -14, 10, 0, zone),
                        "Consultation",
                        "Lumbar Spine Evaluation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Jefferson Spine Clinic",
                        "Back and leg symptoms"));
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-spine-new",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.ACTIVE,
                        at(baseDate, -4, 11, 30, zone),
                        "Referral",
                        "Neurosurgery Spine Consultation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Jefferson Spine Clinic — Dr. Marcus Thorne, MD",
                        "Cervical radiculopathy evaluation"));
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-pt",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.ACTIVE,
                        at(baseDate, -1, 9, 15, zone),
                        "Physical Therapy",
                        "Moss-Magee Spine PT Evaluation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Moss-Magee Spine PT",
                        "Outpatient therapy referral"));
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-completed",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.COMPLETED,
                        at(baseDate, -30, 15, 0, zone),
                        "Referral",
                        "Lumbar Spine Consultation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Jefferson Spine Clinic",
                        "Completed prior evaluation"));
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-pain-active",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.ACTIVE,
                        at(baseDate, -2, 14, 0, zone),
                        "Pain Management",
                        "Pain Management Consultation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Jefferson Pain Center",
                        "Lumbar radicular pain management evaluation"));
        put(
                bundle,
                serviceRequest(
                        "mock-ref-jordan-pain-completed",
                        jordanId,
                        ServiceRequest.ServiceRequestStatus.COMPLETED,
                        at(baseDate, -28, 10, 30, zone),
                        "Pain Management",
                        "Pain Management Evaluation",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD",
                        "Jefferson Pain Center",
                        "Prior pain management consultation"));
    }

    private static void addElenaClinicalRecords(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String elenaId = DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID;
        put(
                bundle,
                medication(
                        "mock-med-elena-gabapentin",
                        elenaId,
                        "Gabapentin 300 mg oral capsule",
                        MedicationRequest.MedicationRequestStatus.ACTIVE,
                        at(baseDate, -14, 10, 0, zone),
                        "Take 1 capsule by mouth three times daily for nerve pain.",
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Dr. Priya Nair, MD"));
        put(
                bundle,
                medication(
                        "mock-med-elena-meloxicam",
                        elenaId,
                        "Meloxicam 15 mg oral tablet",
                        MedicationRequest.MedicationRequestStatus.ACTIVE,
                        at(baseDate, -30, 11, 15, zone),
                        "Take 1 tablet by mouth once daily with food.",
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Dr. Priya Nair, MD"));
        put(
                bundle,
                medication(
                        "mock-med-elena-methylprednisolone",
                        elenaId,
                        "Methylprednisolone Dosepak",
                        MedicationRequest.MedicationRequestStatus.COMPLETED,
                        at(baseDate, -60, 9, 30, zone),
                        "Take as directed on the 6-day taper pack.",
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Dr. Priya Nair, MD"));
        put(
                bundle,
                medication(
                        "mock-med-elena-cyclobenzaprine",
                        elenaId,
                        "Cyclobenzaprine 5 mg oral tablet",
                        MedicationRequest.MedicationRequestStatus.STOPPED,
                        at(baseDate, -75, 14, 0, zone),
                        "Take 1 tablet by mouth at bedtime as needed for muscle spasm.",
                        DemoPersonaFixtures.PRAC_LEE_ID,
                        "Dr. Hannah Lee, MD"));
        put(bundle, medication("mock-med-elena-apixaban", elenaId, "Apixaban (Eliquis) 5 mg oral tablet"));
        put(bundle, medication("mock-med-elena-atorvastatin", elenaId, "Atorvastatin 20 mg oral tablet"));

        put(
                bundle,
                diagnosticReport(
                        "mock-dr-elena-mri",
                        elenaId,
                        "MRI Lumbar Spine without Contrast",
                        at(baseDate, -12, 9, 0, zone),
                        "Mild L4-L5 disc bulge with lateral recess narrowing."));
        put(
                bundle,
                diagnosticReport(
                        "mock-dr-elena-cxr",
                        elenaId,
                        "Chest X-Ray 2 Views",
                        at(baseDate, -45, 11, 0, zone),
                        "Clear lungs; normal cardiomediastinal silhouette."));
        put(
                bundle,
                diagnosticReport(
                        "mock-dr-elena-lipids",
                        elenaId,
                        "Lipid Panel",
                        at(baseDate, -40, 8, 30, zone),
                        "Total cholesterol 184 mg/dL, LDL 102 mg/dL."));

        put(
                bundle,
                observation(
                        "mock-obs-elena-pain",
                        elenaId,
                        "Lower Back Pain NRS Score",
                        BigDecimal.valueOf(6),
                        "score",
                        at(baseDate, -2, 10, 0, zone)));
        put(
                bundle,
                observation(
                        "mock-obs-elena-hba1c",
                        elenaId,
                        "Hemoglobin A1c",
                        BigDecimal.valueOf(5.8),
                        "%",
                        at(baseDate, -40, 8, 30, zone)));
        put(
                bundle,
                observationText(
                        "mock-obs-elena-bp", elenaId, "Blood Pressure", "124/78 mmHg", at(baseDate, -2, 10, 0, zone)));

        put(
                bundle,
                procedure(
                        "mock-proc-elena-mbb",
                        elenaId,
                        "Diagnostic L4\u2013L5 Medial Branch Block",
                        at(baseDate, -45, 10, 30, zone),
                        DemoPersonaFixtures.PRAC_NAIR_ID,
                        "Dr. Priya Nair, MD",
                        DemoPersonaFixtures.LOC_PAIN_ID,
                        "Jefferson Pain Center"));
        put(
                bundle,
                procedure(
                        "mock-proc-elena-esi",
                        elenaId,
                        "Lumbar Epidural Steroid Injection",
                        at(baseDate, -90, 10, 0, zone)));
        put(
                bundle,
                procedure(
                        "mock-proc-elena-colonoscopy",
                        elenaId,
                        "Screening Colonoscopy",
                        at(baseDate, -180, 9, 0, zone)));
    }

    private static void addJordanClinicalRecords(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String jordanId = DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID;
        put(bundle, medication("mock-med-jordan-naproxen", jordanId, "Naproxen 500 mg oral tablet"));
        put(bundle, medication("mock-med-jordan-lisinopril", jordanId, "Lisinopril 10 mg oral tablet"));

        put(
                bundle,
                diagnosticReport(
                        "mock-dr-jordan-xray",
                        jordanId,
                        "Cervical and Lumbar Spine X-Ray",
                        at(baseDate, -16, 13, 0, zone),
                        "Mild C5-C6 degenerative disc space narrowing."));
        put(
                bundle,
                diagnosticReport(
                        "mock-dr-jordan-cbc",
                        jordanId,
                        "Complete Blood Count",
                        at(baseDate, -20, 8, 0, zone),
                        "Within reference intervals."));

        put(
                bundle,
                observation(
                        "mock-obs-jordan-pain",
                        jordanId,
                        "Neck and Arm Pain NRS Score",
                        BigDecimal.valueOf(5),
                        "score",
                        at(baseDate, -4, 11, 0, zone)));
        put(
                bundle,
                observation(
                        "mock-obs-jordan-bmi",
                        jordanId,
                        "Body Mass Index",
                        BigDecimal.valueOf(26.4),
                        "kg/m2",
                        at(baseDate, -20, 8, 0, zone)));

        put(
                bundle,
                procedure(
                        "mock-proc-jordan-pt-eval",
                        jordanId,
                        "Physical Therapy Evaluation",
                        at(baseDate, -25, 14, 0, zone)));
    }

    private static void addRobertClinicalRecords(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String robertId = DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID;
        // Anticoagulant seeded strictly for chart realism; never auto-computed into clinical holds
        put(bundle, medication("mock-med-robert-clopidogrel", robertId, "Clopidogrel 75 mg oral tablet"));
        put(bundle, medication("mock-med-robert-gabapentin", robertId, "Gabapentin 300 mg oral capsule"));
        put(bundle, medication("mock-med-robert-metformin", robertId, "Metformin 500 mg oral tablet"));

        put(
                bundle,
                diagnosticReport(
                        "mock-dr-robert-mri",
                        robertId,
                        "MRI Lumbar Spine without Contrast",
                        at(baseDate, -18, 9, 30, zone),
                        "Severe L4-L5 central canal stenosis with grade 1 spondylolisthesis."));
        put(
                bundle,
                diagnosticReport(
                        "mock-dr-robert-labs",
                        robertId,
                        "Pre-Op CBC and CMP",
                        at(baseDate, -5, 8, 0, zone),
                        "Baseline pre-op laboratory panel complete."));
        put(
                bundle,
                diagnosticReport(
                        "mock-dr-robert-ekg",
                        robertId,
                        "12-Lead EKG",
                        at(baseDate, -5, 9, 0, zone),
                        "Normal sinus rhythm at 68 bpm."));

        put(
                bundle,
                observationText(
                        "mock-obs-robert-vitals",
                        robertId,
                        "Vitals (Blood Pressure / Heart Rate)",
                        "128/80 mmHg · 68 bpm",
                        at(baseDate, -5, 8, 45, zone)));
        put(
                bundle,
                observation(
                        "mock-obs-robert-hba1c",
                        robertId,
                        "Hemoglobin A1c",
                        BigDecimal.valueOf(6.6),
                        "%",
                        at(baseDate, -5, 8, 0, zone)));
        put(
                bundle,
                observation(
                        "mock-obs-robert-pain",
                        robertId,
                        "Lower Back Pain NRS Score",
                        BigDecimal.valueOf(7),
                        "score",
                        at(baseDate, -5, 8, 45, zone)));

        put(
                bundle,
                procedure(
                        "mock-proc-robert-discogram",
                        robertId,
                        "Diagnostic Lumbar Discogram",
                        at(baseDate, -60, 10, 0, zone)));
        put(
                bundle,
                procedure("mock-proc-robert-appendectomy", robertId, "Appendectomy", at(baseDate, -365, 9, 0, zone)));
    }

    private static void addMayaClinicalRecords(Bundle bundle, LocalDate baseDate, ZoneId zone) {
        String mayaId = DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID;
        put(bundle, medication("mock-med-maya-vitamind", mayaId, "Vitamin D3 1000 IU oral capsule"));
        put(bundle, medication("mock-med-maya-cetirizine", mayaId, "Cetirizine 10 mg oral tablet"));

        put(
                bundle,
                diagnosticReport(
                        "mock-dr-maya-xray",
                        mayaId,
                        "Lumbar Spine X-Ray 2 Views",
                        at(baseDate, -10, 9, 30, zone),
                        "Mild disc space narrowing at L5-S1; alignment preserved."));

        put(
                bundle,
                observation(
                        "mock-obs-maya-pain",
                        mayaId,
                        "Lower Back Pain NRS Score",
                        BigDecimal.valueOf(4),
                        "score",
                        at(baseDate, -3, 14, 0, zone)));

        put(
                bundle,
                procedure(
                        "mock-proc-maya-ecg", mayaId, "Screening Electrocardiogram", at(baseDate, -120, 10, 0, zone)));
    }

    private static void put(Bundle bundle, Resource resource) {
        String id = resource.getIdElement().getIdPart();
        Bundle.BundleEntryComponent entry = bundle.addEntry();
        entry.setResource(resource);
        entry.getRequest().setMethod(Bundle.HTTPVerb.PUT).setUrl(resource.fhirType() + "/" + id);
    }

    private static Instant at(LocalDate baseDate, int dayOffset, int hour, int minute, ZoneId zone) {
        return ZonedDateTime.of(baseDate.plusDays(dayOffset), LocalTime.of(hour, minute), zone)
                .toInstant();
    }

    private static Reference ref(String resourceType, String id, @Nullable String display) {
        Reference reference = new Reference(resourceType + "/" + id);
        if (display != null && !display.isBlank()) {
            reference.setDisplay(display);
        }
        return reference;
    }

    private static CodeableConcept concept(String text) {
        return new CodeableConcept().setText(text);
    }

    private static Location location(
            String id,
            String name,
            @Nullable String line1,
            @Nullable String line2,
            @Nullable String city,
            @Nullable String state,
            @Nullable String postalCode,
            String phone,
            boolean virtual) {
        Location loc = new Location();
        loc.setId(id);
        loc.setName(name);
        if (line1 != null) {
            Address address = new Address();
            address.getLine().add(new StringType(line1));
            if (line2 != null) {
                address.getLine().add(new StringType(line2));
            }
            if (city != null) {
                address.setCity(city);
            }
            if (state != null) {
                address.setState(state);
            }
            if (postalCode != null) {
                address.setPostalCode(postalCode);
            }
            loc.setAddress(address);
        }
        loc.addTelecom(new ContactPoint()
                .setSystem(ContactPoint.ContactPointSystem.PHONE)
                .setValue(phone));
        if (virtual) {
            loc.setPhysicalType(new CodeableConcept()
                    .addCoding(new Coding(LOCATION_PHYSICAL_TYPE_SYSTEM, "vi", "Virtual"))
                    .setText("Virtual"));
        }
        return loc;
    }

    private static Practitioner practitioner(
            String id, String displayText, String family, String given, String qualification) {
        Practitioner prac = new Practitioner();
        prac.setId(id);
        prac.addName(new HumanName()
                .setUse(HumanName.NameUse.OFFICIAL)
                .setText(displayText)
                .setFamily(family)
                .addGiven(given));
        prac.addQualification(new Practitioner.PractitionerQualificationComponent(concept(qualification)));
        return prac;
    }

    private static Patient patient(String id, String mrn, String displayText, String family, String given) {
        Patient patient = new Patient();
        patient.setId(id);
        patient.addIdentifier(new Identifier()
                .setUse(Identifier.IdentifierUse.USUAL)
                .setSystem(DemoPersonaFixtures.MOCK_MRN_SYSTEM)
                .setValue(mrn)
                .setType(new CodeableConcept()
                        .addCoding(new Coding(IDENTIFIER_TYPE_SYSTEM, "MR", "Medical Record Number"))
                        .setText("MRN")));
        patient.addName(new HumanName()
                .setUse(HumanName.NameUse.OFFICIAL)
                .setText(displayText)
                .setFamily(family)
                .addGiven(given));
        return patient;
    }

    private static PractitionerRole practitionerRole(
            String id,
            String practitionerId,
            String roleText,
            String specialtyText,
            String locationId,
            String locationDisplay) {
        PractitionerRole role = new PractitionerRole();
        role.setId(id);
        role.setPractitioner(ref("Practitioner", practitionerId, null));
        role.addCode(concept(roleText));
        role.addSpecialty(concept(specialtyText));
        role.addLocation(ref("Location", locationId, locationDisplay));
        return role;
    }

    private static Appointment appointment(
            String id,
            Appointment.AppointmentStatus status,
            String serviceCategoryCode,
            String serviceCategoryDisplay,
            String serviceTypeText,
            String specialtyText,
            String description,
            String appointmentTypeText,
            @Nullable String appointmentTypeCode,
            Instant start,
            int durationMinutes,
            String patientId,
            String patientName,
            String practitionerId,
            String practitionerDisplay,
            String locationId,
            String locationDisplay) {
        Appointment appt = new Appointment();
        appt.setId(id);
        appt.setStatus(status);
        appt.addServiceCategory(new CodeableConcept()
                .addCoding(new Coding(SERVICE_CATEGORY_SYSTEM, serviceCategoryCode, serviceCategoryDisplay))
                .setText(serviceCategoryDisplay));
        appt.addServiceType(concept(serviceTypeText));
        appt.addSpecialty(concept(specialtyText));
        CodeableConcept typeConcept = concept(appointmentTypeText);
        if (appointmentTypeCode != null) {
            typeConcept.addCoding(new Coding(APPOINTMENT_TYPE_SYSTEM, appointmentTypeCode, appointmentTypeText));
        }
        appt.setAppointmentType(typeConcept);
        appt.setDescription(description);
        appt.setStart(Date.from(start));
        appt.setEnd(Date.from(start.plusSeconds(durationMinutes * 60L)));
        appt.addParticipant(new Appointment.AppointmentParticipantComponent()
                .setActor(ref("Patient", patientId, patientName))
                .setStatus(Appointment.ParticipationStatus.ACCEPTED));
        appt.addParticipant(new Appointment.AppointmentParticipantComponent()
                .setActor(ref("Practitioner", practitionerId, practitionerDisplay))
                .setStatus(Appointment.ParticipationStatus.ACCEPTED));
        appt.addParticipant(new Appointment.AppointmentParticipantComponent()
                .setActor(ref("Location", locationId, locationDisplay))
                .setStatus(Appointment.ParticipationStatus.ACCEPTED));
        return appt;
    }

    private static ServiceRequest serviceRequest(
            String id,
            String patientId,
            ServiceRequest.ServiceRequestStatus status,
            Instant authoredOn,
            String categoryText,
            String codeText,
            String requesterId,
            String requesterDisplay,
            String performerDisplay,
            String reasonText) {
        ServiceRequest request = new ServiceRequest();
        request.setId(id);
        request.setStatus(status);
        request.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        request.setSubject(ref("Patient", patientId, null));
        request.setAuthoredOn(Date.from(authoredOn));
        request.addCategory(concept(categoryText));
        request.setCode(concept(codeText));
        request.setRequester(ref("Practitioner", requesterId, requesterDisplay));
        request.addPerformer(new Reference().setDisplay(performerDisplay));
        request.addReasonCode(concept(reasonText));
        return request;
    }

    private static MedicationRequest medication(String id, String patientId, String medicationText) {
        return medication(
                id,
                patientId,
                medicationText,
                MedicationRequest.MedicationRequestStatus.ACTIVE,
                null,
                null,
                null,
                null);
    }

    private static MedicationRequest medication(
            String id,
            String patientId,
            String medicationText,
            MedicationRequest.MedicationRequestStatus status,
            @Nullable Instant authoredOn,
            @Nullable String dosageInstruction,
            @Nullable String requesterId,
            @Nullable String requesterDisplay) {
        MedicationRequest request = new MedicationRequest();
        request.setId(id);
        request.setStatus(status);
        request.setIntent(MedicationRequest.MedicationRequestIntent.ORDER);
        request.addCategory(new CodeableConcept()
                .addCoding(new Coding(MEDICATION_REQUEST_CATEGORY_SYSTEM, "community", "Community"))
                .setText("Community"));
        request.setMedication(concept(medicationText));
        request.setSubject(ref("Patient", patientId, null));
        if (authoredOn != null) {
            request.setAuthoredOn(Date.from(authoredOn));
        }
        if (dosageInstruction != null && !dosageInstruction.isBlank()) {
            request.addDosageInstruction(
                    new Dosage().setPatientInstruction(dosageInstruction).setText(dosageInstruction));
        }
        if (requesterId != null && !requesterId.isBlank()) {
            request.setRequester(ref("Practitioner", requesterId, requesterDisplay));
        } else if (requesterDisplay != null && !requesterDisplay.isBlank()) {
            request.setRequester(new Reference().setDisplay(requesterDisplay));
        }
        return request;
    }

    private static DiagnosticReport diagnosticReport(
            String id, String patientId, String codeText, Instant effective, String conclusion) {
        DiagnosticReport report = new DiagnosticReport();
        report.setId(id);
        report.setStatus(DiagnosticReport.DiagnosticReportStatus.FINAL);
        report.setCode(concept(codeText));
        report.setSubject(ref("Patient", patientId, null));
        report.setIssued(Date.from(effective));
        report.setConclusion(conclusion);
        return report;
    }

    private static Observation observation(
            String id, String patientId, String codeText, BigDecimal value, String unit, Instant effective) {
        Observation obs = new Observation();
        obs.setId(id);
        obs.setStatus(Observation.ObservationStatus.FINAL);
        obs.setCode(concept(codeText));
        obs.setSubject(ref("Patient", patientId, null));
        obs.setIssued(Date.from(effective));
        obs.setValue(new Quantity().setValue(value).setUnit(unit).setSystem(UCUM_SYSTEM));
        return obs;
    }

    private static Observation observationText(
            String id, String patientId, String codeText, String valueText, Instant effective) {
        Observation obs = new Observation();
        obs.setId(id);
        obs.setStatus(Observation.ObservationStatus.FINAL);
        obs.setCode(concept(codeText));
        obs.setSubject(ref("Patient", patientId, null));
        obs.setIssued(Date.from(effective));
        obs.setValue(new StringType(valueText));
        return obs;
    }

    private static Procedure procedure(String id, String patientId, String codeText, Instant performed) {
        return procedure(id, patientId, codeText, performed, null, null, null, null);
    }

    private static Procedure procedure(
            String id,
            String patientId,
            String codeText,
            Instant performed,
            @Nullable String practitionerId,
            @Nullable String practitionerDisplay,
            @Nullable String locationId,
            @Nullable String locationDisplay) {
        Procedure proc = new Procedure();
        proc.setId(id);
        proc.setStatus(Procedure.ProcedureStatus.COMPLETED);
        proc.setCode(concept(codeText));
        proc.setSubject(ref("Patient", patientId, null));
        proc.setPerformed(new org.hl7.fhir.r4.model.DateTimeType(Date.from(performed)));
        if (practitionerId != null) {
            proc.addPerformer(new Procedure.ProcedurePerformerComponent()
                    .setActor(ref("Practitioner", practitionerId, practitionerDisplay)));
        }
        if (locationId != null) {
            proc.setLocation(ref("Location", locationId, locationDisplay));
        }
        return proc;
    }
}
