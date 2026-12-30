package edu.jefferson.spine.outpatient;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static edu.jefferson.spine.support.FhirWireMockStubs.DEMO_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.EPIC_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.appointment;
import static edu.jefferson.spine.support.FhirWireMockStubs.bundleJson;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirOk;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirStatus;
import static edu.jefferson.spine.support.FhirWireMockStubs.location;
import static edu.jefferson.spine.support.FhirWireMockStubs.practitioner;
import static edu.jefferson.spine.support.FhirWireMockStubs.practitionerRole;
import static edu.jefferson.spine.support.FhirWireMockStubs.referral;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubAppointments;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubEmptyEnrichmentDefaults;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubLocation;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubPractitioner;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubPractitionerRoles;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubReferrals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spring integration tests for {@link OutpatientCareService} against the shared cached context and
 * dual-path WireMock FHIR R4 server, verifying 3-stage orchestration, provider deduplication,
 * location scoping, fail-fast HTTP {@code 401} sibling abort, non-{@code 401} error wrapping,
 * EST/EDT same-day cutoffs, telehealth/surgery/referral states, and explicit
 * {@link FhirCallContext} routing.
 */
class OutpatientCareServiceTest extends AbstractWebIntegrationTest {

    private static final Instant FIXED_EST_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST

    @Autowired
    private OutpatientCareService outpatientCareService;

    @Test
    void orchestratesThreeStagesDeduplicatesProvidersScopesLocationsAndSkipsReferrals() {
        testClock.fixAt(FIXED_EST_NOW);
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment secondSpine = appointment(
                "a-spine-2",
                "arrived",
                Instant.parse("2027-01-10T18:00:00Z"),
                Instant.parse("2027-01-10T18:30:00Z"),
                "Follow-Up",
                null,
                List.of("Spine Follow-Up"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        Appointment firstSpine = appointment(
                "a-spine-1",
                "booked",
                Instant.parse("2027-01-06T15:30:00Z"),
                Instant.parse("2027-01-06T16:00:00Z"),
                "MRI Review",
                null,
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        Appointment pcp = appointment(
                "a-pcp",
                "booked",
                Instant.parse("2027-01-07T14:00:00Z"),
                Instant.parse("2027-01-07T14:30:00Z"),
                "Annual Physical",
                null,
                List.of("Primary Care"),
                List.of("Internal Medicine"),
                "prac-pcp",
                "Dr. PCP",
                "loc-pcp",
                "Primary Care Clinic",
                false);
        Appointment pt = appointment(
                "a-pt",
                "booked",
                Instant.parse("2027-01-08T14:00:00Z"),
                Instant.parse("2027-01-08T15:00:00Z"),
                "Spine PT Session",
                null,
                List.of("Spine"),
                List.of("Physical Therapy"),
                "prac-pt",
                "PT Clinician",
                "loc-pt",
                "Moss-Magee Spine PT",
                false);

        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(secondSpine, pcp, pt, firstSpine));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        stubPractitioner(WIRE_MOCK, EPIC_BASE, practitioner("prac-thorne", "Dr. Marcus Thorne, MD", List.of("MD")));
        stubPractitionerRoles(
                WIRE_MOCK,
                EPIC_BASE,
                "prac-thorne",
                List.of(practitionerRole(
                        "r1",
                        "prac-thorne",
                        List.of("Attending Surgeon"),
                        List.of("Orthopedic Spine"),
                        List.of("loc-spine"),
                        List.of("Jefferson Spine Clinic"))));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location(
                        "loc-spine",
                        "Jefferson Spine Clinic",
                        "111 S. 11th St, Suite 400",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-7000",
                        false));

        OutpatientSchedule schedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));

        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                        .withQueryParam("service-category", equalTo("appointment"))
                        .withQueryParam("date", equalTo("ge2027-01-06"))
                        .withHeader("Authorization", equalTo("Bearer tok")));
        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                        .withQueryParam("service-category", equalTo("surgery")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-thorne")));
        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(EPIC_BASE + "/PractitionerRole"))
                        .withQueryParam("practitioner", equalTo("prac-thorne")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-pcp")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-pt")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-spine")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-pcp")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-pt")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")));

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
    void cancelsSlowSiblingImmediatelyWhenPeerReturns401() {
        testClock.fixAt(FIXED_EST_NOW);
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(fhirOk(bundleJson()).withFixedDelay(5_000)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(fhirStatus(401)));

        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("expired")))
                .isInstanceOf(FhirUnauthorizedException.class);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertThat(elapsedMillis).isLessThan(2_000);
    }

    @Test
    void propagates401FromStage2AndStage3EnrichmentAndReferralFallback() {
        testClock.fixAt(FIXED_EST_NOW);
        Appointment spineAppt = appointment(
                "a1",
                "booked",
                Instant.parse("2027-01-08T15:00:00Z"),
                Instant.parse("2027-01-08T15:30:00Z"),
                "Spine Visit",
                null,
                List.of("Spine"),
                List.of(),
                "prac-1",
                "Dr. A",
                "loc-1",
                "Jefferson Spine",
                false);

        // Stage 2: PractitionerRole 401
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-1"))
                .willReturn(fhirStatus(401)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        // Stage 3: Location 401
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Location/loc-1")).willReturn(fhirStatus(401)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        // Fallback: ServiceRequest 401
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of());
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")).willReturn(fhirStatus(401)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
    }

    @Test
    void fallsBackToActorDisplayOn404EnrichmentAndThrowsOnNon401Failures() {
        testClock.fixAt(FIXED_EST_NOW);
        Appointment spineAppt = appointment(
                "a1",
                "booked",
                Instant.parse("2027-01-08T15:00:00Z"),
                Instant.parse("2027-01-08T15:30:00Z"),
                "Spine Visit",
                null,
                List.of("Spine"),
                List.of(),
                "prac-1",
                "Fallback Actor Name",
                "loc-1",
                "Jefferson Spine",
                false);

        // 404 on Practitioner and Location -> falls back cleanly to actor display
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());

        OutpatientSchedule schedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(schedule.status()).isEqualTo(OutpatientStatus.VISIT_SCHEDULED);
        assertThat(schedule.spineVisits()).hasSize(1);
        assertThat(schedule.spineVisits().getFirst().clinicianName()).isEqualTo("Fallback Actor Name");
        assertThat(schedule.spineVisits().getFirst().streetAddress()).isNull();

        // 503 on clinic appointments
        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(fhirStatus(503)));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        // 503 on surgery appointments
        WIRE_MOCK.resetAll();
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(fhirStatus(503)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        // 500 on Practitioner
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(
                get(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-1")).willReturn(fhirStatus(500)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        // 500 on PractitionerRole
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/PractitionerRole")).willReturn(fhirStatus(500)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        // 500 on Location
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of(spineAppt));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Location/loc-1")).willReturn(fhirStatus(500)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);

        // 500 on ServiceRequest fallback
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of());
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")).willReturn(fhirStatus(500)));
        assertThatThrownBy(() -> outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    @Test
    void enforcesSameDayCutoffExcludedStatusesAndEdtTimezoneWindow() {
        Instant summerNow = Instant.parse("2027-07-15T14:30:00Z");
        testClock.fixAt(summerNow);
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "appointment",
                List.of(
                        appointment(
                                "a-in-progress-no-end",
                                "checked-in",
                                summerNow.minus(Duration.ofMinutes(30)),
                                null,
                                "Same-day Spine Visit",
                                null,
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
                                null,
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
                                null,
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
                                null,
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
                                null,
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
                                null,
                                List.of("Spine"),
                                List.of(),
                                "p1",
                                "Dr. A",
                                "loc-1",
                                "Jefferson Spine",
                                false)));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());

        OutpatientSchedule schedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));

        assertThat(schedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("a-in-progress-no-end");
        assertThat(schedule.spineVisits().getFirst().start()).isEqualTo(summerNow.minus(Duration.ofMinutes(30)));
    }

    @Test
    void handlesTelehealthSurgeryStatusReferralSelectionAndEmptyState() {
        testClock.fixAt(FIXED_EST_NOW);

        // Telehealth visit
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "appointment",
                List.of(appointment(
                        "a-video",
                        "booked",
                        Instant.parse("2027-01-12T19:00:00Z"),
                        Instant.parse("2027-01-12T19:30:00Z"),
                        "Video Follow-Up",
                        null,
                        List.of("Spine Telehealth"),
                        List.of(),
                        "p-pa",
                        "Maya Patel, PA-C",
                        "loc-v",
                        "Jefferson Video Visit",
                        true)));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "surgery", List.of());
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-v", "Jefferson Video Visit", null, null, null, null, "1-800-533-3669", true));
        OutpatientSchedule thSchedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(thSchedule.spineVisits().getFirst().telehealth()).isTrue();
        assertThat(thSchedule.spineVisits().getFirst().streetAddress()).isNull();

        // Non-spine surgery -> OUTPATIENT_CARE
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of());
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "surgery",
                List.of(appointment(
                        "surg-eye",
                        "booked",
                        Instant.parse("2027-01-20T13:00:00Z"),
                        Instant.parse("2027-01-20T14:00:00Z"),
                        "Cataract Extraction",
                        null,
                        List.of("Ophthalmology"),
                        List.of("Ophthalmology"),
                        "p-eye",
                        "Dr. Eye",
                        "loc-eye",
                        "Eye Center",
                        false)));
        OutpatientSchedule eyeSchedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(eyeSchedule.status()).isEqualTo(OutpatientStatus.OUTPATIENT_CARE);
        assertThat(eyeSchedule.nextSurgeryAt()).isNull();
        assertThat(eyeSchedule.spineVisits()).isEmpty();
        assertThat(eyeSchedule.activeReferral()).isNull();

        // Spine surgery -> SURGERY_SCHEDULED
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-1", "appointment", List.of());
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "surgery",
                List.of(appointment(
                        "surg-spine",
                        "booked",
                        Instant.parse("2027-02-10T12:30:00Z"),
                        Instant.parse("2027-02-10T15:00:00Z"),
                        "Jefferson Spine OR",
                        null,
                        List.of("Spine"),
                        List.of("Neurosurgery"),
                        "p-s",
                        "Dr. Marcus Thorne, MD",
                        "loc-or",
                        "Jefferson Spine OR",
                        false)));
        OutpatientSchedule surgSchedule = outpatientCareService.loadSchedule("pat-1", FhirCallContext.epic("tok"));
        assertThat(surgSchedule.status()).isEqualTo(OutpatientStatus.SURGERY_SCHEDULED);
        assertThat(surgSchedule.nextSurgeryAt()).isEqualTo(Instant.parse("2027-02-10T12:30:00Z"));

        // Active referral selection -> READY_TO_SCHEDULE with zero Location calls
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-jordan", "appointment", List.of());
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-jordan", "surgery", List.of());
        stubReferrals(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-jordan",
                List.of(
                        referral(
                                "ref-old",
                                "active",
                                Instant.parse("2026-12-01T10:00:00Z"),
                                "Dr. Old",
                                List.of("Referral"),
                                List.of("Spine Consult"),
                                List.of("Jefferson Spine"),
                                null),
                        referral(
                                "ref-new",
                                "active",
                                Instant.parse("2026-12-15T10:00:00Z"),
                                "Dr. New PCP",
                                List.of("Referral"),
                                List.of("Neurosurgery Spine Consult"),
                                List.of("Jefferson Spine \u2014 Dr. Thorne"),
                                "Radiculopathy"),
                        referral(
                                "ref-pt",
                                "active",
                                Instant.parse("2026-12-20T10:00:00Z"),
                                "Dr. PT",
                                List.of("Physical Therapy"),
                                List.of("Moss-Magee Spine PT"),
                                List.of("Moss-Magee Spine PT"),
                                null)));
        OutpatientSchedule refSchedule = outpatientCareService.loadSchedule("pat-jordan", FhirCallContext.epic("tok"));
        assertThat(refSchedule.status()).isEqualTo(OutpatientStatus.READY_TO_SCHEDULE);
        assertThat(refSchedule.activeReferral()).isNotNull();
        assertThat(refSchedule.activeReferral().fhirReferralId()).isEqualTo("ref-new");
        assertThat(refSchedule.activeReferral().requesterDisplay()).isEqualTo("Dr. New PCP");
        assertThat(refSchedule.activeReferral().authoredOn()).isEqualTo(Instant.parse("2026-12-15T10:00:00Z"));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathMatching(EPIC_BASE + "/Location/.*")));
    }

    @Test
    void routesExplicitCallContextIntoVirtualThreadsAcrossEpicAndDemoPaths() {
        testClock.fixAt(FIXED_EST_NOW);
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubEmptyEnrichmentDefaults(WIRE_MOCK, DEMO_BASE);

        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-epic",
                "appointment",
                List.of(appointment(
                        "epic-appt-1",
                        "booked",
                        Instant.parse("2027-01-08T15:00:00Z"),
                        Instant.parse("2027-01-08T15:30:00Z"),
                        "Epic Spine Visit",
                        null,
                        List.of("Spine"),
                        List.of(),
                        "p-epic",
                        "Dr. Epic",
                        "loc-epic",
                        "Jefferson Spine",
                        false)));
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-epic", "surgery", List.of());

        stubAppointments(
                WIRE_MOCK,
                DEMO_BASE,
                "pat-demo",
                "appointment",
                List.of(appointment(
                        "demo-appt-1",
                        "booked",
                        Instant.parse("2027-01-09T15:00:00Z"),
                        Instant.parse("2027-01-09T15:30:00Z"),
                        "Demo Spine Visit",
                        null,
                        List.of("Spine"),
                        List.of(),
                        "p-demo",
                        "Dr. Demo",
                        "loc-demo",
                        "Demo Clinic",
                        false)));
        stubAppointments(WIRE_MOCK, DEMO_BASE, "pat-demo", "surgery", List.of());

        OutpatientSchedule epicSchedule = outpatientCareService.loadSchedule("pat-epic", FhirCallContext.epic("tok"));
        assertThat(epicSchedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("epic-appt-1");
        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                        .withQueryParam("service-category", equalTo("appointment"))
                        .withHeader("Authorization", equalTo("Bearer tok")));

        OutpatientSchedule demoSchedule = outpatientCareService.loadSchedule("pat-demo", FhirCallContext.demo());
        assertThat(demoSchedule.spineVisits())
                .extracting(SpineVisit::fhirAppointmentId)
                .containsExactly("demo-appt-1");
        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Appointment"))
                        .withQueryParam("service-category", equalTo("appointment"))
                        .withHeader("Authorization", absent()));
    }
}
