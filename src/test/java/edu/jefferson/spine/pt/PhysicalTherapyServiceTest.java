package edu.jefferson.spine.pt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PhysicalTherapyService} covering all four PT states, stateless pagination
 * ({@code 5 + 5 + 2}) and bounds normalization, {@code ServiceRequest} skipping, slice-scoped
 * Stage 3 {@code Location} reads, post-location exclusion re-check, fail-fast {@code 401}
 * cancellation, {@code IllegalStateException} propagation, and non-{@code 401} wrapping.
 */
class PhysicalTherapyServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T15:00:00Z"); // Jan 1, 10:00 AM EST
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Test
    void loadsUpcomingAndCompletedWithSliceScopedLocationsAndSkipsServiceRequest() {
        StubGateway gateway = new StubGateway();
        List<FhirAppointmentSummary> all = new ArrayList<>();
        // 2 upcoming PT visits
        all.add(ptAppt("pt-up-2", "booked", FIXED_NOW.plus(Duration.ofDays(13)), "loc-up-2", "Moss-Magee Chestnut"));
        all.add(ptAppt("pt-up-1", "booked", FIXED_NOW.plus(Duration.ofDays(6)), "loc-up-1", "Moss-Magee Race"));
        // Noise statuses and non-PT appointments
        all.add(ptAppt("pt-cancelled", "cancelled", FIXED_NOW.plus(Duration.ofDays(3)), "loc-up-1", "Moss-Magee"));
        all.add(ptAppt("pt-noshow", "noshow", FIXED_NOW.minus(Duration.ofDays(2)), "loc-up-1", "Moss-Magee"));
        all.add(new FhirAppointmentSummary(
                "spine-1",
                "booked",
                FIXED_NOW.plus(Duration.ofDays(5)),
                FIXED_NOW.plus(Duration.ofDays(5)).plus(Duration.ofMinutes(30)),
                "Spine Consultation",
                "Follow-up",
                List.of("Appointment"),
                List.of("Spine"),
                List.of("Orthopedic Spine"),
                List.of(),
                "prac-thorne",
                "Dr. Thorne",
                "loc-spine",
                "Jefferson Spine Clinic",
                false));
        // 12 completed PT sessions with distinct location IDs so we verify slice-only Stage 3 reads
        for (int i = 1; i <= 12; i++) {
            all.add(ptAppt(
                    "pt-past-" + i,
                    "fulfilled",
                    FIXED_NOW.minus(Duration.ofDays(i * 4L)),
                    "loc-past-" + i,
                    "Moss-Magee PT"));
            gateway.locations.put(
                    "loc-past-" + i,
                    new FhirLocationDetails(
                            "loc-past-" + i, "Moss-Magee PT #" + i, "1513 Race St", "1513 Race St", null, false));
        }
        gateway.appointments = all;
        gateway.locations.put(
                "loc-up-1",
                new FhirLocationDetails(
                        "loc-up-1",
                        "Moss-Magee Spine PT",
                        "1513 Race St",
                        "1513 Race St, Philadelphia, PA 19102",
                        "215-587-3000",
                        false));
        gateway.locations.put(
                "loc-up-2",
                new FhirLocationDetails(
                        "loc-up-2",
                        "Moss-Magee PT — Chestnut St",
                        "833 Chestnut St",
                        "833 Chestnut St, Philadelphia, PA 19107",
                        "215-587-3100",
                        false));

        PhysicalTherapyService service = createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2));

        // 1. Summary fetches Location only for next upcoming PT visit and skips ServiceRequest
        PtSummary summary = service.loadSummary("mock-elena-vance", FhirCallContext.demo());
        assertThat(gateway.lastFromDate).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(gateway.lastStatuses).containsExactly("booked", "arrived", "checked-in", "fulfilled");
        assertThat(gateway.locationCalls).containsExactly("loc-up-1");
        assertThat(gateway.referralCalls.get()).isEqualTo(0);
        assertThat(summary.status()).isEqualTo(PtStatus.UPCOMING_AND_COMPLETED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.completedCount()).isEqualTo(12);
        assertThat(summary.primaryClinicName()).isEqualTo("Moss-Magee Spine PT");
        assertThat(summary.nextVisitAt()).isEqualTo(FIXED_NOW.plus(Duration.ofDays(6)));
        assertThat(summary.latestCompletedAt()).isEqualTo(FIXED_NOW.minus(Duration.ofDays(4)));

        // 2. Full sessions load fetches locations for upcoming + page 1 (1..5) only, skipping pages 2-3 &
        // ServiceRequest
        gateway.locationCalls.clear();
        PtSessions sessions = service.loadSessions("mock-elena-vance", FhirCallContext.demo());
        assertThat(sessions.status()).isEqualTo(PtStatus.UPCOMING_AND_COMPLETED);
        assertThat(sessions.upcomingVisits())
                .extracting(PtSession::fhirAppointmentId)
                .containsExactly("pt-up-1", "pt-up-2");
        assertThat(sessions.upcomingVisits().getFirst().formattedAddress())
                .isEqualTo("1513 Race St, Philadelphia, PA 19102");
        assertThat(sessions.upcomingVisits().getFirst().status()).isEqualTo("booked");
        assertThat(sessions.firstCompletedPage().sessions())
                .extracting(PtSession::visitNumber)
                .containsExactly(12, 11, 10, 9, 8);
        assertThat(sessions.firstCompletedPage().remainingCount()).isEqualTo(7);
        assertThat(sessions.firstCompletedPage().hasMore()).isTrue();
        assertThat(sessions.firstCompletedPage().nextPage()).isEqualTo(2);
        assertThat(gateway.locationCalls)
                .containsExactlyInAnyOrder(
                        "loc-up-1", "loc-up-2", "loc-past-1", "loc-past-2", "loc-past-3", "loc-past-4", "loc-past-5");
        assertThat(gateway.referralCalls.get()).isEqualTo(0);

        // 3. Page 2 -> Visits 7..3 (locations 6..10 and completed-session practitioners only)
        gateway.locationCalls.clear();
        gateway.practitionerCalls.clear();
        PtCompletedPage page2 = service.loadCompletedPage("mock-elena-vance", FhirCallContext.demo(), 2);
        assertThat(page2.sessions()).extracting(PtSession::visitNumber).containsExactly(7, 6, 5, 4, 3);
        assertThat(page2.remainingCount()).isEqualTo(2);
        assertThat(page2.hasMore()).isTrue();
        assertThat(page2.nextPage()).isEqualTo(3);
        assertThat(gateway.locationCalls)
                .containsExactlyInAnyOrder("loc-past-6", "loc-past-7", "loc-past-8", "loc-past-9", "loc-past-10");
        assertThat(gateway.practitionerCalls).containsExactly("prac-rivera");

        // 4. Page 3 -> Visits 2..1 (final page, hasMore = false)
        gateway.locationCalls.clear();
        PtCompletedPage page3 = service.loadCompletedPage("mock-elena-vance", FhirCallContext.demo(), 3);
        assertThat(page3.sessions()).extracting(PtSession::visitNumber).containsExactly(2, 1);
        assertThat(page3.remainingCount()).isEqualTo(0);
        assertThat(page3.hasMore()).isFalse();
        assertThat(gateway.locationCalls).containsExactlyInAnyOrder("loc-past-11", "loc-past-12");

        // 5. Out-of-range page returns empty without Stage 3 calls; non-positive normalizes to page 1
        gateway.locationCalls.clear();
        PtCompletedPage beyond = service.loadCompletedPage("mock-elena-vance", FhirCallContext.demo(), 99);
        assertThat(beyond.sessions()).isEmpty();
        assertThat(beyond.hasMore()).isFalse();
        assertThat(beyond.remainingCount()).isEqualTo(0);
        assertThat(gateway.locationCalls).isEmpty();

        PtCompletedPage normalized = service.loadCompletedPage("mock-elena-vance", FhirCallContext.demo(), 0);
        assertThat(normalized.currentPage()).isEqualTo(1);
        assertThat(normalized.sessions()).extracting(PtSession::visitNumber).containsExactly(12, 11, 10, 9, 8);
    }

    @Test
    void coversUpcomingOnlyReferralActiveAndNoRecordsStates() {
        // UPCOMING_ONLY (Robert Chen)
        StubGateway upcomingOnlyGw = new StubGateway();
        upcomingOnlyGw.appointments = List.of(
                ptAppt("pt-robert", "booked", FIXED_NOW.plus(Duration.ofDays(10)), "loc-pt", "Moss-Magee Spine PT"));
        PhysicalTherapyService upcomingOnlySvc = createService(upcomingOnlyGw, FIXED_CLOCK, Duration.ofSeconds(2));
        PtSessions robert = upcomingOnlySvc.loadSessions("mock-robert-chen", FhirCallContext.demo());
        assertThat(robert.status()).isEqualTo(PtStatus.UPCOMING_ONLY);
        assertThat(robert.upcomingVisits()).hasSize(1);
        assertThat(robert.firstCompletedPage().sessions()).isEmpty();
        assertThat(upcomingOnlyGw.referralCalls.get()).isEqualTo(0);

        // REFERRAL_ACTIVE (Jordan Ellis) — ignores spine and PM&R referrals
        StubGateway referralGw = new StubGateway();
        referralGw.referrals = List.of(
                new FhirReferralSummary(
                        "ref-spine",
                        "active",
                        Instant.parse("2026-12-20T10:00:00Z"),
                        "Dr. Lee",
                        List.of("Referral"),
                        List.of("Neurosurgery Spine Consultation"),
                        List.of("Jefferson Spine"),
                        null),
                new FhirReferralSummary(
                        "ref-pt-old",
                        "active",
                        Instant.parse("2026-12-10T10:00:00Z"),
                        "Dr. Lee",
                        List.of("Physical Therapy"),
                        List.of("Physical Therapy Eval"),
                        List.of("Moss-Magee Spine PT"),
                        null),
                new FhirReferralSummary(
                        "ref-pt-new",
                        "active",
                        Instant.parse("2026-12-28T10:00:00Z"),
                        "Dr. Lee",
                        List.of("Physical Therapy"),
                        List.of("Moss-Magee Spine PT Evaluation"),
                        List.of("Moss-Magee Spine PT"),
                        "Outpatient therapy referral"),
                new FhirReferralSummary(
                        "ref-pmr",
                        "active",
                        Instant.parse("2026-12-30T10:00:00Z"),
                        "Dr. Lee",
                        List.of("Referral"),
                        List.of("PM&R Physical Therapy Consult"),
                        List.of("Moss-Magee PM&R"),
                        null));
        PhysicalTherapyService refSvc = createService(referralGw, FIXED_CLOCK, Duration.ofSeconds(2));
        PtSummary jordanSummary = refSvc.loadSummary("mock-jordan-ellis", FhirCallContext.demo());
        assertThat(jordanSummary.status()).isEqualTo(PtStatus.REFERRAL_ACTIVE);
        assertThat(jordanSummary.activeReferral()).isNotNull();
        assertThat(jordanSummary.activeReferral().fhirReferralId()).isEqualTo("ref-pt-new");
        assertThat(jordanSummary.activeReferral().authoredOn()).isEqualTo(Instant.parse("2026-12-28T10:00:00Z"));

        // NO_RECORDS (Maya Brooks)
        StubGateway emptyGw = new StubGateway();
        PhysicalTherapyService emptySvc = createService(emptyGw, FIXED_CLOCK, Duration.ofSeconds(2));
        PtSessions maya = emptySvc.loadSessions("mock-maya-brooks", FhirCallContext.demo());
        assertThat(maya.status()).isEqualTo(PtStatus.NO_RECORDS);
        assertThat(maya.upcomingVisits()).isEmpty();
        assertThat(maya.firstCompletedPage().totalCompletedCount()).isEqualTo(0);
        assertThat(maya.activeReferral()).isNull();
    }

    @Test
    void rechecksLocationExclusionAndHandles401IllegalStateAndNon401Failures() {
        // Stage 3 Location.name exposes Occupational Therapy -> excluded
        StubGateway lateExclusionGw = new StubGateway();
        lateExclusionGw.appointments = List.of(
                ptAppt("pt-disguised-ot", "booked", FIXED_NOW.plus(Duration.ofDays(4)), "loc-ot", "Building A"));
        lateExclusionGw.locations.put(
                "loc-ot",
                new FhirLocationDetails(
                        "loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", "1513 Race St", null, false));
        PtSummary summary = createService(lateExclusionGw, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSummary("pat-1", FhirCallContext.epic("tok"));
        assertThat(summary.status()).isEqualTo(PtStatus.NO_RECORDS);
        assertThat(summary.upcomingCount()).isEqualTo(0);

        // Fail-fast 401 cancellation in Stage 2
        CountDownLatch slowStarted = new CountDownLatch(1);
        AtomicBoolean slowInterrupted = new AtomicBoolean(false);
        StubGateway stage2AuthFail = new StubGateway() {
            @Override
            public Optional<FhirPractitionerDetails> fetchPractitioner(
                    String practitionerId, FhirCallContext callContext) {
                if ("prac-2".equals(practitionerId)) {
                    throw new FhirUnauthorizedException("401");
                }
                slowStarted.countDown();
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException ex) {
                    slowInterrupted.set(true);
                    Thread.currentThread().interrupt();
                }
                return Optional.empty();
            }
        };
        stage2AuthFail.appointments = List.of(
                ptApptWithPrac("pt-a", FIXED_NOW.plus(Duration.ofDays(2)), "prac-1", "loc-1"),
                ptApptWithPrac("pt-b", FIXED_NOW.plus(Duration.ofDays(3)), "prac-2", "loc-1"));
        assertThatThrownBy(() -> createService(stage2AuthFail, FIXED_CLOCK, Duration.ofSeconds(5))
                        .loadSessions("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        if (slowStarted.getCount() == 0) {
            assertThat(slowInterrupted.get()).isTrue();
        }

        // IllegalStateException propagates (demo disabled)
        StubGateway demoDisabled = new StubGateway();
        demoDisabled.appointmentsFailure = new IllegalStateException("spine.demo.enabled=false");
        assertThatThrownBy(() -> createService(demoDisabled, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSummary("mock-elena-vance", FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class);

        // Non-401 error and timeout wrap into FhirDataUnavailableException
        StubGateway down = new StubGateway();
        down.appointmentsFailure = new RuntimeException("503");
        assertThatThrownBy(() -> createService(down, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSessions("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway slow = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId,
                    FhirCallContext callContext,
                    String serviceCategory,
                    Collection<String> statuses,
                    LocalDate fromDate) {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }
        };
        assertThatThrownBy(() -> createService(slow, FIXED_CLOCK, Duration.ofMillis(120))
                        .loadCompletedPage("pat-1", FhirCallContext.epic("tok"), 1))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private static PhysicalTherapyService createService(
            FhirOutpatientGateway gateway, Clock clock, Duration socketTimeout) {
        PhysicalTherapyProperties ptProps = PhysicalTherapyProperties.defaults();
        FhirAppointmentLoader loader = new FhirAppointmentLoader(
                gateway,
                new FhirCallScope(
                        new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout)));
        return new PhysicalTherapyService(
                loader, new PtVisitClassifier(ptProps), ptProps, OutpatientProperties.defaults(), clock);
    }

    private static FhirAppointmentSummary ptAppt(
            String id, String status, Instant start, String locId, String locDisplay) {
        return new FhirAppointmentSummary(
                id,
                status,
                start,
                start.plus(Duration.ofMinutes(45)),
                "McKenzie Extension & Core",
                "Therapy Session",
                List.of("Appointment"),
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                List.of(),
                "prac-rivera",
                "Alex Rivera, PT, DPT",
                locId,
                locDisplay,
                false);
    }

    private static FhirAppointmentSummary ptApptWithPrac(String id, Instant start, String pracId, String locId) {
        return new FhirAppointmentSummary(
                id,
                "booked",
                start,
                start.plus(Duration.ofMinutes(45)),
                "PT Session",
                "Therapy Session",
                List.of("Appointment"),
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                List.of(),
                pracId,
                "Therapist",
                locId,
                "Moss-Magee PT",
                false);
    }

    private static class StubGateway implements FhirOutpatientGateway {
        List<FhirAppointmentSummary> appointments = List.of();
        Map<String, FhirPractitionerDetails> practitioners = new ConcurrentHashMap<>();
        Map<String, List<FhirPractitionerRoleDetails>> roles = new ConcurrentHashMap<>();
        Map<String, FhirLocationDetails> locations = new ConcurrentHashMap<>();
        List<FhirReferralSummary> referrals = List.of();

        @Nullable
        RuntimeException appointmentsFailure;

        volatile @Nullable LocalDate lastFromDate;
        volatile List<String> lastStatuses = List.of();
        final List<String> practitionerCalls = new CopyOnWriteArrayList<>();
        final List<String> locationCalls = new CopyOnWriteArrayList<>();
        final AtomicInteger referralCalls = new AtomicInteger();

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId,
                FhirCallContext callContext,
                String serviceCategory,
                Collection<String> statuses,
                LocalDate fromDate) {
            this.lastFromDate = fromDate;
            this.lastStatuses = List.copyOf(statuses);
            if (appointmentsFailure != null) {
                throw appointmentsFailure;
            }
            return appointments;
        }

        @Override
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
            practitionerCalls.add(practitionerId);
            return Optional.ofNullable(practitioners.get(practitionerId));
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
                String practitionerId, FhirCallContext callContext) {
            return roles.getOrDefault(practitionerId, List.of());
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
            locationCalls.add(locationId);
            return Optional.ofNullable(locations.get(locationId));
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
            referralCalls.incrementAndGet();
            return referrals;
        }
    }
}
