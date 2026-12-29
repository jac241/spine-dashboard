package edu.jefferson.spine.outpatient;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SpineVisitClassifier} covering OR-match inclusions, higher-precedence
 * PT/Pain/Anesthesiology exclusions, word-boundary short tokens, surgery filtering, sandbox
 * overrides, and telehealth detection.
 */
class SpineVisitClassifierTest {

    private final SpineVisitClassifier classifier = new SpineVisitClassifier(OutpatientProperties.defaults());

    @Test
    void matchesByDepartmentSpecialtyServiceTypeAndLocationOrPractitionerRules() {
        FhirAppointmentSummary byDepartment = appointment(
                "a1",
                "booked",
                List.of("General Visit"),
                List.of(),
                "p1",
                "Dr. A",
                "loc-1",
                "Jefferson Orthopedic Spine Center",
                null,
                false);
        assertThat(classifier.isSpineAppointment(byDepartment, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byRoleSpecialty =
                appointment("a2", "booked", List.of(), List.of(), "p2", "Dr. B", "loc-2", "Main Clinic", null, false);
        FhirPractitionerRoleDetails role = new FhirPractitionerRoleDetails(
                "r1", "p2", List.of("Surgeon"), List.of("Neurosurgery"), List.of(), List.of());
        assertThat(classifier.isSpineAppointment(byRoleSpecialty, null, List.of(role), null))
                .isTrue();

        FhirAppointmentSummary byServiceType = appointment(
                "a3", "booked", List.of("Spine Follow-Up"), List.of(), "p3", "PA-C", "loc-3", "Clinic B", null, false);
        assertThat(classifier.isSpineAppointment(byServiceType, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byApptSpecialty = appointment(
                "a4", "booked", List.of(), List.of("Spinal Care"), "p4", "NP", "loc-4", "Clinic C", null, false);
        assertThat(classifier.isSpineAppointment(byApptSpecialty, null, List.of(), null))
                .isTrue();
    }

    @Test
    void exclusionsTakePrecedenceOverSpineKeywordsAcrossVisitsSurgeriesAndReferrals() {
        FhirAppointmentSummary spinePt = appointment(
                "a-pt",
                "booked",
                List.of("Spine Rehabilitation"),
                List.of("Orthopedic Spine"),
                "p-pt",
                "Alex PT",
                "loc-pt",
                "Moss-Magee Spine PT",
                "Spine PT evaluation",
                false);
        assertThat(classifier.isSpineAppointment(spinePt, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary painMgmt = appointment(
                "a-pain",
                "booked",
                List.of("Spine Injection"),
                List.of("Anesthesiology"),
                "p-pain",
                "Dr. Pain",
                "loc-pain",
                "Jefferson Spine Pain Management",
                "Pain Center visit",
                false);
        assertThat(classifier.isSpineAppointment(painMgmt, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary ptLocationFetchedLate = appointment(
                "a-pt-loc",
                "booked",
                List.of("Spine Visit"),
                List.of(),
                "p-x",
                "Provider",
                "loc-pt-2",
                "Building A",
                null,
                false);
        FhirLocationDetails ptLocation =
                new FhirLocationDetails("loc-pt-2", "Moss-Magee Physical Therapy", "123 St", "123 St", null, false);
        assertThat(classifier.isSpineAppointment(ptLocationFetchedLate, null, List.of(), ptLocation))
                .isFalse();

        FhirReferralSummary ptReferral = new FhirReferralSummary(
                "ref-pt",
                "active",
                Instant.parse("2026-12-10T12:00:00Z"),
                "Dr. PCP",
                List.of("Physical Therapy"),
                List.of("Lumbar Spine PT Evaluation"),
                List.of("Moss-Magee Spine PT"),
                null);
        assertThat(classifier.isSpineReferral(ptReferral)).isFalse();

        FhirReferralSummary painReferral = new FhirReferralSummary(
                "ref-pain",
                "active",
                Instant.parse("2026-12-11T12:00:00Z"),
                "Dr. PCP",
                List.of("Pain Management"),
                List.of("Cervical Spine Epidural"),
                List.of("Jefferson Pain Center"),
                null);
        assertThat(classifier.isSpineReferral(painReferral)).isFalse();

        for (String pmrTerm : List.of("PM&R", "PMR", "Physical Medicine", "Physiatry")) {
            FhirAppointmentSummary pmrVisit = appointment(
                    "a-pmr-" + pmrTerm,
                    "booked",
                    List.of("Spine Consultation"),
                    List.of("Orthopedic Spine"),
                    "p-pmr",
                    "Dr. Physiatry",
                    "loc-pmr",
                    "Jefferson Spine " + pmrTerm,
                    "Spine injection evaluation",
                    false);
            assertThat(classifier.isSpineAppointment(pmrVisit, null, List.of(), null))
                    .as("Spine classifier must exclude %s", pmrTerm)
                    .isFalse();

            FhirReferralSummary pmrReferral = new FhirReferralSummary(
                    "ref-pmr-" + pmrTerm,
                    "active",
                    Instant.parse("2026-12-11T12:00:00Z"),
                    "Dr. PCP",
                    List.of("Referral"),
                    List.of("Lumbar Spine " + pmrTerm + " Consult"),
                    List.of("Jefferson Spine Clinic"),
                    null);
            assertThat(classifier.isSpineReferral(pmrReferral))
                    .as("Spine classifier must exclude referral containing %s", pmrTerm)
                    .isFalse();
        }
    }

    @Test
    void shortExclusionTokenPtUsesWordBoundaryWithoutFalsePositives() {
        FhirAppointmentSummary optometryWithSpineDept = appointment(
                "a-opt",
                "booked",
                List.of("Spine Department"),
                List.of(),
                "p1",
                "Dr. Script",
                "loc-1",
                "Optometry Wing — Spine Clinic",
                "Post-prescription review",
                false);
        assertThat(classifier.isSpineAppointment(optometryWithSpineDept, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary spineWithPtWord = appointment(
                "a-pt-word",
                "booked",
                List.of("Spine Clinic"),
                List.of(),
                "p1",
                "Dr. A",
                "loc-1",
                "Spine Clinic (PT)",
                null,
                false);
        assertThat(classifier.isSpineAppointment(spineWithPtWord, null, List.of(), null))
                .isFalse();
    }

    @Test
    void rejectsNonSpineCataractSurgeryAndMatchesExplicitSandboxOverrides() {
        FhirAppointmentSummary cataract = appointment(
                "surg-cataract",
                "booked",
                List.of("Ophthalmology"),
                List.of("Ophthalmology"),
                "p-eye",
                "Dr. Vision",
                "loc-eye",
                "Wills Eye Surgery Center",
                "Cataract Extraction",
                false);
        assertThat(classifier.isSpineAppointment(cataract, null, List.of(), null))
                .isFalse();

        OutpatientProperties customProps = new OutpatientProperties(
                ZoneId.of("America/New_York"),
                "1-800-JEFF-NOW",
                "18005333669",
                new OutpatientProperties.Classification(
                        List.of("Custom Sandbox Dept"),
                        List.of("sandbox-loc-42"),
                        List.of("General Medicine"),
                        List.of(),
                        List.of("sandbox-prac-99"),
                        List.of("Dr. Sandbox"),
                        List.of("Spine"),
                        List.of("Physical Therapy", "PT"),
                        List.of("Video", "Telehealth")));
        SpineVisitClassifier customClassifier = new SpineVisitClassifier(customProps);

        FhirAppointmentSummary byPracId = appointment(
                "a-sb1",
                "booked",
                List.of(),
                List.of(),
                "sandbox-prac-99",
                "Unknown",
                "loc-other",
                "Other",
                null,
                false);
        assertThat(customClassifier.isSpineAppointment(
                        byPracId,
                        new FhirPractitionerDetails("sandbox-prac-99", "Test MD", List.of()),
                        List.of(),
                        null))
                .isTrue();

        FhirAppointmentSummary byLocId = appointment(
                "a-sb2", "booked", List.of(), List.of(), "other-prac", "Other", "sandbox-loc-42", "Other", null, false);
        assertThat(customClassifier.isSpineAppointment(byLocId, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary unmatched = appointment(
                "a-sb3", "booked", List.of(), List.of(), "other-prac", "Other", "other-loc", "Unrelated", null, false);
        assertThat(customClassifier.isSpineAppointment(unmatched, null, List.of(), null))
                .isFalse();
    }

    @Test
    void detectsSpineReferralsAndTelehealthIndicators() {
        FhirReferralSummary spineRef = new FhirReferralSummary(
                "ref-1",
                "active",
                Instant.parse("2026-12-15T12:00:00Z"),
                "Dr. PCP",
                List.of("Referral"),
                List.of("Lumbar Radiculopathy Consult"),
                List.of("Jefferson Neurosurgery"),
                null);
        assertThat(classifier.isSpineReferral(spineRef)).isTrue();

        FhirAppointmentSummary byKeyword = appointment(
                "a-th",
                "booked",
                List.of("Spine"),
                List.of(),
                "p1",
                "PA-C",
                "loc-1",
                "Clinic",
                "Video Follow-Up",
                false);
        assertThat(classifier.isTelehealthVisit(byKeyword, null)).isTrue();

        FhirAppointmentSummary inPerson = appointment(
                "a-ip",
                "booked",
                List.of("Spine"),
                List.of(),
                "p1",
                "Dr. A",
                "loc-1",
                "Main Clinic",
                "MRI Review",
                false);
        FhirLocationDetails physical = new FhirLocationDetails(
                "loc-1", "Main Clinic", "111 S 11th St", "111 S 11th St, Phila PA", null, false);
        assertThat(classifier.isTelehealthVisit(inPerson, physical)).isFalse();

        FhirLocationDetails virtual = new FhirLocationDetails("loc-v", "Remote Care", null, null, null, true);
        assertThat(classifier.isTelehealthVisit(inPerson, virtual)).isTrue();
    }

    private static FhirAppointmentSummary appointment(
            String id,
            String status,
            List<String> serviceTypes,
            List<String> specialties,
            String practitionerId,
            String practitionerDisplay,
            String locationId,
            String locationDisplay,
            @Nullable String description,
            boolean virtualIndicator) {
        return new FhirAppointmentSummary(
                id,
                status,
                Instant.parse("2027-01-06T15:30:00Z"),
                Instant.parse("2027-01-06T16:00:00Z"),
                description,
                null,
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
