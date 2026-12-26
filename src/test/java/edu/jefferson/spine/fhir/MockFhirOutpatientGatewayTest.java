package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.OutpatientProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MockFhirOutpatientGateway} covering both {@code Elena Vance} (scheduled MD
 * and PA-C spine visits) and {@code Jordan Ellis} (unscheduled active spine referral).
 */
class MockFhirOutpatientGatewayTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2027-01-01T14:00:00Z"), ZoneOffset.UTC);

    @Test
    void returnsTwoUpcomingSpineVisitsAndLocationDetailsForElenaVance() {
        MockFhirOutpatientGateway gateway = new MockFhirOutpatientGateway(FIXED_CLOCK, OutpatientProperties.defaults());
        LocalDate fromDate = LocalDate.of(2027, 1, 1);

        List<FhirAppointmentSummary> visits = gateway.fetchAppointments(
                MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID, "dev-mock-token", "appointment", fromDate);
        List<FhirAppointmentSummary> surgeries = gateway.fetchAppointments(
                MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID, "dev-mock-token", "surgery", fromDate);

        assertThat(visits).hasSize(2);
        assertThat(surgeries).isEmpty();

        FhirAppointmentSummary surgeonVisit = visits.getFirst();
        assertThat(surgeonVisit.practitionerDisplay()).isEqualTo("Dr. Marcus Thorne, MD");
        assertThat(surgeonVisit.virtualIndicator()).isFalse();
        assertThat(surgeonVisit.start()).isAfter(FIXED_CLOCK.instant());

        FhirAppointmentSummary paVisit = visits.get(1);
        assertThat(paVisit.practitionerDisplay()).contains("PA-C");
        assertThat(paVisit.virtualIndicator()).isTrue();
        assertThat(paVisit.start()).isAfter(surgeonVisit.start());

        Optional<FhirPractitionerDetails> surgeon =
                gateway.fetchPractitioner(requireNonNullId(surgeonVisit.practitionerId()), "dev-mock-token");
        assertThat(surgeon).isPresent();
        assertThat(surgeon.get().displayName()).isEqualTo("Dr. Marcus Thorne, MD");

        List<FhirPractitionerRoleDetails> surgeonRoles =
                gateway.fetchPractitionerRoles(requireNonNullId(surgeonVisit.practitionerId()), "dev-mock-token");
        assertThat(surgeonRoles).isNotEmpty();
        assertThat(surgeonRoles.getFirst().specialties()).contains("Orthopedic Spine");

        Optional<FhirLocationDetails> physical =
                gateway.fetchLocation(requireNonNullId(surgeonVisit.locationId()), "dev-mock-token");
        assertThat(physical).isPresent();
        assertThat(physical.get().streetAddress()).isEqualTo("111 S. 11th St, Suite 400");
        assertThat(physical.get().formattedAddress()).isEqualTo("111 S. 11th St, Suite 400, Philadelphia, PA 19107");
        assertThat(physical.get().phone()).isEqualTo("215-955-7000");
        assertThat(physical.get().virtualLocation()).isFalse();

        Optional<FhirLocationDetails> virtual =
                gateway.fetchLocation(requireNonNullId(paVisit.locationId()), "dev-mock-token");
        assertThat(virtual).isPresent();
        assertThat(virtual.get().streetAddress()).isNull();
        assertThat(virtual.get().virtualLocation()).isTrue();

        assertThat(gateway.fetchActiveReferrals(MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID, "dev-mock-token"))
                .isEmpty();
    }

    @Test
    void returnsNoVisitsAndOneActiveSpineReferralForJordanEllis() {
        MockFhirOutpatientGateway gateway = new MockFhirOutpatientGateway(FIXED_CLOCK, OutpatientProperties.defaults());
        LocalDate fromDate = LocalDate.of(2027, 1, 1);

        assertThat(gateway.fetchAppointments(
                        MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        "dev-mock-token",
                        "appointment",
                        fromDate))
                .isEmpty();
        assertThat(gateway.fetchAppointments(
                        MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, "dev-mock-token", "surgery", fromDate))
                .isEmpty();

        List<FhirReferralSummary> referrals =
                gateway.fetchActiveReferrals(MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, "dev-mock-token");
        assertThat(referrals).hasSize(1);
        assertThat(referrals.getFirst().status()).isEqualTo("active");
        assertThat(referrals.getFirst().requesterDisplay()).isNotBlank();
        assertThat(referrals.getFirst().performerDisplays()).anyMatch(p -> p.contains("Jefferson Spine"));
    }

    private static String requireNonNullId(@Nullable String value) {
        assertThat(value).isNotNull().isNotBlank();
        return java.util.Objects.requireNonNull(value);
    }
}
