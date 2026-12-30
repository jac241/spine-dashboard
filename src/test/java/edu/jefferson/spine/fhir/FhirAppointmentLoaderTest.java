package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FhirAppointmentLoader}'s shared upcoming-visit and conditional
 * active-referral resolution pipeline.
 */
class FhirAppointmentLoaderTest {

    private static final Instant NOW = Instant.parse("2027-01-06T15:00:00Z");
    private static final LocalDate CLINIC_TODAY = LocalDate.of(2027, 1, 6);
    private static final FhirVisitClassifier CLASSIFIER = new FhirVisitClassifier(
            FhirVisitClassificationRules.builder()
                    .departmentNames(List.of("Spine"))
                    .specialties(List.of("Spine", "Neurosurgery"))
                    .serviceTypes(List.of("Spine"))
                    .referralKeywords(List.of("Spine", "Neurosurgery"))
                    .exclusions(List.of("Physical Therapy", "PT"))
                    .telehealthKeywords(List.of("Video", "Telehealth"))
                    .build(),
            new FhirVisitClassifier.MatchOptions(false, false));

    @Test
    void deduplicatesPractitionersFiltersLateLocationsAndSkipsReferralsWhenVisitsRemain() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary firstSpine = FhirAppointmentSummary.builder("a-1", "booked")
                .start(Instant.parse("2027-01-07T15:00:00Z"))
                .end(Instant.parse("2027-01-07T15:30:00Z"))
                .description("MRI Review")
                .appointmentType("Spine Consult")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Spine"))
                .specialties(List.of("Neurosurgery"))
                .practitionerId("prac-1")
                .practitionerDisplay("Actor One")
                .locationId("loc-spine")
                .locationDisplay("Jefferson Spine")
                .build();
        FhirAppointmentSummary secondSpineExcludedLate = FhirAppointmentSummary.builder("a-2", "booked")
                .start(Instant.parse("2027-01-08T15:00:00Z"))
                .end(Instant.parse("2027-01-08T15:30:00Z"))
                .description("Spine Rehab")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("prac-1")
                .practitionerDisplay("Actor One")
                .locationId("loc-pt")
                .locationDisplay("Building A")
                .build();
        FhirAppointmentSummary nonSpine = FhirAppointmentSummary.builder("a-3", "booked")
                .start(Instant.parse("2027-01-09T15:00:00Z"))
                .end(Instant.parse("2027-01-09T15:30:00Z"))
                .description("Annual Physical")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Primary Care"))
                .specialties(List.of("Internal Medicine"))
                .practitionerId("prac-2")
                .practitionerDisplay("Dr. PCP")
                .locationId("loc-pcp")
                .locationDisplay("Primary Care")
                .build();
        gateway.appointments = List.of(secondSpineExcludedLate, nonSpine, firstSpine);
        gateway.practitioners.put("prac-1", new FhirPractitionerDetails("prac-1", "Dr. Thorne, MD", List.of("MD")));
        gateway.roles.put(
                "prac-1",
                List.of(FhirPractitionerRoleDetails.builder("r-1")
                        .practitionerId("prac-1")
                        .roles(List.of("Surgeon"))
                        .specialties(List.of("Orthopedic Spine"))
                        .locationIds(List.of("loc-spine"))
                        .locationDisplays(List.of("Jefferson Spine"))
                        .build()));
        gateway.locations.put(
                "loc-spine",
                FhirLocationDetails.builder("loc-spine")
                        .name("Jefferson Spine Clinic")
                        .streetAddress("111 S 11th St")
                        .formattedAddress("111 S 11th St, Philadelphia, PA 19107")
                        .phone("215-955-7000")
                        .build());
        gateway.locations.put(
                "loc-pt",
                FhirLocationDetails.builder("loc-pt")
                        .name("Moss-Magee Physical Therapy")
                        .build());

        FhirAppointmentLoader loader = createLoader(gateway);
        FhirUpcomingVisitResolution resolution = loader.loadUpcomingVisitsAndReferral(
                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Spine Care Team");

        assertThat(gateway.practitionerCounts.get("prac-1")).isNotNull().hasValue(1);
        assertThat(gateway.roleCounts.get("prac-1")).isNotNull().hasValue(1);
        assertThat(gateway.practitionerCounts.get("prac-2")).isNotNull().hasValue(1);
        assertThat(gateway.locationCalls).containsExactlyInAnyOrder("loc-spine", "loc-pt");
        assertThat(gateway.referralCalls.get()).isZero();

        assertThat(resolution.activeReferral()).isNull();
        assertThat(resolution.upcomingVisits()).hasSize(1);
        FhirResolvedUpcomingVisit visit = resolution.upcomingVisits().getFirst();
        assertThat(visit.fhirAppointmentId()).isEqualTo("a-1");
        assertThat(visit.clinicianName()).isEqualTo("Dr. Thorne, MD");
        assertThat(visit.clinicianRoleOrSpecialty()).isEqualTo("Surgeon · Orthopedic Spine");
        assertThat(visit.clinicName()).isEqualTo("Jefferson Spine Clinic");
        assertThat(visit.streetAddress()).isEqualTo("111 S 11th St");
        assertThat(visit.formattedAddress()).isEqualTo("111 S 11th St, Philadelphia, PA 19107");
        assertThat(visit.clinicPhone()).isEqualTo("215-955-7000");
        assertThat(visit.visitSummary()).isEqualTo("Spine Consult");
        assertThat(visit.telehealth()).isFalse();
    }

    @Test
    void fetchesActiveReferralWhenAllCandidatesAreExcludedInStage3() {
        StubGateway gateway = new StubGateway();
        gateway.appointments = List.of(FhirAppointmentSummary.builder("a-late-pt", "booked")
                .start(Instant.parse("2027-01-08T15:00:00Z"))
                .end(Instant.parse("2027-01-08T15:30:00Z"))
                .description("Spine Visit")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("prac-1")
                .practitionerDisplay("Provider")
                .locationId("loc-pt")
                .locationDisplay("Building A")
                .build());
        gateway.locations.put(
                "loc-pt",
                FhirLocationDetails.builder("loc-pt")
                        .name("Moss-Magee Physical Therapy")
                        .build());
        gateway.referrals = List.of(
                FhirReferralSummary.builder("ref-old", "active")
                        .authoredOn(Instant.parse("2026-12-01T10:00:00Z"))
                        .requesterDisplay("Dr. Old")
                        .categories(List.of("Referral"))
                        .codes(List.of("Spine Consult"))
                        .performerDisplays(List.of("Jefferson Spine"))
                        .build(),
                FhirReferralSummary.builder("ref-new", "active")
                        .authoredOn(Instant.parse("2026-12-15T10:00:00Z"))
                        .requesterDisplay("Dr. New")
                        .categories(List.of("Referral"))
                        .codes(List.of("Neurosurgery Consult"))
                        .performerDisplays(List.of("Jefferson Neurosurgery"))
                        .reasonText("Radiculopathy")
                        .build(),
                FhirReferralSummary.builder("ref-pt", "active")
                        .authoredOn(Instant.parse("2026-12-20T10:00:00Z"))
                        .requesterDisplay("Dr. PT")
                        .categories(List.of("Physical Therapy"))
                        .codes(List.of("Spine PT"))
                        .performerDisplays(List.of("Moss-Magee"))
                        .build());

        FhirUpcomingVisitResolution resolution = createLoader(gateway)
                .loadUpcomingVisitsAndReferral(
                        "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Spine Care Team");

        assertThat(resolution.upcomingVisits()).isEmpty();
        assertThat(gateway.referralCalls.get()).isEqualTo(1);
        assertThat(resolution.activeReferral()).isNotNull();
        assertThat(resolution.activeReferral().fhirReferralId()).isEqualTo("ref-new");
        assertThat(resolution.activeReferral().requesterDisplay()).isEqualTo("Dr. New");
        assertThat(resolution.activeReferral().targetDisplay()).isEqualTo("Jefferson Neurosurgery");
        assertThat(resolution.activeReferral().description()).isEqualTo("Neurosurgery Consult");
    }

    @Test
    void sortsResolvedVisitsChronologicallyWhenEnrichingUnsortedInput() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary laterVisit = FhirAppointmentSummary.builder("a-later", "booked")
                .start(Instant.parse("2027-01-10T15:00:00Z"))
                .end(Instant.parse("2027-01-10T15:30:00Z"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("prac-1")
                .practitionerDisplay("Dr. Later")
                .locationId("loc-spine")
                .locationDisplay("Jefferson Spine")
                .build();
        FhirAppointmentSummary earlierVisit = FhirAppointmentSummary.builder("a-earlier", "booked")
                .start(Instant.parse("2027-01-07T15:00:00Z"))
                .end(Instant.parse("2027-01-07T15:30:00Z"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("prac-1")
                .practitionerDisplay("Dr. Earlier")
                .locationId("loc-spine")
                .locationDisplay("Jefferson Spine")
                .build();
        gateway.locations.put(
                "loc-spine",
                FhirLocationDetails.builder("loc-spine")
                        .name("Jefferson Spine Clinic")
                        .build());

        FhirUpcomingVisitResolution resolution = createLoader(gateway)
                .enrichUpcomingVisitsAndReferral(
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        List.of(laterVisit, earlierVisit),
                        PractitionerDirectory.empty(),
                        CLASSIFIER,
                        "Spine Care Team");

        assertThat(resolution.upcomingVisits())
                .extracting(FhirResolvedUpcomingVisit::fhirAppointmentId)
                .containsExactly("a-earlier", "a-later");
        assertThat(resolution.activeReferral()).isNull();
    }

    @Test
    void propagates401WrapsNon401AndPreservesIllegalStateForDisabledDemo() {
        FhirAppointmentSummary spineAppt = FhirAppointmentSummary.builder("a-1", "booked")
                .start(Instant.parse("2027-01-08T15:00:00Z"))
                .end(Instant.parse("2027-01-08T15:30:00Z"))
                .description("Spine Visit")
                .serviceCategories(List.of("Appointment"))
                .serviceTypes(List.of("Spine"))
                .practitionerId("prac-1")
                .practitionerDisplay("Provider")
                .locationId("loc-1")
                .locationDisplay("Jefferson Spine")
                .build();

        StubGateway appt401 = new StubGateway();
        appt401.appointmentFailure = new FhirUnauthorizedException("401 appointment");
        assertThatThrownBy(() -> createLoader(appt401)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway prac401 = new StubGateway();
        prac401.appointments = List.of(spineAppt);
        prac401.practitionerFailure = new FhirUnauthorizedException("401 practitioner");
        assertThatThrownBy(() -> createLoader(prac401)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway loc401 = new StubGateway();
        loc401.appointments = List.of(spineAppt);
        loc401.locationFailure = new FhirUnauthorizedException("401 location");
        assertThatThrownBy(() -> createLoader(loc401)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway ref401 = new StubGateway();
        ref401.referralFailure = new FhirUnauthorizedException("401 referral");
        assertThatThrownBy(() -> createLoader(ref401)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway appt500 = new StubGateway();
        appt500.appointmentFailure = new RuntimeException("500 appointment");
        assertThatThrownBy(() -> createLoader(appt500)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway loc500 = new StubGateway();
        loc500.appointments = List.of(spineAppt);
        loc500.locationFailure = new RuntimeException("500 location");
        assertThatThrownBy(() -> createLoader(loc500)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway ref500 = new StubGateway();
        ref500.referralFailure = new RuntimeException("500 referral");
        assertThatThrownBy(() -> createLoader(ref500)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.epic("tok"), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway demoDisabled = new StubGateway();
        demoDisabled.appointmentFailure =
                new IllegalStateException("Demo FHIR server is disabled when spine.demo.enabled=false");
        assertThatThrownBy(() -> createLoader(demoDisabled)
                        .loadUpcomingVisitsAndReferral(
                                "pat-1", FhirCallContext.demo(), CLINIC_TODAY, NOW, CLASSIFIER, "Team"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
    }

    private static FhirAppointmentLoader createLoader(FhirOutpatientGateway gateway) {
        return new FhirAppointmentLoader(
                gateway,
                new FhirCallScope(new FhirProperties(
                        "https://fhir.example/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(2))));
    }

    private static class StubGateway implements FhirOutpatientGateway {
        List<FhirAppointmentSummary> appointments = List.of();
        Map<String, FhirPractitionerDetails> practitioners = new ConcurrentHashMap<>();
        Map<String, List<FhirPractitionerRoleDetails>> roles = new ConcurrentHashMap<>();
        Map<String, FhirLocationDetails> locations = new ConcurrentHashMap<>();
        List<FhirReferralSummary> referrals = List.of();

        @Nullable
        RuntimeException appointmentFailure;

        @Nullable
        RuntimeException practitionerFailure;

        @Nullable
        RuntimeException locationFailure;

        @Nullable
        RuntimeException referralFailure;

        final Map<String, AtomicInteger> practitionerCounts = new ConcurrentHashMap<>();
        final Map<String, AtomicInteger> roleCounts = new ConcurrentHashMap<>();
        final List<String> locationCalls = new CopyOnWriteArrayList<>();
        final AtomicInteger referralCalls = new AtomicInteger();

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
            if (appointmentFailure != null) {
                throw appointmentFailure;
            }
            return appointments;
        }

        @Override
        public List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public List<FhirMedicationRequestSummary> fetchMedicationRequests(
                String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId,
                FhirCallContext callContext,
                String serviceCategory,
                Collection<String> statuses,
                LocalDate fromDate) {
            return fetchAppointments(fhirPatientId, callContext, serviceCategory, fromDate);
        }

        @Override
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
            practitionerCounts
                    .computeIfAbsent(practitionerId, k -> new AtomicInteger())
                    .incrementAndGet();
            if (practitionerFailure != null) {
                throw practitionerFailure;
            }
            return Optional.ofNullable(practitioners.get(practitionerId));
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
                String practitionerId, FhirCallContext callContext) {
            roleCounts.computeIfAbsent(practitionerId, k -> new AtomicInteger()).incrementAndGet();
            return roles.getOrDefault(practitionerId, List.of());
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
            locationCalls.add(locationId);
            if (locationFailure != null) {
                throw locationFailure;
            }
            return Optional.ofNullable(locations.get(locationId));
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
            referralCalls.incrementAndGet();
            if (referralFailure != null) {
                throw referralFailure;
            }
            return referrals;
        }
    }
}
