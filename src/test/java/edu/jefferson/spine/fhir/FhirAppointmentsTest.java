package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FhirAppointments} pure filtering, sorting, and fallback-label helpers.
 */
class FhirAppointmentsTest {

    private static final Instant NOW = Instant.parse("2027-01-06T15:00:00Z");

    @Test
    void filtersAndSortsUpcomingUsingDefaultDurationFallback() {
        FhirAppointmentSummary pastEnded = FhirAppointmentSummary.builder("past", "booked")
                .start(NOW.minus(Duration.ofMinutes(90)))
                .end(NOW.minus(Duration.ofMinutes(30)))
                .build();
        FhirAppointmentSummary ongoingNoEnd = FhirAppointmentSummary.builder("ongoing", "CHECKED-IN")
                .start(NOW.minus(Duration.ofMinutes(30)))
                .build();
        FhirAppointmentSummary expiredNoEnd = FhirAppointmentSummary.builder("expired-no-end", "booked")
                .start(NOW.minus(Duration.ofMinutes(60)))
                .build();
        FhirAppointmentSummary futureBooked = FhirAppointmentSummary.builder("future", "arrived")
                .start(NOW.plus(Duration.ofHours(2)))
                .end(NOW.plus(Duration.ofHours(3)))
                .build();
        FhirAppointmentSummary fulfilled = FhirAppointmentSummary.builder("done", "fulfilled")
                .start(NOW.plus(Duration.ofHours(1)))
                .end(NOW.plus(Duration.ofHours(2)))
                .build();
        FhirAppointmentSummary missingStart = FhirAppointmentSummary.builder("no-start", "booked")
                .end(NOW.plus(Duration.ofHours(1)))
                .build();

        List<FhirAppointmentSummary> result = FhirAppointments.filterAndSortUpcoming(
                List.of(futureBooked, pastEnded, ongoingNoEnd, expiredNoEnd, fulfilled, missingStart), NOW);

        assertThat(result).extracting(FhirAppointmentSummary::fhirId).containsExactly("ongoing", "future");
        assertThat(FhirAppointments.effectiveEnd(ongoingNoEnd)).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
        assertThatThrownBy(() -> FhirAppointments.requireStart(missingStart)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void filtersAndSortsFulfilledDescending() {
        FhirAppointmentSummary older = FhirAppointmentSummary.builder("old", "fulfilled")
                .start(NOW.minus(Duration.ofDays(10)))
                .build();
        FhirAppointmentSummary newer = FhirAppointmentSummary.builder("new", "FULFILLED")
                .start(NOW.minus(Duration.ofDays(2)))
                .build();
        FhirAppointmentSummary booked = FhirAppointmentSummary.builder("booked", "booked")
                .start(NOW.minus(Duration.ofDays(1)))
                .build();
        FhirAppointmentSummary missingStart =
                FhirAppointmentSummary.builder("no-start", "fulfilled").build();

        List<FhirAppointmentSummary> result =
                FhirAppointments.filterAndSortFulfilledDescending(List.of(older, booked, missingStart, newer));

        assertThat(result).extracting(FhirAppointmentSummary::fhirId).containsExactly("new", "old");
    }

    @Test
    void resolvesClinicianAndClinicNamesWithExpectedPrecedence() {
        FhirAppointmentSummary appt = FhirAppointmentSummary.builder("a1", "booked")
                .start(NOW)
                .practitionerId("p1")
                .practitionerDisplay("Actor Display")
                .locationId("l1")
                .locationDisplay("Appointment Clinic")
                .build();
        FhirPractitionerDetails prac = new FhirPractitionerDetails("p1", "Dr. Thorne, MD", List.of("MD"));
        FhirPractitionerDetails blankPrac = new FhirPractitionerDetails("p2", "   ", List.of());
        FhirAppointmentSummary blankActor = FhirAppointmentSummary.builder("a2", "booked")
                .start(NOW)
                .practitionerDisplay("  ")
                .build();
        FhirLocationDetails loc =
                FhirLocationDetails.builder("l1").name("Spine Center").build();
        FhirLocationDetails blankLoc =
                FhirLocationDetails.builder("l2").name(" ").build();

        assertThat(FhirAppointments.resolveClinicianName(appt, prac, "Fallback Team"))
                .isEqualTo("Dr. Thorne, MD");
        assertThat(FhirAppointments.resolveClinicianName(appt, blankPrac, "Fallback Team"))
                .isEqualTo("Actor Display");
        assertThat(FhirAppointments.resolveClinicianName(blankActor, null, "Fallback Team"))
                .isEqualTo("Fallback Team");

        assertThat(FhirAppointments.resolveClinicName(appt, loc)).isEqualTo("Spine Center");
        assertThat(FhirAppointments.resolveClinicName(appt, blankLoc)).isEqualTo("Appointment Clinic");
        assertThat(FhirAppointments.resolveClinicName(blankActor, null)).isNull();
    }

    @Test
    void resolvesRoleOrSpecialtyPreferringMatchingSpecialtyThenFallbacks() {
        FhirAppointmentSummary appt = FhirAppointmentSummary.builder("a1", "booked")
                .start(NOW)
                .specialties(List.of("Fallback Appt Specialty"))
                .build();
        List<FhirPractitionerRoleDetails> roles = List.of(
                FhirPractitionerRoleDetails.builder("r1")
                        .practitionerId("p1")
                        .roles(List.of("Physician"))
                        .specialties(List.of("Internal Medicine"))
                        .build(),
                FhirPractitionerRoleDetails.builder("r2")
                        .practitionerId("p1")
                        .roles(List.of("Surgeon"))
                        .specialties(List.of("Orthopedic Spine"))
                        .build());

        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, roles, s -> s.contains("Spine")))
                .isEqualTo("Surgeon · Orthopedic Spine");
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, roles, s -> s.contains("Nonexistent")))
                .isEqualTo("Physician · Internal Medicine");
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, List.of(), s -> true))
                .isEqualTo("Fallback Appt Specialty");

        FhirPractitionerRoleDetails sameRoleAndSpecialty = FhirPractitionerRoleDetails.builder("r3")
                .practitionerId("p1")
                .roles(List.of("Physical Therapy"))
                .specialties(List.of("physical therapy"))
                .build();
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, List.of(sameRoleAndSpecialty), s -> true))
                .isEqualTo("physical therapy");
    }

    @Test
    void selectsNewestMatchingActiveReferralAndHandlesBlankTextHelpers() {
        FhirReferralSummary inactive = FhirReferralSummary.builder("ref-inactive", "completed")
                .authoredOn(NOW.plus(Duration.ofDays(5)))
                .codes(List.of("Spine"))
                .build();
        FhirReferralSummary nonMatching = FhirReferralSummary.builder("ref-other", "active")
                .authoredOn(NOW.plus(Duration.ofDays(4)))
                .codes(List.of("Derm"))
                .build();
        FhirReferralSummary undated = FhirReferralSummary.builder("ref-undated", "active")
                .codes(List.of("Spine"))
                .build();
        FhirReferralSummary older = FhirReferralSummary.builder("ref-older", "active")
                .authoredOn(NOW.minus(Duration.ofDays(2)))
                .codes(List.of("Spine"))
                .build();
        FhirReferralSummary newest = FhirReferralSummary.builder("ref-newest", "ACTIVE")
                .authoredOn(NOW.minus(Duration.ofHours(1)))
                .codes(List.of("Spine"))
                .build();

        FhirReferralSummary selected = FhirAppointments.selectNewestActiveReferral(
                List.of(inactive, nonMatching, undated, older, newest),
                ref -> ref.codes().contains("Spine"));

        assertThat(selected).isNotNull();
        assertThat(selected.fhirId()).isEqualTo("ref-newest");
        assertThat(FhirAppointments.selectNewestActiveReferral(
                        List.of(inactive, nonMatching), ref -> ref.codes().contains("Spine")))
                .isNull();
        assertThat(FhirAppointments.firstNonBlank("  ", "second")).isEqualTo("second");
        assertThat(FhirAppointments.firstNonBlank("first", "second")).isEqualTo("first");
        assertThat(FhirAppointments.firstNonBlank(null, " ")).isNull();
        assertThat(FhirAppointments.blankToNull(" ")).isNull();
        assertThat(FhirAppointments.blankToNull("value")).isEqualTo("value");
        assertThat(FhirAppointments.stripToNull(null)).isNull();
        assertThat(FhirAppointments.stripToNull(" \u2003\u00A0 ")).isNull();
        assertThat(FhirAppointments.stripToNull("\u2003Dr. Nair\u00A0")).isEqualTo("Dr. Nair");
        assertThat(FhirAppointments.normalizeClinicKey("\u00A0\u2003Jefferson\u00A0\u00A0Pain   Center\u00A0 "))
                .isEqualTo("jefferson pain center");
    }

    @Test
    void mapsResolvedUpcomingVisitAndActiveReferral() {
        FhirVisitClassifier classifier = new FhirVisitClassifier(
                FhirVisitClassificationRules.builder()
                        .departmentNames(List.of("Spine"))
                        .specialties(List.of("Spine"))
                        .serviceTypes(List.of("Spine"))
                        .referralKeywords(List.of("Spine"))
                        .telehealthKeywords(List.of("Video"))
                        .build(),
                new FhirVisitClassifier.MatchOptions(false, false));
        FhirAppointmentSummary appt = FhirAppointmentSummary.builder("a-1", "booked")
                .start(NOW)
                .end(NOW.plus(Duration.ofMinutes(30)))
                .description("Fallback Description")
                .appointmentType("   ")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("p1")
                .practitionerDisplay("Actor Name")
                .locationId("l1")
                .locationDisplay("Appt Clinic")
                .build();
        FhirLocationDetails loc = FhirLocationDetails.builder("l1")
                .name("Spine Center")
                .streetAddress(" ")
                .formattedAddress("111 S 11th St")
                .phone("215-555-0100")
                .build();

        FhirResolvedUpcomingVisit visit =
                FhirAppointments.toResolvedUpcomingVisit(appt, null, List.of(), loc, classifier, "Fallback Team");
        assertThat(visit.clinicianName()).isEqualTo("Actor Name");
        assertThat(visit.clinicName()).isEqualTo("Spine Center");
        assertThat(visit.streetAddress()).isNull();
        assertThat(visit.formattedAddress()).isEqualTo("111 S 11th St");
        assertThat(visit.clinicPhone()).isEqualTo("215-555-0100");
        assertThat(visit.visitSummary()).isEqualTo("Fallback Description");
        assertThat(visit.telehealth()).isFalse();

        FhirReferralSummary referral = FhirReferralSummary.builder("ref-1", "active")
                .authoredOn(NOW)
                .requesterDisplay("Dr. PCP")
                .reasonText("Lumbar consult")
                .build();
        FhirResolvedActiveReferral resolvedReferral = FhirAppointments.toResolvedActiveReferral(referral);
        assertThat(resolvedReferral.fhirReferralId()).isEqualTo("ref-1");
        assertThat(resolvedReferral.targetDisplay()).isNull();
        assertThat(resolvedReferral.description()).isEqualTo("Lumbar consult");
    }
}
