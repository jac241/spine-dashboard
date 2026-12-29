package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FhirVisitClassificationRules} and {@link FhirVisitClassifier} covering
 * rule normalization, exact ID overrides, word-boundary short tokens, higher-precedence exclusions,
 * referral matching, telehealth detection, and both {@link FhirVisitClassifier.MatchOptions} modes.
 */
class FhirVisitClassifierTest {

    private static FhirVisitClassificationRules sampleRules() {
        return FhirVisitClassificationRules.builder()
                .departmentNames(List.of("  Physical Therapy  ", "PT", " "))
                .locationIds(List.of("loc-override"))
                .specialties(List.of("Physical Therapy", "PT"))
                .serviceTypes(List.of("Physical Therapy", "PT"))
                .practitionerIds(List.of("prac-override"))
                .practitionerNames(List.of("Alex Rivera"))
                .referralKeywords(List.of("Physical Therapy", "PT", "Physiotherapy"))
                .exclusions(List.of("Occupational Therapy", "OT", "PM&R"))
                .telehealthKeywords(List.of("Telehealth", "Video", "Virtual"))
                .build();
    }

    @Test
    void normalizesRuleListsAndMatchesExactIdsOnAppointmentLocationRoleAndPractitioner() {
        FhirVisitClassificationRules rules = sampleRules();
        assertThat(rules.departmentNames()).containsExactly("Physical Therapy", "PT");

        FhirVisitClassifier classifier =
                new FhirVisitClassifier(rules, new FhirVisitClassifier.MatchOptions(true, true));

        FhirAppointmentSummary byApptLocId =
                baseAppointment("a1").locationId("LOC-OVERRIDE").build();
        assertThat(classifier.matchesAppointment(byApptLocId, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byEnrichedLocId = baseAppointment("a2").build();
        FhirLocationDetails enrichedLoc =
                FhirLocationDetails.builder("loc-override").name("Suite 10").build();
        assertThat(classifier.matchesAppointment(byEnrichedLocId, null, List.of(), enrichedLoc))
                .isTrue();

        FhirAppointmentSummary byRoleLocId = baseAppointment("a3").build();
        FhirPractitionerRoleDetails roleWithLoc = FhirPractitionerRoleDetails.builder("r1")
                .practitionerId("p1")
                .roles(List.of("Clinician"))
                .locationIds(List.of("loc-override"))
                .locationDisplays(List.of("Suite 20"))
                .build();
        assertThat(classifier.matchesAppointment(byRoleLocId, null, List.of(roleWithLoc), null))
                .isTrue();

        FhirAppointmentSummary byApptPracId =
                baseAppointment("a4").practitionerId("prac-override").build();
        assertThat(classifier.matchesAppointment(byApptPracId, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary byEnrichedPracId =
                baseAppointment("a5").practitionerId("other-prac").build();
        FhirPractitionerDetails enrichedPrac = new FhirPractitionerDetails("prac-override", "Dr. Test", List.of());
        assertThat(classifier.matchesAppointment(byEnrichedPracId, enrichedPrac, List.of(), null))
                .isTrue();
    }

    @Test
    void enforcesWordBoundariesAndHigherPrecedenceExclusionsIncludingLateLocationName() {
        FhirVisitClassifier classifier =
                new FhirVisitClassifier(sampleRules(), new FhirVisitClassifier.MatchOptions(true, true));

        FhirAppointmentSummary falsePositiveWords = baseAppointment("a-fp")
                .serviceTypes(List.of("Optometry"))
                .specialties(List.of("Vision"))
                .practitionerId("p-eye")
                .practitionerDisplay("Dr. Script")
                .locationId("loc-eye")
                .locationDisplay("Total Department Other")
                .description("Optometry exam")
                .build();
        assertThat(classifier.matchesAppointment(falsePositiveWords, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary ptWithBenignWords = baseAppointment("a-pt")
                .serviceTypes(List.of("Follow-up"))
                .practitionerDisplay("Alex Rivera, DPT")
                .locationDisplay("Total Rehab PT Department")
                .description("Other exercises")
                .build();
        assertThat(classifier.matchesAppointment(ptWithBenignWords, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary excludedOverId = baseAppointment("a-ex-id")
                .serviceTypes(List.of("Physical Therapy"))
                .specialties(List.of("OT"))
                .practitionerId("prac-override")
                .practitionerDisplay("Alex Rivera")
                .locationId("loc-override")
                .locationDisplay("Main Rehab")
                .description("PT visit")
                .build();
        assertThat(classifier.matchesAppointment(excludedOverId, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary pmrAbbrev = baseAppointment("a-pmr")
                .serviceTypes(List.of("PT"))
                .specialties(List.of("PM&R"))
                .practitionerDisplay("Dr. Physiatry")
                .locationDisplay("Clinic")
                .description("PM&R consult")
                .build();
        assertThat(classifier.isExcludedAppointment(pmrAbbrev, List.of(), null)).isTrue();
        assertThat(classifier.matchesAppointment(pmrAbbrev, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary lateExcluded = baseAppointment("a-late")
                .serviceTypes(List.of("Physical Therapy"))
                .practitionerDisplay("Clinician")
                .locationId("loc-late")
                .locationDisplay("Building A")
                .description("Session")
                .build();
        assertThat(classifier.isExcludedAppointment(lateExcluded, List.of(), null))
                .isFalse();
        FhirLocationDetails otLoc = FhirLocationDetails.builder("loc-late")
                .name("Occupational Therapy Wing")
                .build();
        assertThat(classifier.isExcludedAppointment(lateExcluded, List.of(), otLoc))
                .isTrue();
        assertThat(classifier.matchesAppointment(lateExcluded, null, List.of(), otLoc))
                .isFalse();
    }

    @Test
    void differentiatesMatchOptionsForRoleTitlesAndAppointmentType() {
        FhirVisitClassificationRules rules = sampleRules();
        FhirVisitClassifier strictClassifier =
                new FhirVisitClassifier(rules, new FhirVisitClassifier.MatchOptions(false, false));
        FhirVisitClassifier expandedClassifier =
                new FhirVisitClassifier(rules, new FhirVisitClassifier.MatchOptions(true, true));

        FhirAppointmentSummary byRoleTitleOnly = baseAppointment("a-role")
                .serviceTypes(List.of("Follow-Up"))
                .practitionerDisplay("Clinician")
                .locationDisplay("Clinic")
                .build();
        FhirPractitionerRoleDetails role = FhirPractitionerRoleDetails.builder("r1")
                .practitionerId("p1")
                .roles(List.of("Physical Therapy Specialist"))
                .specialties(List.of("Rehab"))
                .build();

        assertThat(strictClassifier.matchesAppointment(byRoleTitleOnly, null, List.of(role), null))
                .isFalse();
        assertThat(expandedClassifier.matchesAppointment(byRoleTitleOnly, null, List.of(role), null))
                .isTrue();

        FhirAppointmentSummary byAppointmentTypeOnly = baseAppointment("a-type")
                .serviceTypes(List.of("Follow-Up"))
                .appointmentType("PT Follow-Up")
                .practitionerDisplay("Clinician")
                .locationDisplay("Clinic")
                .build();

        assertThat(strictClassifier.matchesAppointment(byAppointmentTypeOnly, null, List.of(), null))
                .isFalse();
        assertThat(expandedClassifier.matchesAppointment(byAppointmentTypeOnly, null, List.of(), null))
                .isTrue();
    }

    @Test
    void matchesReferralsSpecialtyLabelsAndTelehealthIndicators() {
        FhirVisitClassifier classifier =
                new FhirVisitClassifier(sampleRules(), new FhirVisitClassifier.MatchOptions(true, true));

        FhirReferralSummary includedRef = FhirReferralSummary.builder("ref-1", "active")
                .authoredOn(Instant.parse("2026-12-10T12:00:00Z"))
                .requesterDisplay("Dr. PCP")
                .categories(List.of("Referral"))
                .codes(List.of("Outpatient Physiotherapy"))
                .performerDisplays(List.of("Community Clinic"))
                .reasonText("Gait training")
                .build();
        FhirReferralSummary excludedRef = FhirReferralSummary.builder("ref-2", "active")
                .authoredOn(Instant.parse("2026-12-11T12:00:00Z"))
                .requesterDisplay("Dr. PCP")
                .categories(List.of("Referral"))
                .codes(List.of("PM&R and Physical Therapy"))
                .performerDisplays(List.of("Rehab"))
                .build();
        assertThat(classifier.matchesReferral(includedRef)).isTrue();
        assertThat(classifier.matchesReferral(excludedRef)).isFalse();

        assertThat(classifier.matchesSpecialtyLabel(null)).isFalse();
        assertThat(classifier.matchesSpecialtyLabel("   ")).isFalse();
        assertThat(classifier.matchesSpecialtyLabel("PT")).isTrue();
        assertThat(classifier.matchesSpecialtyLabel("Internal Medicine")).isFalse();

        FhirAppointmentSummary inPerson = baseAppointment("a-ip")
                .serviceTypes(List.of("PT"))
                .practitionerDisplay("Therapist")
                .locationDisplay("Clinic")
                .description("Eval")
                .build();
        FhirLocationDetails physicalLoc = FhirLocationDetails.builder("loc-1")
                .name("Clinic")
                .streetAddress("111 S 11th St")
                .formattedAddress("111 S 11th St")
                .build();
        assertThat(classifier.isTelehealthVisit(inPerson, physicalLoc)).isFalse();

        FhirAppointmentSummary virtualFlag = baseAppointment("a-vf")
                .serviceTypes(List.of("PT"))
                .practitionerDisplay("Therapist")
                .locationDisplay("Clinic")
                .description("Eval")
                .virtualIndicator(true)
                .build();
        assertThat(classifier.isTelehealthVisit(virtualFlag, physicalLoc)).isTrue();

        FhirLocationDetails virtualLoc = FhirLocationDetails.builder("loc-v")
                .name("Remote")
                .virtualLocation(true)
                .build();
        assertThat(classifier.isTelehealthVisit(inPerson, virtualLoc)).isTrue();

        FhirAppointmentSummary videoKeyword = baseAppointment("a-kw")
                .serviceTypes(List.of("PT"))
                .appointmentType("Video Visit")
                .practitionerDisplay("Therapist")
                .locationDisplay("Clinic")
                .description("Eval")
                .build();
        assertThat(classifier.isTelehealthVisit(videoKeyword, physicalLoc)).isTrue();
    }

    @Test
    void supportsExplicitReasonKeywordsExactPractitionerNamesAndCredentialExclusions() {
        FhirVisitClassificationRules rules = FhirVisitClassificationRules.builder()
                .departmentNames(List.of("Pain Center", "Pain", "PM&R"))
                .specialties(List.of("Pain Management", "PM&R"))
                .serviceTypes(List.of("Pain Management", "PM&R"))
                .practitionerNames(List.of("Dr. Lin"))
                .exclusions(List.of("Physical Therapy", "PT", "Occupational Therapy", "OT", "PAT"))
                .build();

        FhirVisitClassifier defaultClassifier =
                new FhirVisitClassifier(rules, new FhirVisitClassifier.MatchOptions(true, true));
        FhirVisitClassifier strictDomainClassifier =
                new FhirVisitClassifier(rules, new FhirVisitClassifier.MatchOptions(true, true, true, true));

        // Explicit non-generic reason matches only when includeExplicitReasonKeywords=true; bare "Pain" does not
        FhirAppointmentSummary pmrReasonOnly = baseAppointment("a-reason-pmr")
                .serviceTypes(List.of("Follow-Up"))
                .locationDisplay("Jefferson Spine Clinic")
                .reasons(List.of("PM&R injection"))
                .build();
        assertThat(defaultClassifier.matchesAppointment(pmrReasonOnly, null, List.of(), null))
                .isFalse();
        assertThat(strictDomainClassifier.matchesAppointment(pmrReasonOnly, null, List.of(), null))
                .isTrue();

        FhirAppointmentSummary barePainReason = baseAppointment("a-reason-pain")
                .serviceTypes(List.of("Follow-Up"))
                .locationDisplay("Jefferson Primary Care")
                .reasons(List.of("Low back pain"))
                .build();
        assertThat(strictDomainClassifier.matchesAppointment(barePainReason, null, List.of(), null))
                .isFalse();

        // Exact practitionerNames matches only when exactPractitionerNameMatch=true
        FhirAppointmentSummary drLin = baseAppointment("a-lin")
                .practitionerDisplay("Dr. Lin")
                .locationDisplay("Suite 1")
                .build();
        FhirAppointmentSummary drLincoln = baseAppointment("a-lincoln")
                .practitionerDisplay("Dr. Lincoln")
                .locationDisplay("Suite 1")
                .build();
        assertThat(defaultClassifier.matchesAppointment(drLincoln, null, List.of(), null))
                .isTrue();
        assertThat(strictDomainClassifier.matchesAppointment(drLin, null, List.of(), null))
                .isTrue();
        assertThat(strictDomainClassifier.matchesAppointment(drLincoln, null, List.of(), null))
                .isFalse();

        // Therapy credential exclusions reject DPT/PT/OTR/L while ignoring ordinary mixed-case names like "Pat"
        FhirAppointmentSummary ptCredential = baseAppointment("a-pt-cred")
                .locationDisplay("Pain Center")
                .practitionerDisplay("Alex Rivera, PT, DPT")
                .build();
        assertThat(strictDomainClassifier.matchesAppointment(ptCredential, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary dptQualificationOnly = baseAppointment("a-dpt-qual")
                .locationDisplay("Pain Center")
                .practitionerDisplay("Alex Rivera")
                .build();
        FhirPractitionerDetails dptPrac = new FhirPractitionerDetails("p-dpt", "Alex Rivera", List.of("DPT"));
        assertThat(strictDomainClassifier.matchesAppointment(dptQualificationOnly, dptPrac, List.of(), null))
                .isFalse();

        FhirAppointmentSummary otCredential = baseAppointment("a-ot-cred")
                .locationDisplay("Pain Center")
                .practitionerDisplay("Jane Doe, OT, OTR/L")
                .build();
        assertThat(strictDomainClassifier.matchesAppointment(otCredential, null, List.of(), null))
                .isFalse();

        FhirAppointmentSummary patOrdinaryName = baseAppointment("a-pat-name")
                .locationDisplay("Pain Center")
                .practitionerDisplay("Dr. Pat Smith, MD")
                .build();
        FhirAppointmentSummary patLastFirst = baseAppointment("a-pat-last-first")
                .locationDisplay("Pain Center")
                .practitionerDisplay("Smith, Pat")
                .build();
        assertThat(strictDomainClassifier.matchesAppointment(patOrdinaryName, null, List.of(), null))
                .isTrue();
        assertThat(strictDomainClassifier.matchesAppointment(patLastFirst, null, List.of(), null))
                .isTrue();
    }

    private static FhirAppointmentSummary.Builder baseAppointment(String id) {
        return FhirAppointmentSummary.builder(id, "booked")
                .start(Instant.parse("2027-01-06T15:30:00Z"))
                .end(Instant.parse("2027-01-06T16:00:00Z"))
                .serviceCategories(List.of("Appointment"))
                .practitionerId("p1")
                .practitionerDisplay("Unknown")
                .locationId("other-loc")
                .locationDisplay("Other");
    }
}
