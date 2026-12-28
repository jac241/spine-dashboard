package edu.jefferson.spine.outpatient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirDataSource;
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
 * cancellation, partial-failure/timeout degradation, time-window cutoffs, timezone formatting,
 * telehealth/Maps rules, surgery-free status copy, referrals, and PreCheck-In behavior.
 */
class OutpatientCareServiceTest {

    private static final Instant FIXED_EST_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_EST_NOW, ZoneOffset.UTC);

    @Test
    void orchestratesThreeStagesDeduplicatesProvidersScopesLocationsAndSkipsReferrals() {
        StubGateway gateway = new StubGateway();
        // Two visits share prac-thorne, one PCP visit uses prac-pcp; one PT visit uses loc-pt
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

        OutpatientCareService service = createService(gateway, FIXED_CLOCK, null, Duration.ofSeconds(2));
        OutpatientDashboardView view =
                service.loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC);

        // Stage 1: clinic + surgery fetched
        assertThat(gateway.appointmentCategories).containsExactlyInAnyOrder("appointment", "surgery");
        // Stage 2: deduplicated once per unique practitioner ID across Stage 1 candidates
        assertThat(gateway.practitionerCounts.get("prac-thorne")).isNotNull().hasValue(1);
        assertThat(gateway.roleCounts.get("prac-thorne")).isNotNull().hasValue(1);
        assertThat(gateway.practitionerCounts.get("prac-pcp")).isNotNull().hasValue(1);
        assertThat(gateway.practitionerCounts.get("prac-pt")).isNotNull().hasValue(1);
        // Stage 3: matched-only Location fetched; PCP & PT locations skipped; referrals skipped
        assertThat(gateway.locationCalls).containsExactly("loc-spine");
        assertThat(gateway.referralCalls.get()).isEqualTo(0);

        // Banner is surgery-free and sorted chronologically
        assertThat(view.statusBanner().status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(view.statusBanner().pillLabel()).isEqualTo("Visit Scheduled");
        assertThat(view.statusBanner().message())
                .isEqualTo("You have 2 upcoming spine visits — next on January 6.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(view.spineVisits())
                .extracting(SpineVisitCardView::fhirAppointmentId)
                .containsExactly("a-spine-1", "a-spine-2");
        assertThat(view.spineVisits().getFirst().formattedDateTime()).isEqualTo("Jan 6 · 10:30 AM EST");
        assertThat(view.spineVisits().getFirst().mapsUrl()).startsWith("https://maps.google.com/?q=");
        assertThat(view.spineVisits().getFirst().showPreCheckIn()).isTrue();
        assertThat(view.spineVisits().getFirst().preCheckInUrl()).isNull(); // blank portal URL -> hint text
        // Arrived visit hides PreCheck-In
        assertThat(view.spineVisits().get(1).showPreCheckIn()).isFalse();
        assertThat(view.spineVisits().get(1).preCheckInUrl()).isNull();
    }

    @Test
    void cancelsSlowSiblingImmediatelyWhenPeerThrows401() {
        CountDownLatch siblingStarted = new CountDownLatch(1);
        AtomicBoolean siblingInterrupted = new AtomicBoolean(false);
        StubGateway gateway = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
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

        OutpatientCareService service = createService(gateway, FIXED_CLOCK, null, Duration.ofSeconds(5));
        long startNanos = System.nanoTime();
        assertThatThrownBy(
                        () -> service.loadOutpatientDashboard("pat-1", "Elena Vance", "expired", FhirDataSource.EPIC))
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

        assertThatThrownBy(() -> createService(stage2Gateway, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena", "tok", FhirDataSource.EPIC))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway stage3Gateway = new StubGateway();
        stage3Gateway.clinicAppointments = stage2Gateway.clinicAppointments;
        stage3Gateway.locationFailure = new FhirUnauthorizedException("401 on Location");

        assertThatThrownBy(() -> createService(stage3Gateway, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena", "tok", FhirDataSource.EPIC))
                .isInstanceOf(FhirUnauthorizedException.class);

        StubGateway ref401Gateway = new StubGateway();
        ref401Gateway.referralFailure = new FhirUnauthorizedException("401 on ServiceRequest");

        assertThatThrownBy(() -> createService(ref401Gateway, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Jordan", "tok", FhirDataSource.EPIC))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fallsBackToActorDisplayWhenReadsReturnEmptyAndThrowsOnNon401Failures() {
        // Missing optional single-resource reads (HTTP 404 mapped to Optional.empty() by gateway) fall back cleanly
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

        OutpatientDashboardView view = createService(
                        emptyReads, FIXED_CLOCK, "https://mychart.example/precheck", Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC);

        assertThat(view.statusBanner().status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(view.statusBanner().message())
                .isEqualTo("Your next spine visit is on January 8.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(view.spineVisits()).hasSize(1);
        assertThat(view.spineVisits().getFirst().clinicianName()).isEqualTo("Fallback Actor Name");
        assertThat(view.spineVisits().getFirst().mapsUrl()).isNull();
        assertThat(view.spineVisits().getFirst().preCheckInUrl()).isEqualTo("https://mychart.example/precheck");

        // Any non-401 error across Stages 1-3 fails fast with OutpatientDataUnavailableException
        StubGateway clinicDown = new StubGateway();
        clinicDown.clinicFailure = new RuntimeException("Epic 503");
        assertThatThrownBy(() -> createService(clinicDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);

        StubGateway surgeryDown = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
                if ("surgery".equals(serviceCategory)) {
                    throw new RuntimeException("surgery 503");
                }
                return super.fetchAppointments(fhirPatientId, bearerToken, serviceCategory, fromDate);
            }
        };
        surgeryDown.clinicAppointments = emptyReads.clinicAppointments;
        assertThatThrownBy(() -> createService(surgeryDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);

        StubGateway practitionerDown = new StubGateway();
        practitionerDown.clinicAppointments = emptyReads.clinicAppointments;
        practitionerDown.practitionerFailure = new RuntimeException("500 practitioner");
        assertThatThrownBy(() -> createService(practitionerDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);

        StubGateway roleDown = new StubGateway();
        roleDown.clinicAppointments = emptyReads.clinicAppointments;
        roleDown.roleFailure = new RuntimeException("500 role");
        assertThatThrownBy(() -> createService(roleDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);

        StubGateway locationDown = new StubGateway();
        locationDown.clinicAppointments = emptyReads.clinicAppointments;
        locationDown.locationFailure = new RuntimeException("500 location");
        assertThatThrownBy(() -> createService(locationDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);

        StubGateway referralDown = new StubGateway();
        referralDown.referralFailure = new RuntimeException("500 referral");
        assertThatThrownBy(() -> createService(referralDown, FIXED_CLOCK, null, Duration.ofSeconds(2))
                        .loadOutpatientDashboard("pat-1", "Jordan Ellis", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);
    }

    @Test
    void enforcesSameDayCutoffExcludedStatusesAndEdtTimezoneFormatting() {
        // Summer DST: July 15, 2027 14:30 UTC == 10:30 AM EDT
        Instant summerNow = Instant.parse("2027-07-15T14:30:00Z");
        StubGateway gateway = new StubGateway();
        gateway.clinicAppointments = List.of(
                // Started 30m ago, missing end -> effective end start+60m -> STILL VISIBLE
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
                // Started 90m ago, missing end -> effective end passed -> OMITTED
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
                // Excluded statuses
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

        OutpatientDashboardView view = createService(
                        gateway, Clock.fixed(summerNow, ZoneOffset.UTC), null, Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC);

        assertThat(view.spineVisits())
                .extracting(SpineVisitCardView::fhirAppointmentId)
                .containsExactly("a-in-progress-no-end");
        assertThat(view.spineVisits().getFirst().formattedDateTime()).isEqualTo("Jul 15 · 10:00 AM EDT");
    }

    @Test
    void handlesTelehealthSurgeryStatusReferralSelectionAndEmptyState() {
        // 1. Telehealth suppresses Open in Maps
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
        OutpatientDashboardView thView = createService(telehealthGw, FIXED_CLOCK, null, Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-1", "Elena", "tok", FhirDataSource.EPIC);
        assertThat(thView.spineVisits().getFirst().telehealth()).isTrue();
        assertThat(thView.spineVisits().getFirst().mapsUrl()).isNull();

        // 2. Non-spine cataract surgery ignored; spine surgery triggers SURGERY_SCHEDULED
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
        OutpatientDashboardView eyeView = createService(cataractGw, FIXED_CLOCK, null, Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-1", "Elena", "tok", FhirDataSource.EPIC);
        assertThat(eyeView.statusBanner().status()).isEqualTo(OutpatientStatus.OUTPATIENT_CARE);
        assertThat(eyeView.statusBanner().pillLabel()).isEqualTo("Outpatient Care");
        assertThat(eyeView.statusBanner().message())
                .isEqualTo("You have no upcoming spine visits scheduled.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(eyeView.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(eyeView.schedulingPhoneHref()).isEqualTo("18005333669");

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
        OutpatientDashboardView surgView = createService(spineSurgGw, FIXED_CLOCK, null, Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-1", "Elena", "tok", FhirDataSource.EPIC);
        assertThat(surgView.statusBanner().status()).isEqualTo(OutpatientStatus.SURGERY_SCHEDULED);
        assertThat(surgView.statusBanner().pillLabel()).isEqualTo("Surgery Scheduled");
        assertThat(surgView.statusBanner().message()).isEqualTo("Your spine surgery is scheduled for February 10.");

        // 3. Referral selection picks newest authoredOn matching spine (ignoring newer PT referral)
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
        OutpatientDashboardView refView = createService(refGw, FIXED_CLOCK, null, Duration.ofSeconds(2))
                .loadOutpatientDashboard("pat-jordan", "Jordan Ellis", "tok", FhirDataSource.EPIC);
        assertThat(refView.statusBanner().status()).isEqualTo(OutpatientStatus.READY_TO_SCHEDULE);
        assertThat(refView.statusBanner().pillLabel()).isEqualTo("Ready to Schedule");
        assertThat(refView.statusBanner().message())
                .isEqualTo("You have an active spine referral. Call to schedule your visit.")
                .doesNotContainIgnoringCase("surgery");
        assertThat(refView.activeReferral()).isNotNull();
        assertThat(refView.activeReferral().fhirReferralId()).isEqualTo("ref-new");
        assertThat(refView.activeReferral().requesterDisplay()).isEqualTo("Dr. New PCP");
        assertThat(refView.activeReferral().schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(refGw.locationCalls).isEmpty();
    }

    @Test
    void throwsOutpatientDataUnavailableOnStageTimeout() {
        StubGateway slowSurgery = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
                if ("surgery".equals(serviceCategory)) {
                    try {
                        Thread.sleep(2_000);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return List.of();
                }
                return super.fetchAppointments(fhirPatientId, bearerToken, serviceCategory, fromDate);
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
        assertThatThrownBy(() -> createService(slowSurgery, FIXED_CLOCK, null, Duration.ofMillis(120))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - surgeryStartNanos))
                .isLessThan(1_500);

        StubGateway slowClinic = new StubGateway() {
            @Override
            public List<FhirAppointmentSummary> fetchAppointments(
                    String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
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

        assertThatThrownBy(() -> createService(slowClinic, FIXED_CLOCK, null, Duration.ofMillis(120))
                        .loadOutpatientDashboard("pat-1", "Elena Vance", "tok", FhirDataSource.EPIC))
                .isInstanceOf(OutpatientDataUnavailableException.class);
    }

    @Test
    void routesExplicitlyBetweenEpicAndDemoGatewaysAndFailsWhenDemoDisabled() {
        StubGateway epicGateway = new StubGateway();
        epicGateway.clinicAppointments = List.of(appointment(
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
        StubGateway demoGateway = new StubGateway();
        demoGateway.clinicAppointments = List.of(appointment(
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

        OutpatientProperties props = OutpatientProperties.defaults();
        OutpatientCareService service = new OutpatientCareService(
                dataSource -> dataSource == FhirDataSource.EPIC ? epicGateway : demoGateway,
                new SpineVisitClassifier(props),
                props,
                new MyChartProperties(null),
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(2)),
                FIXED_CLOCK);

        OutpatientDashboardView epicView =
                service.loadOutpatientDashboard("pat-epic", "Epic Patient", "tok", FhirDataSource.EPIC);
        assertThat(epicView.spineVisits())
                .extracting(SpineVisitCardView::fhirAppointmentId)
                .containsExactly("epic-appt-1");
        assertThat(demoGateway.appointmentCategories).isEmpty();
        assertThat(demoGateway.practitionerCounts).isEmpty();
        assertThat(demoGateway.locationCalls).isEmpty();

        epicGateway.appointmentCategories.clear();
        epicGateway.practitionerCounts.clear();
        epicGateway.locationCalls.clear();

        OutpatientDashboardView demoView =
                service.loadOutpatientDashboard("pat-demo", "Demo Patient", "", FhirDataSource.DEMO);
        assertThat(demoView.spineVisits())
                .extracting(SpineVisitCardView::fhirAppointmentId)
                .containsExactly("demo-appt-1");
        assertThat(epicGateway.appointmentCategories).isEmpty();
        assertThat(epicGateway.practitionerCounts).isEmpty();
        assertThat(epicGateway.locationCalls).isEmpty();

        OutpatientCareService disabledDemoService = new OutpatientCareService(
                dataSource -> {
                    if (dataSource == FhirDataSource.DEMO) {
                        throw new IllegalStateException(
                                "Demo FHIR outpatient gateway is unavailable when spine.demo.enabled=false");
                    }
                    return epicGateway;
                },
                new SpineVisitClassifier(props),
                props,
                new MyChartProperties(null),
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(2)),
                FIXED_CLOCK);

        assertThatThrownBy(() -> disabledDemoService.loadOutpatientDashboard(
                        "pat-demo", "Demo Patient", "", FhirDataSource.DEMO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
    }

    private static OutpatientCareService createService(
            FhirOutpatientGateway gateway, Clock clock, @Nullable String portalUrl, Duration socketTimeout) {
        OutpatientProperties props = OutpatientProperties.defaults();
        return new OutpatientCareService(
                gateway,
                new SpineVisitClassifier(props),
                props,
                new MyChartProperties(portalUrl),
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout),
                clock);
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

        final List<String> appointmentCategories = new CopyOnWriteArrayList<>();
        final Map<String, AtomicInteger> practitionerCounts = new ConcurrentHashMap<>();
        final Map<String, AtomicInteger> roleCounts = new ConcurrentHashMap<>();
        final List<String> locationCalls = new CopyOnWriteArrayList<>();
        final AtomicInteger referralCalls = new AtomicInteger();

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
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
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, String bearerToken) {
            practitionerCounts
                    .computeIfAbsent(practitionerId, k -> new AtomicInteger())
                    .incrementAndGet();
            if (practitionerFailure != null) {
                throw practitionerFailure;
            }
            return Optional.ofNullable(practitioners.get(practitionerId));
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(String practitionerId, String bearerToken) {
            roleCounts.computeIfAbsent(practitionerId, k -> new AtomicInteger()).incrementAndGet();
            if (roleFailure != null) {
                throw roleFailure;
            }
            return roles.getOrDefault(practitionerId, List.of());
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, String bearerToken) {
            locationCalls.add(locationId);
            if (locationFailure != null) {
                throw locationFailure;
            }
            return Optional.ofNullable(locations.get(locationId));
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, String bearerToken) {
            referralCalls.incrementAndGet();
            if (referralFailure != null) {
                throw referralFailure;
            }
            return referrals;
        }
    }
}
