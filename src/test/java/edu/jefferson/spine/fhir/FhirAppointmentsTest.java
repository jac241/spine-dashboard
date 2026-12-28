package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FhirAppointments} pure filtering, sorting, and fallback-label helpers.
 */
class FhirAppointmentsTest {

    private static final Instant NOW = Instant.parse("2027-01-06T15:00:00Z");

    @Test
    void filtersAndSortsUpcomingUsingDefaultDurationFallback() {
        FhirAppointmentSummary pastEnded = appointment(
                "past",
                "booked",
                NOW.minus(Duration.ofMinutes(90)),
                NOW.minus(Duration.ofMinutes(30)),
                null,
                null,
                List.of());
        FhirAppointmentSummary ongoingNoEnd =
                appointment("ongoing", "CHECKED-IN", NOW.minus(Duration.ofMinutes(30)), null, null, null, List.of());
        FhirAppointmentSummary expiredNoEnd =
                appointment("expired-no-end", "booked", NOW.minus(Duration.ofMinutes(60)), null, null, null, List.of());
        FhirAppointmentSummary futureBooked = appointment(
                "future",
                "arrived",
                NOW.plus(Duration.ofHours(2)),
                NOW.plus(Duration.ofHours(3)),
                null,
                null,
                List.of());
        FhirAppointmentSummary fulfilled = appointment(
                "done",
                "fulfilled",
                NOW.plus(Duration.ofHours(1)),
                NOW.plus(Duration.ofHours(2)),
                null,
                null,
                List.of());
        FhirAppointmentSummary missingStart =
                appointment("no-start", "booked", null, NOW.plus(Duration.ofHours(1)), null, null, List.of());

        List<FhirAppointmentSummary> result = FhirAppointments.filterAndSortUpcoming(
                List.of(futureBooked, pastEnded, ongoingNoEnd, expiredNoEnd, fulfilled, missingStart), NOW);

        assertThat(result).extracting(FhirAppointmentSummary::fhirId).containsExactly("ongoing", "future");
        assertThat(FhirAppointments.effectiveEnd(ongoingNoEnd)).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
        assertThatThrownBy(() -> FhirAppointments.requireStart(missingStart)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void filtersAndSortsFulfilledDescending() {
        FhirAppointmentSummary older =
                appointment("old", "fulfilled", NOW.minus(Duration.ofDays(10)), null, null, null, List.of());
        FhirAppointmentSummary newer =
                appointment("new", "FULFILLED", NOW.minus(Duration.ofDays(2)), null, null, null, List.of());
        FhirAppointmentSummary booked =
                appointment("booked", "booked", NOW.minus(Duration.ofDays(1)), null, null, null, List.of());
        FhirAppointmentSummary missingStart = appointment("no-start", "fulfilled", null, null, null, null, List.of());

        List<FhirAppointmentSummary> result =
                FhirAppointments.filterAndSortFulfilledDescending(List.of(older, booked, missingStart, newer));

        assertThat(result).extracting(FhirAppointmentSummary::fhirId).containsExactly("new", "old");
    }

    @Test
    void resolvesClinicianAndClinicNamesWithExpectedPrecedence() {
        FhirAppointmentSummary appt =
                appointment("a1", "booked", NOW, null, "Actor Display", "Appointment Clinic", List.of());
        FhirPractitionerDetails prac = new FhirPractitionerDetails("p1", "Dr. Thorne, MD", List.of("MD"));
        FhirPractitionerDetails blankPrac = new FhirPractitionerDetails("p2", "   ", List.of());
        FhirAppointmentSummary blankActor = appointment("a2", "booked", NOW, null, "  ", null, List.of());
        FhirLocationDetails loc = new FhirLocationDetails("l1", "Spine Center", null, null, null, false);
        FhirLocationDetails blankLoc = new FhirLocationDetails("l2", " ", null, null, null, false);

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
        FhirAppointmentSummary appt =
                appointment("a1", "booked", NOW, null, null, null, List.of("Fallback Appt Specialty"));
        List<FhirPractitionerRoleDetails> roles = List.of(
                new FhirPractitionerRoleDetails(
                        "r1", "p1", List.of("Physician"), List.of("Internal Medicine"), List.of(), List.of()),
                new FhirPractitionerRoleDetails(
                        "r2", "p1", List.of("Surgeon"), List.of("Orthopedic Spine"), List.of(), List.of()));

        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, roles, s -> s.contains("Spine")))
                .isEqualTo("Surgeon · Orthopedic Spine");
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, roles, s -> s.contains("Nonexistent")))
                .isEqualTo("Physician · Internal Medicine");
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, List.of(), s -> true))
                .isEqualTo("Fallback Appt Specialty");

        FhirPractitionerRoleDetails sameRoleAndSpecialty = new FhirPractitionerRoleDetails(
                "r3", "p1", List.of("Physical Therapy"), List.of("physical therapy"), List.of(), List.of());
        assertThat(FhirAppointments.resolveRoleOrSpecialty(appt, List.of(sameRoleAndSpecialty), s -> true))
                .isEqualTo("physical therapy");
    }

    @Test
    void selectsNewestMatchingActiveReferralAndHandlesBlankTextHelpers() {
        FhirReferralSummary inactive = new FhirReferralSummary(
                "ref-inactive",
                "completed",
                NOW.plus(Duration.ofDays(5)),
                null,
                List.of(),
                List.of("Spine"),
                List.of(),
                null);
        FhirReferralSummary nonMatching = new FhirReferralSummary(
                "ref-other", "active", NOW.plus(Duration.ofDays(4)), null, List.of(), List.of("Derm"), List.of(), null);
        FhirReferralSummary undated = new FhirReferralSummary(
                "ref-undated", "active", null, null, List.of(), List.of("Spine"), List.of(), null);
        FhirReferralSummary older = new FhirReferralSummary(
                "ref-older",
                "active",
                NOW.minus(Duration.ofDays(2)),
                null,
                List.of(),
                List.of("Spine"),
                List.of(),
                null);
        FhirReferralSummary newest = new FhirReferralSummary(
                "ref-newest",
                "ACTIVE",
                NOW.minus(Duration.ofHours(1)),
                null,
                List.of(),
                List.of("Spine"),
                List.of(),
                null);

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
    }

    private static FhirAppointmentSummary appointment(
            String id,
            String status,
            @Nullable Instant start,
            @Nullable Instant end,
            @Nullable String practitionerDisplay,
            @Nullable String locationDisplay,
            List<String> specialties) {
        return new FhirAppointmentSummary(
                id,
                status,
                start,
                end,
                null,
                null,
                List.of("Appointment"),
                List.of(),
                specialties,
                List.of(),
                "p1",
                practitionerDisplay,
                "l1",
                locationDisplay,
                false);
    }
}
