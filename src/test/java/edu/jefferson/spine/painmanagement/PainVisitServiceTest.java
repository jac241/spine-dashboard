package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainVisitService} verifying upcoming-only filtering, location scoping,
 * conditional {@code ServiceRequest} fallback, single and multi-visit ordering, post-location
 * exclusion re-filtering, fail-fast {@code 401} sibling cancellation, and non-{@code 401} outage
 * wrapping.
 */
class PainVisitServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Test
    void visitScheduledSingleSkipsReferralsFiltersNoiseAndScopesLocations() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary painVisit = appointment(
                "pain-1",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Injection follow-up",
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        FhirAppointmentSummary pastPainVisit = appointment(
                "pain-past",
                "booked",
                Instant.parse("2027-01-06T14:00:00Z"),
                Instant.parse("2027-01-06T14:30:00Z"),
                "Earlier visit",
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        FhirAppointmentSummary spineVisit = appointment(
                "spine-1",
                "booked",
                Instant.parse("2027-01-07T15:30:00Z"),
                Instant.parse("2027-01-07T16:00:00Z"),
                "Spine consult",
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        FhirAppointmentSummary ptVisit = appointment(
                "pt-1",
                "booked",
                Instant.parse("2027-01-08T15:30:00Z"),
                Instant.parse("2027-01-08T16:15:00Z"),
                "Spine PT",
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                "prac-pt",
                "Alex Rivera, PT, DPT",
                "loc-pt",
                "Moss-Magee Spine PT",
                false);

        gateway.appointments = List.of(painVisit, pastPainVisit, spineVisit, ptVisit);
        gateway.practitioners.put(
                "prac-nair", new FhirPractitionerDetails("prac-nair", "Dr. Priya Nair, MD", List.of()));
        gateway.roles.put(
                "prac-nair",
                List.of(new FhirPractitionerRoleDetails(
                        "role-nair",
                        "prac-nair",
                        List.of("Pain Specialist"),
                        List.of("Pain Management"),
                        List.of(),
                        List.of())));
        gateway.locations.put(
                "loc-pain",
                new FhirLocationDetails(
                        "loc-pain",
                        "Jefferson Pain Center",
                        "909 Walnut St, Suite 200",
                        "909 Walnut St, Suite 200, Philadelphia, PA 19107",
                        "215-955-6500",
                        false));

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));
        PainVisitsOverview overview = service.loadVisits("pat-elena", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.activeReferral()).isNull();
        assertThat(overview.upcomingVisits()).hasSize(1);
        PainVisit visit = overview.upcomingVisits().getFirst();
        assertThat(visit.fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(visit.clinicianName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(visit.clinicName()).isEqualTo("Jefferson Pain Center");
        assertThat(visit.clinicPhone()).isEqualTo("215-955-6500");

        assertThat(gateway.requestedLocationIds).containsExactly("loc-pain");
        assertThat(gateway.referralCalls.get()).isZero();
        assertThat(gateway.requestedServiceCategories).containsExactly("appointment");
        assertThat(gateway.requestedStatuses).containsExactly(List.of("booked", "arrived", "checked-in"));
        assertThat(gateway.requestedFromDates).containsExactly(LocalDate.of(2027, 1, 6));
    }

    @Test
    void visitScheduledMultipleSortsChronologicallyAscendingAndSummaryHighlightsEarliest() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary laterPmr = appointment(
                "pmr-2",
                "booked",
                Instant.parse("2027-01-20T18:00:00Z"),
                Instant.parse("2027-01-20T18:30:00Z"),
                "Epidural injection follow-up",
                List.of("PM&R"),
                List.of("Physiatry"),
                "prac-pmr",
                "Dr. Physiatry, MD",
                "loc-pmr",
                "Jefferson PM&R Clinic",
                false);
        FhirAppointmentSummary earlierPain = appointment(
                "pain-1",
                "booked",
                Instant.parse("2027-01-12T15:00:00Z"),
                Instant.parse("2027-01-12T15:30:00Z"),
                "Initial pain consult",
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        gateway.appointments = List.of(laterPmr, earlierPain);

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));
        PainVisitsSummary summary = service.loadSummary("pat-multi", FhirCallContext.epic("tok"));

        assertThat(summary.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.nextVisit()).isNotNull();
        assertThat(summary.nextVisit().fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(summary.activeReferral()).isNull();
        assertThat(gateway.referralCalls.get()).isZero();
    }

    @Test
    void postLocationExclusionTriggersConditionalServiceRequestFallback() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary ambiguousPain = appointment(
                "pain-late-ex",
                "booked",
                Instant.parse("2027-01-10T15:00:00Z"),
                Instant.parse("2027-01-10T15:30:00Z"),
                "Pain evaluation",
                List.of("Pain Management"),
                List.of(),
                "prac-1",
                "Dr. Clinic",
                "loc-pt",
                "Building A",
                false);
        gateway.appointments = List.of(ambiguousPain);
        gateway.locations.put(
                "loc-pt",
                new FhirLocationDetails("loc-pt", "Moss-Magee Physical Therapy", "1513 Race St", null, null, false));
        gateway.referrals = List.of(
                new FhirReferralSummary(
                        "ref-pain-old",
                        "active",
                        Instant.parse("2026-12-10T12:00:00Z"),
                        "Dr. Hannah Lee, MD",
                        List.of("Pain Management"),
                        List.of("Older Pain Consult"),
                        List.of("Jefferson Pain Center"),
                        null),
                new FhirReferralSummary(
                        "ref-pain-completed",
                        "completed",
                        Instant.parse("2026-12-30T12:00:00Z"),
                        "Dr. Hannah Lee, MD",
                        List.of("Pain Management"),
                        List.of("Completed Pain Consult"),
                        List.of("Jefferson Pain Center"),
                        null),
                new FhirReferralSummary(
                        "ref-spine",
                        "active",
                        Instant.parse("2026-12-29T12:00:00Z"),
                        "Dr. Hannah Lee, MD",
                        List.of("Neurosurgery"),
                        List.of("Spine Consultation"),
                        List.of("Jefferson Spine Clinic"),
                        null),
                new FhirReferralSummary(
                        "ref-pain-new",
                        "active",
                        Instant.parse("2026-12-28T14:00:00Z"),
                        "Dr. Hannah Lee, MD",
                        List.of("Pain Management"),
                        List.of("Pain Management Consultation"),
                        List.of("Jefferson Pain Center"),
                        "Lumbar pain"));

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));
        PainVisitsOverview overview = service.loadVisits("pat-jordan", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.READY_TO_SCHEDULE);
        assertThat(overview.upcomingVisits()).isEmpty();
        assertThat(overview.activeReferral()).isNotNull();
        assertThat(overview.activeReferral().fhirReferralId()).isEqualTo("ref-pain-new");
        assertThat(overview.activeReferral().description()).isEqualTo("Pain Management Consultation");
        assertThat(gateway.referralCalls.get()).isEqualTo(1);
    }

    @Test
    void returnsNotScheduledWhenNoUpcomingVisitsOrMatchingReferralsExist() {
        StubGateway gateway = new StubGateway();
        gateway.appointments = List.of();
        gateway.referrals = List.of(new FhirReferralSummary(
                "ref-pt",
                "active",
                Instant.parse("2026-12-28T14:00:00Z"),
                "Dr. Lee",
                List.of("Physical Therapy"),
                List.of("Moss-Magee Spine PT"),
                List.of("Moss-Magee Spine PT"),
                null));

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));
        PainVisitsOverview overview = service.loadVisits("pat-empty", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThat(overview.upcomingVisits()).isEmpty();
        assertThat(overview.activeReferral()).isNull();
        assertThat(gateway.referralCalls.get()).isEqualTo(1);
    }

    @Test
    void propagates401AndCancelsInFlightSiblingSubtask() {
        StubGateway gateway = new StubGateway();
        gateway.appointments = List.of(appointment(
                "pain-1",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Pain follow-up",
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false));
        CountDownLatch siblingStarted = new CountDownLatch(1);
        AtomicBoolean siblingInterrupted = new AtomicBoolean(false);
        gateway.onFetchPractitioner = id -> {
            siblingStarted.countDown();
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException ex) {
                siblingInterrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        };
        gateway.onFetchPractitionerRoles = id -> {
            try {
                siblingStarted.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            throw new FhirUnauthorizedException("Expired token");
        };

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));

        assertThatThrownBy(() -> service.loadVisits("pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(siblingInterrupted.get()).isTrue();
    }

    @Test
    void wrapsNon401FailureInFhirDataUnavailableException() {
        StubGateway gateway = new StubGateway();
        gateway.onFetchAppointments = () -> {
            throw new RuntimeException("Upstream 500");
        };

        PainVisitService service = newService(gateway, Duration.ofSeconds(5));

        assertThatThrownBy(() -> service.loadVisits("pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private static PainVisitService newService(StubGateway gateway, Duration socketTimeout) {
        FhirProperties fhirProps =
                new FhirProperties("https://example.invalid/FHIR/R4", null, Duration.ofSeconds(2), socketTimeout);
        FhirAppointmentLoader loader = new FhirAppointmentLoader(gateway, new FhirCallScope(fhirProps));
        PainManagementVisitClassifier classifier =
                new PainManagementVisitClassifier(PainManagementProperties.defaults());
        return new PainVisitService(loader, classifier, OutpatientProperties.defaults(), FIXED_CLOCK);
    }

    private static FhirAppointmentSummary appointment(
            String id,
            String status,
            Instant start,
            Instant end,
            String description,
            List<String> serviceTypes,
            List<String> specialties,
            String practitionerId,
            String practitionerDisplay,
            String locationId,
            String locationDisplay,
            boolean virtualIndicator) {
        return new FhirAppointmentSummary(
                id,
                status,
                start,
                end,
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

    private static final class StubGateway implements FhirOutpatientGateway {
        List<FhirAppointmentSummary> appointments = List.of();
        Map<String, FhirPractitionerDetails> practitioners = new ConcurrentHashMap<>();
        Map<String, List<FhirPractitionerRoleDetails>> roles = new ConcurrentHashMap<>();
        Map<String, FhirLocationDetails> locations = new ConcurrentHashMap<>();
        List<FhirReferralSummary> referrals = List.of();
        List<String> requestedLocationIds = new CopyOnWriteArrayList<>();
        List<String> requestedServiceCategories = new CopyOnWriteArrayList<>();
        List<List<String>> requestedStatuses = new CopyOnWriteArrayList<>();
        List<LocalDate> requestedFromDates = new CopyOnWriteArrayList<>();
        AtomicInteger referralCalls = new AtomicInteger();

        @Nullable
        Runnable onFetchAppointments;

        @Nullable
        Function<String, Optional<FhirPractitionerDetails>> onFetchPractitioner;

        @Nullable
        Function<String, List<FhirPractitionerRoleDetails>> onFetchPractitionerRoles;

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId,
                FhirCallContext callContext,
                String serviceCategory,
                Collection<String> statuses,
                LocalDate fromDate) {
            requestedServiceCategories.add(serviceCategory);
            requestedStatuses.add(List.copyOf(statuses));
            requestedFromDates.add(fromDate);
            if (onFetchAppointments != null) {
                onFetchAppointments.run();
            }
            return appointments;
        }

        @Override
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
            if (onFetchPractitioner != null) {
                return onFetchPractitioner.apply(practitionerId);
            }
            return Optional.ofNullable(practitioners.get(practitionerId));
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
                String practitionerId, FhirCallContext callContext) {
            if (onFetchPractitionerRoles != null) {
                return onFetchPractitionerRoles.apply(practitionerId);
            }
            return roles.getOrDefault(practitionerId, List.of());
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
            requestedLocationIds.add(locationId);
            return Optional.ofNullable(locations.get(locationId));
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
            referralCalls.incrementAndGet();
            return referrals;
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
    }
}
