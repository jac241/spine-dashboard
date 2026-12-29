package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.outpatient.SpineVisitClassifier;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyVisitClassifier;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainManagementVisitClassifier} covering Pain Management and PM&amp;R
 * inclusions, raw {@code Anesthesiology} omission, exact ID/name overrides, higher-precedence
 * exclusions, word-boundary safety, referrals, and telehealth detection.
 */
class PainManagementVisitClassifierTest {

    private final PainManagementVisitClassifier classifier =
            new PainManagementVisitClassifier(PainManagementProperties.defaults());

    @Test
    void matchesPainManagementAndPmrInclusionsAcrossAppointmentsAndReferrals() {
        for (String term : List.of(
                "Jefferson Pain Center",
                "Pain Management",
                "Pain Medicine",
                "Pain Clinic",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry")) {
            FhirAppointmentSummary appt = appointment(
                    "pain-" + term,
                    List.of("Consultation"),
                    List.of(),
                    "prac-1",
                    "Dr. Priya Nair, MD",
                    "loc-1",
                    term,
                    "Injection evaluation",
                    null,
                    false);
            assertThat(classifier.isPainManagementAppointment(appt, null, List.of(), null))
                    .as("Pain classifier must match appointment term '%s'", term)
                    .isTrue();

            FhirReferralSummary referral = new FhirReferralSummary(
                    "ref-" + term,
                    "active",
                    Instant.parse("2026-12-20T12:00:00Z"),
                    "Dr. Hannah Lee, MD",
                    List.of("Referral"),
                    List.of(term + " Evaluation"),
                    List.of("Jefferson Clinic"),
                    null);
            assertThat(classifier.isPainManagementReferral(referral))
                    .as("Pain classifier must match referral term '%s'", term)
                    .isTrue();
        }

        FhirAppointmentSummary byRoleTitle = appointment(
                "pain-role", List.of("Follow-up"), List.of(), "p2", "Dr. B", "loc-2", "Main Clinic", null, null, false);
        FhirPractitionerRoleDetails role = new FhirPractitionerRoleDetails(
                "r1", "p2", List.of("Physiatry Attending"), List.of("Rehabilitation"), List.of(), List.of());
        assertThat(classifier.isPainManagementAppointment(byRoleTitle, null, List.of(role), null))
                .isTrue();

        FhirAppointmentSummary byAppointmentType = appointment(
                "pain-type",
                List.of("Follow-up"),
                List.of(),
                "p3",
                "Dr. C",
                "loc-3",
                "Clinic C",
                null,
                "Interventional Pain Follow-Up",
                false);
        assertThat(classifier.isPainManagementAppointment(byAppointmentType, null, List.of(), null))
                .isTrue();
    }

    @Test
    void omitsRawAnesthesiologyWithoutPainOrPmrTerms() {
        FhirAppointmentSummary anesthesia = appointment(
                "anes-1",
                List.of("Anesthesiology"),
                List.of("Anesthesiology"),
                "p-anes",
                "Dr. Gas",
                "loc-anes",
                "Jefferson Anesthesiology",
                "Airway evaluation",
                null,
                false);
        assertThat(classifier.isPainManagementAppointment(anesthesia, null, List.of(), null))
                .isFalse();

        FhirReferralSummary anesthesiaReferral = new FhirReferralSummary(
                "ref-anes",
                "active",
                Instant.parse("2026-12-20T12:00:00Z"),
                "Dr. Lee",
                List.of("Anesthesiology"),
                List.of("Anesthesiology Consult"),
                List.of("Anesthesiology Dept"),
                null);
        assertThat(classifier.isPainManagementReferral(anesthesiaReferral)).isFalse();
    }

    @Test
    void higherPrecedenceExclusionsRejectPainAppointmentsAndReferralsEvenWithOverrides() {
        PainManagementProperties customProps = new PainManagementProperties(
                "1-800-JEFF-NOW",
                "18005333669",
                new PainManagementProperties.Classification(
                        List.of("Pain Management", "Pain Center", "Pain", "PM&R"),
                        List.of("loc-pain-override"),
                        List.of("Pain Management", "PM&R"),
                        List.of("Pain Management", "PM&R"),
                        List.of("prac-pain-override"),
                        List.of("Dr. Priya Nair"),
                        List.of("Pain Management", "Pain", "PM&R"),
                        PainManagementProperties.Classification.defaults().exclusions(),
                        List.of("Telehealth", "Video", "Virtual", "Telemedicine")));
        PainManagementVisitClassifier customClassifier = new PainManagementVisitClassifier(customProps);

        for (String exclusion : List.of(
                "Physical Therapy",
                "PT",
                "Occupational Therapy",
                "OT",
                "Pre-Admission",
                "PAT",
                "Palliative",
                "Hospice",
                "Obstetric")) {
            FhirAppointmentSummary excludedAppt = appointment(
                    "ex-" + exclusion,
                    List.of("Pain Management"),
                    List.of("PM&R"),
                    "prac-pain-override",
                    "Dr. Priya Nair",
                    "loc-pain-override",
                    "Jefferson Pain Center — " + exclusion,
                    "Pain consultation",
                    null,
                    false);
            assertThat(customClassifier.isPainManagementAppointment(
                            excludedAppt,
                            new FhirPractitionerDetails("prac-pain-override", "Dr. Priya Nair", List.of()),
                            List.of(),
                            null))
                    .as("Exclusion '%s' must reject appointment even with overrides", exclusion)
                    .isFalse();

            FhirReferralSummary excludedRef = new FhirReferralSummary(
                    "ref-ex-" + exclusion,
                    "active",
                    Instant.parse("2026-12-20T12:00:00Z"),
                    "Dr. Lee",
                    List.of("Referral"),
                    List.of("Pain Management — " + exclusion),
                    List.of("Jefferson Pain Center"),
                    null);
            assertThat(customClassifier.isPainManagementReferral(excludedRef))
                    .as("Exclusion '%s' must reject referral", exclusion)
                    .isFalse();
        }

        // Late Location.name exclusion rejects pre-matched appointment
        FhirAppointmentSummary preMatched = appointment(
                "late-ex",
                List.of("Pain Management"),
                List.of(),
                "p1",
                "Dr. Nair",
                "loc-pt",
                "Building B",
                "Pain follow-up",
                null,
                false);
        FhirLocationDetails ptLocation = new FhirLocationDetails(
                "loc-pt", "Moss-Magee Physical Therapy", "1513 Race St", "1513 Race St", null, false);
        assertThat(customClassifier.isPainManagementAppointment(preMatched, null, List.of(), ptLocation))
                .isFalse();

        // Explicit overrides still match when unexcluded
        FhirAppointmentSummary byLocationOverride = appointment(
                "ov-loc",
                List.of("Follow-up"),
                List.of(),
                "p9",
                "Clinician",
                "loc-pain-override",
                "Suite 2",
                null,
                null,
                false);
        assertThat(customClassifier.isPainManagementAppointment(byLocationOverride, null, List.of(), null))
                .isTrue();
        FhirAppointmentSummary byPractitionerOverride = appointment(
                "ov-prac",
                List.of("Follow-up"),
                List.of(),
                "prac-pain-override",
                "Clinician",
                "loc-9",
                "Suite 3",
                null,
                null,
                false);
        assertThat(customClassifier.isPainManagementAppointment(byPractitionerOverride, null, List.of(), null))
                .isTrue();
        FhirAppointmentSummary byPractitionerName = appointment(
                "ov-name",
                List.of("Follow-up"),
                List.of(),
                "p8",
                "Dr. Priya Nair",
                "loc-8",
                "Suite 4",
                null,
                null,
                false);
        assertThat(customClassifier.isPainManagementAppointment(byPractitionerName, null, List.of(), null))
                .isTrue();
    }

    @Test
    void routesExplicitPmrReasonFromSpineAndExcludesTherapyCredentialsAndMatchesPractitionerNamesExactly() {
        SpineVisitClassifier spineClassifier = new SpineVisitClassifier(OutpatientProperties.defaults());
        PhysicalTherapyVisitClassifier ptClassifier =
                new PhysicalTherapyVisitClassifier(PhysicalTherapyProperties.defaults());

        // Cross-domain Spine -> Pain: PM&R only in reasonCode must route to Pain, never disappear
        FhirAppointmentSummary spineReasonPmr = new FhirAppointmentSummary(
                "cross-pmr",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Follow-up visit",
                null,
                List.of("Appointment"),
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                List.of("PM&R injection"),
                "prac-1",
                "Dr. Physiatry, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        assertThat(spineClassifier.isSpineAppointment(spineReasonPmr, null, List.of(), null))
                .isFalse();
        assertThat(classifier.isPainManagementAppointment(spineReasonPmr, null, List.of(), null))
                .isTrue();

        // Bare symptom reason "Low back pain" keeps Spine in Spine and never pulls PCP into Pain
        FhirAppointmentSummary spineSymptomPain = new FhirAppointmentSummary(
                "cross-spine-symptom",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Follow-up visit",
                null,
                List.of("Appointment"),
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                List.of("Low back pain"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        assertThat(spineClassifier.isSpineAppointment(spineSymptomPain, null, List.of(), null))
                .isTrue();
        assertThat(classifier.isPainManagementAppointment(spineSymptomPain, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary pcpBackPain = new FhirAppointmentSummary(
                "cross-pcp-pain",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Annual visit",
                null,
                List.of("Appointment"),
                List.of("Primary Care"),
                List.of("Internal Medicine"),
                List.of("Back pain"),
                "prac-lee",
                "Dr. Hannah Lee, MD",
                "loc-pcp",
                "Jefferson Primary Care",
                false);
        assertThat(classifier.isPainManagementAppointment(pcpBackPain, null, List.of(), null))
                .isFalse();

        // Cross-domain PT -> Pain: practitioner credentials exclude PT/OT visits lacking role metadata
        FhirAppointmentSummary ptAtMossMagee = appointment(
                "pt-cred-1",
                List.of("Follow-Up"),
                List.of(),
                "prac-rivera",
                "Alex Rivera, PT, DPT",
                "loc-mm",
                "Moss-Magee",
                "Pain follow-up",
                null,
                false);
        assertThat(ptClassifier.isPhysicalTherapyAppointment(ptAtMossMagee, null, List.of(), null))
                .isTrue();
        assertThat(classifier.isPainManagementAppointment(ptAtMossMagee, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary dptQualification = appointment(
                "pt-cred-qual",
                List.of("Pain Management"),
                List.of(),
                "prac-rivera",
                "Alex Rivera",
                "loc-pain",
                "Jefferson Pain Center",
                "Pain follow-up",
                null,
                false);
        FhirPractitionerDetails dptPrac = new FhirPractitionerDetails("prac-rivera", "Alex Rivera", List.of("DPT"));
        assertThat(classifier.isExcludedAppointment(dptQualification, dptPrac, List.of(), null))
                .isTrue();
        assertThat(classifier.isPainManagementAppointment(dptQualification, dptPrac, List.of(), null))
                .isFalse();

        FhirAppointmentSummary otCredential = appointment(
                "ot-cred-1",
                List.of("Pain Management"),
                List.of(),
                "prac-ot",
                "Jane Doe, OT, OTR/L",
                "loc-pain",
                "Jefferson Pain Center",
                "Pain follow-up",
                null,
                false);
        assertThat(classifier.isPainManagementAppointment(otCredential, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary patOrdinaryName = appointment(
                "pat-name-ok",
                List.of("Pain Management"),
                List.of(),
                "prac-pat",
                "Dr. Pat Smith, MD",
                "loc-pain",
                "Jefferson Pain Center",
                "Injection follow-up",
                null,
                false);
        FhirAppointmentSummary patLastFirstOk = appointment(
                "pat-last-first-ok",
                List.of("Pain Management"),
                List.of(),
                "prac-pat2",
                "Smith, Pat",
                "loc-pain",
                "Jefferson Pain Center",
                "Injection follow-up",
                null,
                false);
        assertThat(classifier.isPainManagementAppointment(patOrdinaryName, null, List.of(), null))
                .isTrue();
        assertThat(classifier.isPainManagementAppointment(patLastFirstOk, null, List.of(), null))
                .isTrue();

        // Exact practitionerNames override rejects substring matches (Dr. Lin vs Dr. Lincoln)
        PainManagementProperties exactNameProps = new PainManagementProperties(
                "1-800-JEFF-NOW",
                "18005333669",
                new PainManagementProperties.Classification(
                        List.of("Pain Management"),
                        List.of(),
                        List.of("Pain Management"),
                        List.of("Pain Management"),
                        List.of(),
                        List.of("Dr. Lin"),
                        List.of("Pain Management"),
                        PainManagementProperties.Classification.defaults().exclusions(),
                        List.of("Telehealth")));
        PainManagementVisitClassifier exactNameClassifier = new PainManagementVisitClassifier(exactNameProps);
        FhirAppointmentSummary drLin = appointment(
                "name-exact",
                List.of("Follow-up"),
                List.of(),
                "p-lin",
                "dr. lin",
                "loc-1",
                "Clinic",
                null,
                null,
                false);
        FhirAppointmentSummary drLincoln = appointment(
                "name-prefix",
                List.of("Follow-up"),
                List.of(),
                "p-lincoln",
                "Dr. Lincoln",
                "loc-1",
                "Clinic",
                null,
                null,
                false);
        assertThat(exactNameClassifier.isPainManagementAppointment(drLin, null, List.of(), null))
                .isTrue();
        assertThat(exactNameClassifier.isPainManagementAppointment(drLincoln, null, List.of(), null))
                .isFalse();
    }

    @Test
    void shortExclusionTokensRespectWordBoundariesAndTelehealthDetectionWorks() {
        FhirAppointmentSummary patelAndPatientWords = appointment(
                "wb-1",
                List.of("Pain Management"),
                List.of("PM&R"),
                "p1",
                "Maya Patel, PA-C",
                "loc-pain",
                "Jefferson Pain Center — Optometry adjacent",
                "Total patient comfort plan and other pain notes",
                "Video Visit",
                false);
        assertThat(classifier.isPainManagementAppointment(patelAndPatientWords, null, List.of(), null))
                .isTrue();
        assertThat(classifier.isTelehealthVisit(patelAndPatientWords, null)).isTrue();
        assertThat(classifier.matchesPainManagementSpecialtyLabel("Pain Management"))
                .isTrue();
        assertThat(classifier.matchesPainManagementSpecialtyLabel("Physiatry")).isTrue();
        assertThat(classifier.matchesPainManagementSpecialtyLabel("Internal Medicine"))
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
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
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
