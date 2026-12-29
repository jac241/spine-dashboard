package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PhysicalTherapyVisitClassifier} covering generic outpatient PT matching without
 * {@code "Spine"}, exact ID overrides, higher-precedence OT/PM&amp;R exclusions, word-boundary
 * protection against false positives, referrals, and telehealth detection.
 */
class PhysicalTherapyVisitClassifierTest {

    private final PhysicalTherapyVisitClassifier classifier =
            new PhysicalTherapyVisitClassifier(PhysicalTherapyProperties.defaults());

    @Test
    void matchesGenericOutpatientPtWithoutSpineKeyword() {
        FhirAppointmentSummary byDepartment = appointment(
                "pt-1",
                List.of("Rehab Visit"),
                List.of(),
                "p1",
                "Alex Rivera",
                "loc-pt",
                "Moss-Magee Center City",
                "Knee mobility session",
                null,
                false);
        assertThat(classifier.isPhysicalTherapyAppointment(byDepartment, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byServiceType = appointment(
                "pt-2",
                List.of("Physical Therapy Evaluation"),
                List.of(),
                "p2",
                "Clinician",
                "loc-2",
                "Main Building",
                "Outpatient eval",
                null,
                false);
        assertThat(classifier.isPhysicalTherapyAppointment(byServiceType, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byRoleSpecialty = appointment(
                "pt-3",
                List.of("Follow-up"),
                List.of(),
                "p3",
                "Clinician",
                "loc-3",
                "Suite 200",
                "Session",
                null,
                false);
        FhirPractitionerRoleDetails role = new FhirPractitionerRoleDetails(
                "r-pt", "p3", List.of("Physical Therapist"), List.of("PT"), List.of(), List.of());
        assertThat(classifier.isPhysicalTherapyAppointment(byRoleSpecialty, null, List.of(role), null))
                .isTrue();

        FhirReferralSummary genericRef = new FhirReferralSummary(
                "ref-pt",
                "active",
                Instant.parse("2026-12-10T12:00:00Z"),
                "Dr. Lee",
                List.of("Referral"),
                List.of("Outpatient Physiotherapy"),
                List.of("Community Rehab"),
                "Gait training");
        assertThat(classifier.isPhysicalTherapyReferral(genericRef)).isTrue();
    }

    @Test
    void exclusionsTakePrecedenceOverPtKeywordsAndExactIdOverrides() {
        PhysicalTherapyProperties customProps = new PhysicalTherapyProperties(
                180,
                5,
                "1-800-JEFF-NOW",
                "18005333669",
                new PhysicalTherapyProperties.Classification(
                        List.of("Physical Therapy", "PT", "Moss-Magee"),
                        List.of("loc-override-pt"),
                        List.of("Physical Therapy", "PT"),
                        List.of("Physical Therapy", "PT"),
                        List.of("prac-override-pt"),
                        List.of(),
                        List.of("Physical Therapy", "PT", "Moss-Magee", "Physiotherapy"),
                        List.of("Occupational Therapy", "OT", "Physical Medicine", "PM&R"),
                        List.of("Telehealth", "Video", "Virtual", "Telemedicine")));
        PhysicalTherapyVisitClassifier customClassifier = new PhysicalTherapyVisitClassifier(customProps);

        FhirAppointmentSummary occupationalTherapy = appointment(
                "ot-1",
                List.of("Physical Therapy"),
                List.of("PT"),
                "prac-override-pt",
                "Therapist",
                "loc-override-pt",
                "Moss-Magee Occupational Therapy",
                "Hand rehab",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(
                        occupationalTherapy,
                        new FhirPractitionerDetails("prac-override-pt", "Therapist", List.of()),
                        List.of(),
                        null))
                .isFalse();

        FhirAppointmentSummary otAbbrev = appointment(
                "ot-2",
                List.of("Rehab"),
                List.of("OT"),
                "p1",
                "Therapist",
                "loc-1",
                "Moss-Magee Rehab",
                "PT/OT session",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(otAbbrev, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary physicalMedicine = appointment(
                "pmr-1",
                List.of("Physical Therapy"),
                List.of("Physical Medicine and Rehabilitation"),
                "p1",
                "Dr. Physiatry",
                "loc-1",
                "Moss-Magee Clinic",
                "Consult",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(physicalMedicine, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary pmrAbbrev = appointment(
                "pmr-2",
                List.of("PT"),
                List.of("PM&R"),
                "p1",
                "Dr. Physiatry",
                "loc-1",
                "Jefferson Rehab",
                "PM&R evaluation",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(pmrAbbrev, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary lateLocationExcluded = appointment(
                "ot-late",
                List.of("Physical Therapy"),
                List.of(),
                "p1",
                "Therapist",
                "loc-ot",
                "Building A",
                "Therapy Session",
                null,
                false);
        FhirLocationDetails otLocation = new FhirLocationDetails(
                "loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", "1513 Race St", null, false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(lateLocationExcluded, null, List.of(), otLocation))
                .isFalse();

        FhirReferralSummary pmrReferral = new FhirReferralSummary(
                "ref-pmr",
                "active",
                Instant.parse("2026-12-12T12:00:00Z"),
                "Dr. Lee",
                List.of("Referral"),
                List.of("PM&R and Physical Therapy Consult"),
                List.of("Moss-Magee"),
                null);
        assertThat(customClassifier.isPhysicalTherapyReferral(pmrReferral)).isFalse();

        for (String extraPmrTerm : List.of("PMR", "Physiatry")) {
            FhirAppointmentSummary extraPmrVisit = appointment(
                    "pmr-extra-" + extraPmrTerm,
                    List.of("Physical Therapy"),
                    List.of("PT"),
                    "p1",
                    "Dr. Physiatry",
                    "loc-1",
                    "Moss-Magee " + extraPmrTerm,
                    "Injection evaluation",
                    null,
                    false);
            assertThat(classifier.isPhysicalTherapyAppointment(extraPmrVisit, null, List.of(), null))
                    .as("PT classifier must exclude %s", extraPmrTerm)
                    .isFalse();

            FhirReferralSummary extraPmrReferral = new FhirReferralSummary(
                    "ref-pmr-extra-" + extraPmrTerm,
                    "active",
                    Instant.parse("2026-12-12T12:00:00Z"),
                    "Dr. Lee",
                    List.of("Referral"),
                    List.of("Physical Therapy and " + extraPmrTerm + " Consult"),
                    List.of("Moss-Magee"),
                    null);
            assertThat(classifier.isPhysicalTherapyReferral(extraPmrReferral))
                    .as("PT classifier must exclude referral containing %s", extraPmrTerm)
                    .isFalse();
        }

        // Exact ID overrides still match when no exclusion is present
        FhirAppointmentSummary byLocationId = appointment(
                "id-1",
                List.of("General Visit"),
                List.of(),
                "other-prac",
                "Therapist",
                "loc-override-pt",
                "Suite 10",
                "Mobility check",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(byLocationId, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byPractitionerId = appointment(
                "id-2",
                List.of("General Visit"),
                List.of(),
                "prac-override-pt",
                "Therapist",
                "other-loc",
                "Suite 20",
                "Mobility check",
                null,
                false);
        assertThat(customClassifier.isPhysicalTherapyAppointment(byPractitionerId, null, List.of(), null))
                .isTrue();
    }

    @Test
    void shortTokensUseWordBoundariesWithoutFalsePositives() {
        FhirAppointmentSummary totalAndOtherWords = appointment(
                "wb-1",
                List.of("Physical Therapy"),
                List.of("PT"),
                "p1",
                "Alex Rivera, DPT",
                "loc-pt",
                "Moss-Magee Total Rehab",
                "Other exercises — Optometry building Department",
                null,
                false);
        assertThat(classifier.isPhysicalTherapyAppointment(totalAndOtherWords, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary optometryNotPt = appointment(
                "wb-2",
                List.of("Optometry"),
                List.of("Vision"),
                "p-eye",
                "Dr. Script",
                "loc-eye",
                "Wills Eye Department",
                "Total vision exam",
                null,
                false);
        assertThat(classifier.isPhysicalTherapyAppointment(optometryNotPt, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary primaryCareNotPt = appointment(
                "wb-3",
                List.of("Primary Care"),
                List.of("Internal Medicine"),
                "p-lee",
                "Dr. Hannah Lee, MD",
                "loc-pcp",
                "Jefferson Primary Care",
                "Annual physical",
                null,
                false);
        assertThat(classifier.isPhysicalTherapyAppointment(primaryCareNotPt, null, List.of(), null))
                .isFalse();
    }

    @Test
    void detectsTelehealthAndPtSpecialtyLabels() {
        FhirAppointmentSummary videoPt = appointment(
                "th-1",
                List.of("Physical Therapy"),
                List.of(),
                "p1",
                "Alex Rivera, DPT",
                "loc-v",
                "Moss-Magee PT",
                "Virtual Home Exercise Check-In",
                "Video Visit",
                false);
        assertThat(classifier.isTelehealthVisit(videoPt, null)).isTrue();
        assertThat(classifier.matchesPhysicalTherapySpecialtyLabel("Physical Therapy"))
                .isTrue();
        assertThat(classifier.matchesPhysicalTherapySpecialtyLabel("Internal Medicine"))
                .isFalse();
    }

    private static FhirAppointmentSummary appointment(
            String id,
            List<String> serviceTypes,
            List<String> specialties,
            String practitionerId,
            String practitionerDisplay,
            String locationId,
            String locationDisplay,
            @Nullable String description,
            @Nullable String appointmentType,
            boolean virtualIndicator) {
        return new FhirAppointmentSummary(
                id,
                "booked",
                Instant.parse("2027-01-06T15:30:00Z"),
                Instant.parse("2027-01-06T16:15:00Z"),
                description,
                appointmentType,
                List.of("Appointment"),
                serviceTypes,
                specialties,
                List.of(),
                practitionerId,
                practitionerDisplay,
                locationId,
                locationDisplay,
                virtualIndicator);
    }
}
