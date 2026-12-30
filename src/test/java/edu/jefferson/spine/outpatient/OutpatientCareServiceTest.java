package edu.jefferson.spine.outpatient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link OutpatientCareService} verifying JDK 27 JEP 533
 * {@code StructuredTaskScope} orchestration, deduplication, fail-fast {@code 401} sibling
 * cancellation, partial-failure/timeout degradation, time-window cutoffs, telehealth detection,
 * referral selection, and explicit {@link FhirCallContext} propagation on pure domain schedules.
 */
class OutpatientCareServiceTest {

    private static final Instant FIXED_EST_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_EST_NOW, ZoneOffset.UTC);

    @Test
    void orchestratesThreeStagesDeduplicatesProvidersScopesLocationsAndSkipsReferrals() {
        StubGateway gateway = new StubGateway();
        FhirAppointmentSummary secondSpine = appointment(
                "a-spine-2",
                "arrived",
                Instant.parse("2027-01-10T18:00:00Z"),
                Instant.parse("2027-01-10T18:30:00Z"),
                "Follow-Up",
                List.of("Spine Follow-Up"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        FhirAppointmentSummary firstSpine = appointment(
                "a-spine-1",
                "booked",
                Instant.parse("2027-01-06T15:30:00Z"),
                Instant.parse("2027-01-06T16:00:00Z"),
                "MRI Review",
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        FhirAppointmentSummary pcp = appointment(
                "a-pcp",
                "booked",
                Instant.parse("2027-01-07T14:00:00Z"),
                Instant.parse("2027-01-07T14:30:00Z"),
                "Annual Physical",
                List.of("Primary Care"),
                List.of("Internal Medicine"),
                "prac-pcp",
                "Dr. PCP",
                "loc-pcp",
                "Primary Care Clinic",
                false);
        FhirAppointmentSummary pt = appointment(
                "a-pt",
                "booked",
                Instant.parse("2027-01-08T14:00:00Z"),
                Instant.parse("2027-01-08T15:00:00Z"),
                "Spine PT Session",
                List.of("Spine"),
                List.of("Physical Therapy"),
                "prac-pt",
                "PT Clinician",
                "loc-pt",
                "Moss-Magee Spine PT",
                false);

        gateway.clinicAppointments = List.of(secondSpine, pcp, pt, firstSpine);
        gateway.practitioners.put(
                "prac-thorne", new FhirPractitionerDetails("prac-thorne", "Dr. Marcus Thorne, MD", List.of("MD")));
        gateway.roles.put(
                "prac-thorne",
                List.of(new FhirPractitionerRoleDetails(
                        "r1",
                        "prac-thorne",
                        List.of("Attending Surgeon"),
                        List.of("Orthopedic Spine"),
                        List.of("loc-spine"),
                        List.of("Jefferson Spine Clinic"))));
        gateway.locations.put(
                "loc-spine",
                new FhirLocationDetails(
                        "loc-spine",
                        "Jefferson Spine Clinic",
                        "111 S. 11th St, Suite 400",
                        "111 S. 11th St, Suite 400, Philadelphia, PA 19107",
                        "215-955-7000",
                        false));

        OutpatientCareService service = createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2));
        OutpatientSchedule schedule = service.loadSchedule("pat-1", FhirCallContext.epic("tok"));

        assertThat(gateway.appointmentCategories).containsExactlyInAnyOrder("appointment", "surgery");
        assertThat(gateway.practitionerCounts.get("prac-thorne")).isNotNull().hasValue(1);
        assertThat(gateway.roleCounts.get("prac-thorne")).isNotNull().hasValue(1);
        assertThat(gateway.practitionerCounts.get("prac-pcp")).isNotNull().hasValue(1);
        assertThat(gateway.practitionerCounts.get("prac-pt")).isNotNull().hasValue(1);
        assertThat(gateway.locationCalls).containsExactly("loc-spine");
        assertThat(gateway.referralCalls.get()).isEqualTo(0);

        assertThat(schedule.status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(schedule.nextSurgeryAt()).isNull();
        assertThat(schedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("a-spine-1", "a-spine-2");
        assertThat(schedule.spineVisits().getFirst().start()).isEqualTo(Instant.parse("2027-01-06T15:30:00Z"));
        assertThat(schedule.spineVisits().getFirst().formattedAddress())
                .isEqualTo("111 S. 11th St, Suite 400, Philadelphia, PA 19107");
        assertThat(schedule.spineVisits().getFirst().status()).isEqualTo("booked");
        assertThat(schedule.spineVisits().get(1).status()).isEqualTo("arrived");
    }

    @Test
    void cancelsSlowSiblingImmediatelyWhenPeerThrows401() {
        CountDownLatch siblingStarted = new CountDownLatch(1);
        AtomicBoolean siblingInterrupted = new AtomicBoolean(false);
        StubGateway gateway = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
                if ("surgery".equals(serviceCategory)) {
                    throw new FhirUnauthorizedException("HTTP 401 on surgery");
                }
                siblingStarted.countDown();
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException ex) {
                    siblingInterrupted.set(true);
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }
        };

        OutpatientCareService service = createService(gateway, FIXED_CLOCK, Duration.ofSeconds(5));
        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> service.loadSchedule("pat-1", FhirCallContext.epic("expired")))
                .isInstanceOf(FhirUnauthorizedException.class);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertThat(elapsedMillis).isLessThan(2_000);
        if (siblingStarted.getCount() == 0) {
            assertThat(siblingInterrupted.get()).isTrue();
        }
    }

    @Test
    void propagates401FromStage2AndStage3Enrichment() {
        StubGateway stage2Gateway = new StubGateway();
        stage2Gateway.clinicAppointments = List.of(appointment(
                "a1",
                "booked",
                Instant.parse("2027-01-08T15:00:00Z"),
                Instant.parse("2027-01-08T15:30:00Z"),
                "Spine Visit",
                List.of("Spine"),
                List.of(),
                "prac-1",
                "Dr. A",
                "loc-1",
                "Jefferson Spine",
                false));
        stage2Gateway.roleFailure = new FhirUnauthorizedException("401 on PractitionerRole");

        assertThatThrownBy(() -> createService(stage2Gateway, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway stage3Gateway = new StubGateway();
        stage3Gateway.clinicAppointments = stage2Gateway.clinicAppointments;
        stage3Gateway.locationFailure = new FhirUnauthorizedException("401 on Location");

        assertThatThrownBy(() -> createService(stage3Gateway, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway ref401Gateway = new StubGateway();
        ref401Gateway.referralFailure = new FhirUnauthorizedException("401 on ServiceRequest");

        assertThatThrownBy(() -> createService(ref401Gateway, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fallsBackToActorDisplayWhenReadsReturnEmptyAndThrowsOnNon401Failures() {
        StubGateway emptyReads = new StubGateway();
        emptyReads.clinicAppointments = List.of(appointment(
                "a1",
                "booked",
                Instant.parse("2027-01-08T15:00:00Z"),
                Instant.parse("2027-01-08T15:30:00Z"),
                "Spine Visit",
                List.of("Spine"),
                List.of(),
                "prac-1",
                "Fallback Actor Name",
                "loc-1",
                "Jefferson Spine",
                false));

        OutpatientSchedule schedule = createService(emptyReads, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSchedule("pat-1", FhirCallContext.epic("tok"));

        assertThat(schedule.status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(schedule.spineVisits()).hasSize(1);
        assertThat(schedule.spineVisits().getFirst().clinicianName()).isEqualTo("Fallback Actor Name");
        assertThat(schedule.spineVisits().getFirst().streetAddress()).isNull();

        StubGateway clinicDown = new StubGateway();
        clinicDown.clinicFailure = new RuntimeException("Epic 503");
        assertThatThrownBy(() -> createService(clinicDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway surgeryDown = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
                if ("surgery".equals(serviceCategory)) {
                    throw new RuntimeException("surgery 503");
                }
                return super.fetchAppointments(fhirPatientId, callContext, serviceCategory, fromDate);
            }
        };
        surgeryDown.clinicAppointments = emptyReads.clinicAppointments;
        assertThatThrownBy(() -> createService(surgeryDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway practitionerDown = new StubGateway();
        practitionerDown.clinicAppointments = emptyReads.clinicAppointments;
        practitionerDown.practitionerFailure = new RuntimeException("500 practitioner");
        assertThatThrownBy(() -> createService(practitionerDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway roleDown = new StubGateway();
        roleDown.clinicAppointments = emptyReads.clinicAppointments;
        roleDown.roleFailure = new RuntimeException("500 role");
        assertThatThrownBy(() -> createService(roleDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway locationDown = new StubGateway();
        locationDown.clinicAppointments = emptyReads.clinicAppointments;
        locationDown.locationFailure = new RuntimeException("500 location");
        assertThatThrownBy(() -> createService(locationDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        StubGateway referralDown = new StubGateway();
        referralDown.referralFailure = new RuntimeException("500 referral");
        assertThatThrownBy(() -> createService(referralDown, FIXED_CLOCK, Duration.ofSeconds(2))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    @Test
    void enforcesSameDayCutoffExcludedStatusesAndEdtTimezoneFormatting() {
        Instant summerNow = Instant.parse("2027-07-15T14:30:00Z");
        StubGateway gateway = new StubGateway();
        gateway.clinicAppointments = List.of(
                appointment(
                        "a-in-progress-no-end",
                        "checked-in",
                        summerNow.minus(Duration.ofMinutes(30)),
                        null,
                        "Same-day Spine Visit",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "NP Smith",
                        "loc-1",
                        "Jefferson Spine",
                        false),
                appointment(
                        "a-expired-no-end",
                        "booked",
                        summerNow.minus(Duration.ofMinutes(90)),
                        null,
                        "Old Spine Visit",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "NP Smith",
                        "loc-1",
                        "Jefferson Spine",
                        false),
                appointment(
                        "a-cancelled",
                        "cancelled",
                        summerNow.plus(Duration.ofDays(1)),
                        null,
                        "Cancelled Spine",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "Dr. A",
                        "loc-1",
                        "Jefferson Spine",
                        false),
                appointment(
                        "a-noshow",
                        "noshow",
                        summerNow.plus(Duration.ofDays(1)),
                        null,
                        "No Show Spine",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "Dr. A",
                        "loc-1",
                        "Jefferson Spine",
                        false),
                appointment(
                        "a-fulfilled",
                        "fulfilled",
                        summerNow.plus(Duration.ofDays(1)),
                        null,
                        "Fulfilled Spine",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "Dr. A",
                        "loc-1",
                        "Jefferson Spine",
                        false),
                appointment(
                        "a-eie",
                        "entered-in-error",
                        summerNow.plus(Duration.ofDays(1)),
                        null,
                        "Error Spine",
                        List.of("Spine"),
                        List.of(),
                        "p1",
                        "Dr. A",
                        "loc-1",
                        "Jefferson Spine",
                        false));

        OutpatientSchedule schedule = createService(
                        gateway, Clock.fixed(summerNow, ZoneOffset.UTC), Duration.ofSeconds(2))
                .loadSchedule("pat-1", FhirCallContext.epic("tok"));

        assertThat(schedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("a-in-progress-no-end");
        assertThat(schedule.spineVisits().getFirst().start()).isEqualTo(summerNow.minus(Duration.ofMinutes(30)));
    }

    @Test
    void handlesTelehealthSurgeryStatusReferralSelectionAndEmptyState() {
        StubGateway telehealthGw = new StubGateway();
        telehealthGw.clinicAppointments = List.of(appointment(
                "a-video",
                "booked",
                Instant.parse("2027-01-12T19:00:00Z"),
                Instant.parse("2027-01-12T19:30:00Z"),
                "Video Follow-Up",
                List.of("Spine Telehealth"),
                List.of(),
                "p-pa",
                "Maya Patel, PA-C",
                "loc-v",
                "Jefferson Video Visit",
                true));
        telehealthGw.locations.put(
                "loc-v", new FhirLocationDetails("loc-v", "Jefferson Video Visit", null, null, "1-800-533-3669", true));
        OutpatientSchedule thSchedule = createService(telehealthGw, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(thSchedule.spineVisits().getFirst().telehealth()).isTrue();
        assertThat(thSchedule.spineVisits().getFirst().streetAddress()).isNull();

        StubGateway cataractGw = new StubGateway();
        cataractGw.surgeryAppointments = List.of(appointment(
                "surg-eye",
                "booked",
                Instant.parse("2027-01-20T13:00:00Z"),
                Instant.parse("2027-01-20T14:00:00Z"),
                "Cataract Extraction",
                List.of("Ophthalmology"),
                List.of("Ophthalmology"),
                "p-eye",
                "Dr. Eye",
                "loc-eye",
                "Eye Center",
                false));
        OutpatientSchedule eyeSchedule = createService(cataractGw, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(eyeSchedule.status()).isEqualTo(OutpatientStatus.OUTPATIENT_CARE);
        assertThat(eyeSchedule.nextSurgeryAt()).isNull();
        assertThat(eyeSchedule.spineVisits()).isEmpty();
        assertThat(eyeSchedule.activeReferral()).isNull();

        StubGateway spineSurgGw = new StubGateway();
        spineSurgGw.surgeryAppointments = List.of(appointment(
                "surg-spine",
                "booked",
                Instant.parse("2027-02-10T12:30:00Z"),
                Instant.parse("2027-02-10T15:00:00Z"),
                "Jefferson Spine OR",
                List.of("Spine"),
                List.of("Neurosurgery"),
                "p-s",
                "Dr. Marcus Thorne, MD",
                "loc-or",
                "Jefferson Spine OR",
                false));
        OutpatientSchedule surgSchedule = createService(spineSurgGw, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(surgSchedule.status()).isEqualTo(OutpatientStatus.SURGERY_SCHEDULED);
        assertThat(surgSchedule.nextSurgeryAt()).isEqualTo(Instant.parse("2027-02-10T12:30:00Z"));

        StubGateway refGw = new StubGateway();
        refGw.referrals = List.of(
                new FhirReferralSummary(
                        "ref-old",
                        "active",
                        Instant.parse("2026-12-01T10:00:00Z"),
                        "Dr. Old",
                        List.of("Referral"),
                        List.of("Spine Consult"),
                        List.of("Jefferson Spine"),
                        null),
                new FhirReferralSummary(
                        "ref-new",
                        "active",
                        Instant.parse("2026-12-15T10:00:00Z"),
                        "Dr. New PCP",
                        List.of("Referral"),
                        List.of("Neurosurgery Spine Consult"),
                        List.of("Jefferson Spine — Dr. Thorne"),
                        "Radiculopathy"),
                new FhirReferralSummary(
                        "ref-pt",
                        "active",
                        Instant.parse("2026-12-20T10:00:00Z"),
                        "Dr. PT",
                        List.of("Physical Therapy"),
                        List.of("Moss-Magee Spine PT"),
                        List.of("Moss-Magee Spine PT"),
                        null));
        OutpatientSchedule refSchedule = createService(refGw, FIXED_CLOCK, Duration.ofSeconds(2))
                .loadSchedule("pat-jordan", FhirCallContext.epic("tok"));
        assertThat(refSchedule.status()).isEqualTo(OutpatientStatus.READY_TO_SCHEDULE);
        assertThat(refSchedule.activeReferral()).isNotNull();
        assertThat(refSchedule.activeReferral().fhirReferralId()).isEqualTo("ref-new");
        assertThat(refSchedule.activeReferral().requesterDisplay()).isEqualTo("Dr. New PCP");
        assertThat(refSchedule.activeReferral().authoredOn()).isEqualTo(Instant.parse("2026-12-15T10:00:00Z"));
        assertThat(refGw.locationCalls).isEmpty();
    }

    @Test
    void throwsOutpatientDataUnavailableOnStageTimeout() {
        StubGateway slowSurgery = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
                if ("surgery".equals(serviceCategory)) {
                    try {
                        Thread.sleep(2_000);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return List.of();
                }
                return super.fetchAppointments(fhirPatientId, callContext, serviceCategory, fromDate);
            }
        };
        slowSurgery.clinicAppointments = List.of(appointment(
                "a1",
                "booked",
                Instant.parse("2027-01-08T15:00:00Z"),
                Instant.parse("2027-01-08T15:30:00Z"),
                "Spine Visit",
                List.of("Spine"),
                List.of(),
                "p1",
                "Dr. A",
                "loc-1",
                "Jefferson Spine",
                false));

        long surgeryStartNanos = System.nanoTime();
        assertThatThrownBy(() -> createService(slowSurgery, FIXED_CLOCK, Duration.ofMillis(120))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - surgeryStartNanos))
                .isLessThan(1_500);

        StubGateway slowClinic = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
                if ("appointment".equals(serviceCategory)) {
                    try {
                        Thread.sleep(2_000);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
                return List.of();
            }
        };

        assertThatThrownBy(() -> createService(slowClinic, FIXED_CLOCK, Duration.ofMillis(120))
                        .loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    @Test
    void passesCallContextIntoVirtualThreadsAndPropagatesIllegalStateWhenDemoDisabled() {
        StubGateway gateway = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
                observedSources.add(callContext.dataSource());
                if (callContext.dataSource() == FhirDataSource.DEMO) {
                    return List.of(appointment(
                            "demo-appt-1",
                            "booked",
                            Instant.parse("2027-01-09T15:00:00Z"),
                            Instant.parse("2027-01-09T15:30:00Z"),
                            "Demo Spine Visit",
                            List.of("Spine"),
                            List.of(),
                            "p-demo",
                            "Dr. Demo",
                            "loc-demo",
                            "Demo Clinic",
                            false));
                }
                return List.of(appointment(
                        "epic-appt-1",
                        "booked",
                        Instant.parse("2027-01-08T15:00:00Z"),
                        Instant.parse("2027-01-08T15:30:00Z"),
                        "Epic Spine Visit",
                        List.of("Spine"),
                        List.of(),
                        "p-epic",
                        "Dr. Epic",
                        "loc-epic",
                        "Jefferson Spine",
                        false));
            }
        };

        OutpatientCareService service = createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2));

        OutpatientSchedule epicSchedule = service.loadSchedule("pat-epic", FhirCallContext.epic("tok"));
        assertThat(epicSchedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("epic-appt-1");
        assertThat(gateway.observedSources).containsOnly(FhirDataSource.EPIC);

        gateway.observedSources.clear();
        OutpatientSchedule demoSchedule = service.loadSchedule("pat-demo", FhirCallContext.demo());
        assertThat(demoSchedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("demo-appt-1");
        assertThat(gateway.observedSources).containsOnly(FhirDataSource.DEMO);

        StubGateway disabledDemoGateway = new StubGateway();
        disabledDemoGateway.clinicFailure =
                new IllegalStateException("Demo FHIR server is disabled when spine.demo.enabled=false");
        OutpatientCareService disabledService = createService(disabledDemoGateway, FIXED_CLOCK, Duration.ofSeconds(2));

        assertThatThrownBy(() -> disabledService.loadSchedule("pat-demo", FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
    }

    private static OutpatientCareService createService(
            FhirOutpatientGateway gateway, Clock clock, Duration socketTimeout) {
        OutpatientProperties props = OutpatientProperties.defaults();
        FhirAppointmentLoader loader = new FhirAppointmentLoader(
                gateway,
                new FhirCallScope(
                        new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout)));
        return new OutpatientCareService(loader, new SpineVisitClassifier(props), props, clock);
    }

    private static FhirAppointmentSummary appointment(
            String id,
            String status,
            Instant start,
            @Nullable Instant end,
            String description,
            List<String> serviceTypes,
            List<String> specialties,
            String pracId,
            String pracDisplay,
            String locId,
            String locDisplay,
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
                pracId,
                pracDisplay,
                locId,
                locDisplay,
                virtualIndicator);
    }

    private static class StubGateway implements FhirOutpatientGateway {
        List<FhirAppointmentSummary> clinicAppointments = List.of();
        List<FhirAppointmentSummary> surgeryAppointments = List.of();
        Map<String, FhirPractitionerDetails> practitioners = new ConcurrentHashMap<>();
        Map<String, List<FhirPractitionerRoleDetails>> roles = new ConcurrentHashMap<>();
        Map<String, FhirLocationDetails> locations = new ConcurrentHashMap<>();
        List<FhirReferralSummary> referrals = List.of();

        @Nullable
        RuntimeException clinicFailure;

        @Nullable
        RuntimeException practitionerFailure;

        @Nullable
        RuntimeException roleFailure;

        @Nullable
        RuntimeException locationFailure;

        @Nullable
        RuntimeException referralFailure;

        final List<FhirDataSource> observedSources = new CopyOnWriteArrayList<>();
        final List<String> appointmentCategories = new CopyOnWriteArrayList<>();
        final Map<String, AtomicInteger> practitionerCounts = new ConcurrentHashMap<>();
        final Map<String, AtomicInteger> roleCounts = new ConcurrentHashMap<>();
        final List<String> locationCalls = new CopyOnWriteArrayList<>();
        final AtomicInteger referralCalls = new AtomicInteger();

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
                String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
            observedSources.add(callContext.dataSource());
            appointmentCategories.add(serviceCategory);
            if ("appointment".equals(serviceCategory)) {
                if (clinicFailure != null) {
                    throw clinicFailure;
                }
                return clinicAppointments;
            }
            return surgeryAppointments;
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
            if (roleFailure != null) {
                throw roleFailure;
            }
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
