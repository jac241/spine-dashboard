package edu.jefferson.spine.physicaltherapy;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static edu.jefferson.spine.support.FhirWireMockStubs.DEMO_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.EPIC_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.appointment;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirOk;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirStatus;
import static edu.jefferson.spine.support.FhirWireMockStubs.location;
import static edu.jefferson.spine.support.FhirWireMockStubs.practitioner;
import static edu.jefferson.spine.support.FhirWireMockStubs.referral;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubAppointments;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubEmptyEnrichmentDefaults;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubLocation;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubReferrals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.audit.AuditActor;
import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spring integration tests for {@link PhysicalTherapyService} against the shared cached context,
 * Testcontainers PostgreSQL, and WireMock FHIR R4 server, covering all five PT states (including
 * {@code COMPLETED_ONLY}), merged Epic + manual sorting and stateless pagination, latest-rated
 * relief readout, autocomplete deduplication, transactional manual CRUD + hard-delete auditing,
 * Epic rating FHIR ownership + upsert locking, post-commit FHIR outage preservation, fail-fast
 * {@code 401} abort, and non-{@code 401} outage wrapping.
 */
class PhysicalTherapyServiceTest extends AbstractWebIntegrationTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T15:00:00Z"); // Jan 1, 10:00 AM EST
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final LocalDate TODAY = LocalDate.ofInstant(FIXED_NOW, CLINIC_ZONE);
    private static final AuditActor ACTOR =
            new AuditActor("urn:spine:demo", "actor-proxy-1", "Patient/mock-elena-vance", "ROLE_PATIENT", "127.0.0.1");

    @Autowired
    private PhysicalTherapyService physicalTherapyService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PhysicalTherapyManualSessionRepository manualSessionRepository;

    @Autowired
    private PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Test
    void loadsMergedUpcomingAndCompletedWithAutocompleteAndSliceOnlyPagination() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("mock-elena-vance");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, DEMO_BASE);

        List<Appointment> all = new ArrayList<>();
        all.add(ptAppt("pt-up-2", "booked", FIXED_NOW.plus(Duration.ofDays(13)), "loc-up-2", "Moss-Magee Chestnut"));
        all.add(ptAppt("pt-up-1", "booked", FIXED_NOW.plus(Duration.ofDays(6)), "loc-up-1", "Moss-Magee Spine PT"));
        all.add(ptAppt("pt-cancelled", "cancelled", FIXED_NOW.plus(Duration.ofDays(3)), "loc-up-1", "Moss-Magee"));
        all.add(ptAppt("pt-noshow", "noshow", FIXED_NOW.minus(Duration.ofDays(2)), "loc-up-1", "Moss-Magee"));
        all.add(appointment(
                "spine-1",
                "booked",
                FIXED_NOW.plus(Duration.ofDays(5)),
                FIXED_NOW.plus(Duration.ofDays(5)).plus(Duration.ofMinutes(30)),
                "Spine Consultation",
                "Follow-up",
                List.of("Spine"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Thorne",
                "loc-spine",
                "Jefferson Spine Clinic",
                false));

        for (int i = 1; i <= 12; i++) {
            all.add(ptAppt(
                    "pt-past-" + i,
                    "fulfilled",
                    FIXED_NOW.minus(Duration.ofDays(i * 4L)),
                    "loc-past-" + i,
                    "Moss-Magee PT"));
            stubLocation(
                    WIRE_MOCK,
                    DEMO_BASE,
                    location(
                            "loc-past-" + i,
                            "Moss-Magee PT \u2014 Center City",
                            "1513 Race St",
                            "Philadelphia",
                            "PA",
                            "19102",
                            "215-587-3000",
                            false));
        }
        stubAppointments(WIRE_MOCK, DEMO_BASE, "mock-elena-vance", "appointment", all);
        stubLocation(
                WIRE_MOCK,
                DEMO_BASE,
                location(
                        "loc-up-1",
                        "Moss-Magee Spine PT",
                        "1513 Race St",
                        "Philadelphia",
                        "PA",
                        "19102",
                        "215-587-3000",
                        false));
        stubLocation(
                WIRE_MOCK,
                DEMO_BASE,
                location(
                        "loc-up-2",
                        "Moss-Magee PT \u2014 Chestnut St",
                        "833 Chestnut St",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-587-3100",
                        false));

        manualSessionRepository.saveAllAndFlush(List.of(
                new PhysicalTherapyManualSessionEntity(
                        patientUuid,
                        TODAY.minusDays(1),
                        PhysicalTherapyModality.AQUATIC_THERAPY,
                        "Ivy Rehab \u2014 South Philly",
                        "Dana Kim, PT",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40)),
                new PhysicalTherapyManualSessionEntity(
                        patientUuid,
                        TODAY.minusDays(6),
                        PhysicalTherapyModality.UNSURE,
                        "moss-magee  pt \u2014 center city",
                        "Override Therapist, PT",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.WORSE, 0))));

        // 1. Summary fetches Location only for next upcoming PT visit and reports merged count + latest relief
        PhysicalTherapySummary summary =
                physicalTherapyService.loadSummary(patientUuid, "mock-elena-vance", FhirCallContext.demo());
        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Appointment"))
                        .withQueryParam("date", equalTo("ge2026-07-05"))
                        .withQueryParam("status", equalTo("booked,arrived,checked-in,fulfilled")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Location/loc-up-1")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Location/loc-up-2")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/ServiceRequest")));
        assertThat(summary.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_AND_COMPLETED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.completedCount()).isEqualTo(14);
        assertThat(summary.primaryClinicName()).isEqualTo("Moss-Magee Spine PT");
        assertThat(summary.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));

        // 2. Full sessions load merges 12 Epic + 2 manual -> Visit #14..#10, 9 remaining, autocomplete deduped
        PhysicalTherapySessions sessions =
                physicalTherapyService.loadSessions(patientUuid, "mock-elena-vance", FhirCallContext.demo());
        assertThat(sessions.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_AND_COMPLETED);
        assertThat(sessions.firstCompletedPage().totalCompletedCount()).isEqualTo(14);
        assertThat(sessions.firstCompletedPage().remainingCount()).isEqualTo(9);
        assertThat(sessions.firstCompletedPage().sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(14, 13, 12, 11, 10);
        assertThat(sessions.firstCompletedPage().sessions().getFirst().source())
                .isEqualTo(PhysicalTherapySessionSource.MANUAL);
        assertThat(sessions.firstCompletedPage().sessions().get(1).source())
                .isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(sessions.firstCompletedPage().sessions().get(2).source())
                .isEqualTo(PhysicalTherapySessionSource.MANUAL);
        assertThat(sessions.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));
        assertThat(sessions.minVisitDate()).isEqualTo(TODAY.minusDays(180));
        assertThat(sessions.maxVisitDate()).isEqualTo(TODAY);

        assertThat(sessions.locationSuggestions())
                .extracting(PhysicalTherapyLocationSuggestion::clinicName)
                .containsExactly(
                        "Moss-Magee PT \u2014 Chestnut St",
                        "Moss-Magee Spine PT",
                        "Ivy Rehab \u2014 South Philly",
                        "Moss-Magee PT \u2014 Center City");
        PhysicalTherapyLocationSuggestion deduped =
                sessions.locationSuggestions().get(3);
        assertThat(deduped.source()).isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(deduped.streetAddress()).isEqualTo("1513 Race St, Philadelphia, PA 19102");
        assertThat(deduped.lastTherapistName()).isEqualTo("Alex Rivera, PT, DPT");
        assertThat(deduped.lastVisitDate()).isEqualTo(TODAY.minusDays(4));

        // 3. loadCompletedPage fetches locations strictly for Epic items in the requested slice
        WIRE_MOCK.resetRequests();
        PhysicalTherapyCompletedPage page2 =
                physicalTherapyService.loadCompletedPage(patientUuid, "mock-elena-vance", FhirCallContext.demo(), 2);
        assertThat(page2.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(9, 8, 7, 6, 5);
        for (int i = 4; i <= 8; i++) {
            WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Location/loc-past-" + i)));
        }
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Location/loc-past-1")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(DEMO_BASE + "/Location/loc-past-9")));

        // 4. Out-of-range page returns empty without location calls; non-positive normalizes to page 1
        WIRE_MOCK.resetRequests();
        PhysicalTherapyCompletedPage beyond =
                physicalTherapyService.loadCompletedPage(patientUuid, "mock-elena-vance", FhirCallContext.demo(), 99);
        assertThat(beyond.sessions()).isEmpty();
        assertThat(beyond.hasMore()).isFalse();
        WIRE_MOCK.verify(0, getRequestedFor(urlPathMatching(DEMO_BASE + "/Location/.*")));

        PhysicalTherapyCompletedPage normalized =
                physicalTherapyService.loadCompletedPage(patientUuid, "mock-elena-vance", FhirCallContext.demo(), 0);
        assertThat(normalized.currentPage()).isEqualTo(1);
        assertThat(normalized.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(14, 13, 12, 11, 10);
    }

    @Test
    void coversUpcomingOnlyReferralActiveCompletedOnlyAndNoRecordsStates() {
        testClock.fixAt(FIXED_NOW);
        UUID robertUuid = createPatient("mock-robert-chen");
        UUID jordanUuid = createPatient("mock-jordan-ellis");
        UUID mayaUuid = createPatient("mock-maya-brooks");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, DEMO_BASE);

        // UPCOMING_ONLY (Robert Chen)
        stubAppointments(
                WIRE_MOCK,
                DEMO_BASE,
                "mock-robert-chen",
                "appointment",
                List.of(ptAppt(
                        "pt-robert", "booked", FIXED_NOW.plus(Duration.ofDays(10)), "loc-pt", "Moss-Magee Spine PT")));
        PhysicalTherapySessions robert =
                physicalTherapyService.loadSessions(robertUuid, "mock-robert-chen", FhirCallContext.demo());
        assertThat(robert.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_ONLY);
        assertThat(robert.latestReliefRating()).isNull();

        // REFERRAL_ACTIVE (Jordan Ellis)
        stubAppointments(WIRE_MOCK, DEMO_BASE, "mock-jordan-ellis", "appointment", List.of());
        stubReferrals(
                WIRE_MOCK,
                DEMO_BASE,
                "mock-jordan-ellis",
                List.of(referral(
                        "ref-pt-new",
                        "active",
                        Instant.parse("2026-12-28T10:00:00Z"),
                        "Dr. Lee",
                        List.of("Physical Therapy"),
                        List.of("Moss-Magee Spine PT Evaluation"),
                        List.of("Moss-Magee Spine PT"),
                        "Outpatient therapy referral")));
        PhysicalTherapySummary jordanSummary =
                physicalTherapyService.loadSummary(jordanUuid, "mock-jordan-ellis", FhirCallContext.demo());
        assertThat(jordanSummary.status()).isEqualTo(PhysicalTherapyStatus.REFERRAL_ACTIVE);
        assertThat(jordanSummary.activeReferral()).isNotNull();

        // NO_RECORDS (Maya Brooks initially)
        stubAppointments(WIRE_MOCK, DEMO_BASE, "mock-maya-brooks", "appointment", List.of());
        PhysicalTherapySessions mayaEmpty =
                physicalTherapyService.loadSessions(mayaUuid, "mock-maya-brooks", FhirCallContext.demo());
        assertThat(mayaEmpty.status()).isEqualTo(PhysicalTherapyStatus.NO_RECORDS);
        assertThat(mayaEmpty.locationSuggestions()).isEmpty();

        // COMPLETED_ONLY (Maya Brooks after logging a manual session)
        manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                mayaUuid,
                TODAY,
                PhysicalTherapyModality.UNSURE,
                "Outside PT Clinic",
                null,
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));
        PhysicalTherapySessions mayaCompletedOnly =
                physicalTherapyService.loadSessions(mayaUuid, "mock-maya-brooks", FhirCallContext.demo());
        assertThat(mayaCompletedOnly.status()).isEqualTo(PhysicalTherapyStatus.COMPLETED_ONLY);
        assertThat(mayaCompletedOnly.firstCompletedPage().totalCompletedCount()).isEqualTo(1);
        assertThat(mayaCompletedOnly.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0));
        assertThat(mayaCompletedOnly.firstCompletedPage().sessions().getFirst().clinicianName())
                .isNull();
    }

    @Test
    void validatesManualCrudHardDeletesWithAtomicNonPhiAuditAndPreservesCommitOnRefreshOutage() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-1");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, DEMO_BASE);
        stubAppointments(WIRE_MOCK, DEMO_BASE, "pat-1", "appointment", List.of());

        // Validation rejects future date, date < today - 180, blank clinic without writing audits
        assertThatThrownBy(() -> physicalTherapyService.createManualSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.demo(),
                        new PhysicalTherapyManualSessionInput(
                                TODAY.plusDays(1),
                                PhysicalTherapyModality.UNSURE,
                                "Clinic",
                                null,
                                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionValidationException.class);
        assertThatThrownBy(() -> physicalTherapyService.createManualSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.demo(),
                        new PhysicalTherapyManualSessionInput(
                                TODAY.minusDays(181),
                                PhysicalTherapyModality.UNSURE,
                                "Clinic",
                                null,
                                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionValidationException.class);
        assertThatThrownBy(() -> physicalTherapyService.createManualSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.demo(),
                        new PhysicalTherapyManualSessionInput(
                                TODAY,
                                PhysicalTherapyModality.UNSURE,
                                "   ",
                                null,
                                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionValidationException.class);
        assertThat(auditEventRepository.findAll()).isEmpty();

        // Valid create trims clinic, normalizes blank therapist to null, and commits row + audit atomically
        physicalTherapyService.createManualSession(
                patientUuid,
                "pat-1",
                FhirCallContext.demo(),
                new PhysicalTherapyManualSessionInput(
                        TODAY,
                        PhysicalTherapyModality.LUMBAR_STABILIZATION,
                        "  Ivy Rehab  ",
                        "   ",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 35)),
                ACTOR);
        PhysicalTherapyManualSessionEntity persisted = manualSessionRepository
                .findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        patientUuid, TODAY.minusDays(180))
                .getFirst();
        assertThat(persisted.getClinicName()).isEqualTo("Ivy Rehab");
        assertThat(persisted.getTherapistName()).isNull();

        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED))
                .singleElement()
                .satisfies((AuditEventEntity ev) -> {
                    assertThat(ev.getPatientId()).isEqualTo(patientUuid);
                    assertThat(ev.getActorSubject()).isEqualTo(ACTOR.subject());
                    assertThat(ev.getDetails())
                            .containsEntry("sessionId", persisted.getId().toString())
                            .containsEntry("reliefOutcome", "IMPROVED")
                            .containsEntry("sessionSource", "MANUAL")
                            .doesNotContainKeys("clinicName", "therapistName");
                });

        // Unowned delete throws PhysicalTherapySessionNotFoundException
        assertThatThrownBy(() -> physicalTherapyService.deleteManualSession(
                        patientUuid, "pat-1", FhirCallContext.demo(), UUID.randomUUID(), ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);

        // Owned delete hard-deletes and commits PHYSICAL_THERAPY_SESSION_DELETED
        physicalTherapyService.deleteManualSession(
                patientUuid, "pat-1", FhirCallContext.demo(), persisted.getId(), ACTOR);
        assertThat(manualSessionRepository.findByIdAndPatientId(persisted.getId(), patientUuid))
                .isEmpty();
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PHYSICAL_THERAPY_SESSION_DELETED))
                .singleElement()
                .satisfies(ev -> assertThat(ev.getDetails())
                        .containsEntry("sessionId", persisted.getId().toString())
                        .containsEntry("sessionSource", "MANUAL"));

        // Post-commit FHIR outage preserves local commit and audit
        WIRE_MOCK.stubFor(get(urlPathEqualTo(DEMO_BASE + "/Appointment"))
                .withQueryParam("patient", equalTo("pat-1"))
                .willReturn(fhirStatus(503)));
        assertThatThrownBy(() -> physicalTherapyService.createManualSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.demo(),
                        new PhysicalTherapyManualSessionInput(
                                TODAY,
                                PhysicalTherapyModality.UNSURE,
                                "Committed PT Clinic",
                                null,
                                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)),
                        ACTOR))
                .isInstanceOf(FhirDataUnavailableException.class);
        assertThat(manualSessionRepository.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        patientUuid, TODAY.minusDays(180)))
                .extracting(PhysicalTherapyManualSessionEntity::getClinicName)
                .containsExactly("Committed PT Clinic");
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED))
                .hasSize(2);
    }

    @Test
    void verifiesEpicFhirOwnershipOnRatingUpsertAndRejectsInvalidOrUnownedIds() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-1");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "appointment",
                List.of(
                        ptAppt(
                                "pt-fulfilled-1",
                                "fulfilled",
                                FIXED_NOW.minus(Duration.ofDays(3)),
                                "loc-1",
                                "Moss-Magee PT"),
                        ptAppt("pt-booked-1", "booked", FIXED_NOW.plus(Duration.ofDays(3)), "loc-1", "Moss-Magee PT"),
                        ptAppt("pt-ot-1", "fulfilled", FIXED_NOW.minus(Duration.ofDays(2)), "loc-ot", "Building A")));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-1", "Moss-Magee PT", "1513 Race St", null, null, null, null, false));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", null, null, null, null, false));

        // Invalid syntax rejected BEFORE any FHIR call
        assertThatThrownBy(() -> physicalTherapyService.rateEpicSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "bad/id?x=1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment")));

        // Upcoming booked, unknown, and OT-excluded appointments rejected without writing rating
        assertThatThrownBy(() -> physicalTherapyService.rateEpicSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-booked-1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);
        assertThatThrownBy(() -> physicalTherapyService.rateEpicSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-other-patient",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);
        assertThatThrownBy(() -> physicalTherapyService.rateEpicSession(
                        patientUuid,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-ot-1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);
        assertThat(epicSessionRatingRepository.findByPatientId(patientUuid)).isEmpty();

        // Valid matched fulfilled PT appointment upserts in PostgreSQL and audits atomically
        PhysicalTherapyRatingUpdateResult result = physicalTherapyService.rateEpicSession(
                patientUuid,
                "pat-1",
                FhirCallContext.epic("tok"),
                "pt-fulfilled-1",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 55),
                ACTOR);
        assertThat(result.updatedSession().reliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 55));
        assertThat(result.updatedSession().visitSummary()).isEqualTo("McKenzie Extension & Core");
        assertThat(result.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 55));

        // Re-rating the same appointment updates in place under lock without duplicate rows
        PhysicalTherapyRatingUpdateResult updatedResult = physicalTherapyService.rateEpicSession(
                patientUuid,
                "pat-1",
                FhirCallContext.epic("tok"),
                "pt-fulfilled-1",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0),
                ACTOR);
        assertThat(updatedResult.updatedSession().reliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0));
        assertThat(epicSessionRatingRepository.findByPatientId(patientUuid)).hasSize(1);
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PHYSICAL_THERAPY_RELIEF_RATED))
                .hasSize(2);
    }

    @Test
    void rechecksLocationExclusionAndHandles401AndNon401Failures() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-1");

        // Location.name exposes Occupational Therapy -> excluded
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "appointment",
                List.of(ptAppt(
                        "pt-disguised-ot", "booked", FIXED_NOW.plus(Duration.ofDays(4)), "loc-ot", "Building A")));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", null, null, null, null, false));
        PhysicalTherapySummary summary =
                physicalTherapyService.loadSummary(patientUuid, "pat-1", FhirCallContext.epic("tok"));
        assertThat(summary.status()).isEqualTo(PhysicalTherapyStatus.NO_RECORDS);
        assertThat(summary.upcomingCount()).isEqualTo(0);

        // Fail-fast 401 cancellation during practitioner enrichment
        WIRE_MOCK.resetAll();
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-1",
                "appointment",
                List.of(
                        ptApptWithPrac("pt-a", FIXED_NOW.plus(Duration.ofDays(2)), "prac-1", "loc-1"),
                        ptApptWithPrac("pt-b", FIXED_NOW.plus(Duration.ofDays(3)), "prac-2", "loc-1")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-1"))
                .willReturn(fhirOk(practitioner("prac-1", "Slow PT", List.of())).withFixedDelay(5_000)));
        WIRE_MOCK.stubFor(
                get(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-2")).willReturn(fhirStatus(401)));

        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> physicalTherapyService.loadSessions(patientUuid, "pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .isLessThan(2_000);

        // Non-401 error wraps into FhirDataUnavailableException even when manual rows exist in PostgreSQL
        WIRE_MOCK.resetAll();
        manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                patientUuid,
                TODAY,
                PhysicalTherapyModality.UNSURE,
                "Manual Clinic",
                null,
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment")).willReturn(fhirStatus(503)));
        assertThatThrownBy(() -> physicalTherapyService.loadSessions(patientUuid, "pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private UUID createPatient(String fhirPatientId) {
        return patientRepository
                .saveAndFlush(new PatientEntity(fhirPatientId, null, null, "Test Patient " + fhirPatientId))
                .getId();
    }

    private static Appointment ptAppt(String id, String status, Instant start, String locId, String locDisplay) {
        return appointment(
                id,
                status,
                start,
                start.plus(Duration.ofMinutes(45)),
                "McKenzie Extension & Core",
                "Therapy Session",
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                "prac-rivera",
                "Alex Rivera, PT, DPT",
                locId,
                locDisplay,
                false);
    }

    private static Appointment ptApptWithPrac(String id, Instant start, String pracId, String locId) {
        return appointment(
                id,
                "booked",
                start,
                start.plus(Duration.ofMinutes(45)),
                "PT Session",
                "Therapy Session",
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                pracId,
                "Therapist",
                locId,
                "Moss-Magee PT",
                false);
    }
}
