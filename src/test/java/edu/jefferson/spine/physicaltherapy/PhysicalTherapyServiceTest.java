package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.audit.AuditService;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests for {@link PhysicalTherapyService} covering all five PT states (including
 * {@code COMPLETED_ONLY}), merged Epic + manual sorting and stateless pagination, latest-rated
 * relief readout, autocomplete deduplication (Epic winning, newest-first, latest therapist),
 * manual CRUD + hard-delete auditing, Epic rating FHIR ownership verification, fail-fast
 * {@code 401} cancellation, and non-{@code 401} wrapping.
 */
class PhysicalTherapyServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-01T15:00:00Z"); // Jan 1, 10:00 AM EST
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final LocalDate TODAY = LocalDate.ofInstant(FIXED_NOW, CLINIC_ZONE);
    private static final UUID PATIENT_UUID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final PhysicalTherapyAuditActor ACTOR = new PhysicalTherapyAuditActor(
            "urn:spine:demo", "actor-proxy-1", "Patient/mock-elena-vance", "ROLE_PATIENT", "127.0.0.1");

    @Test
    void loadsMergedUpcomingAndCompletedWithAutocompleteAndSliceOnlyPagination() {
        StubGateway gateway = new StubGateway();
        List<FhirAppointmentSummary> all = new ArrayList<>();
        all.add(ptAppt("pt-up-2", "booked", FIXED_NOW.plus(Duration.ofDays(13)), "loc-up-2", "Moss-Magee Chestnut"));
        all.add(ptAppt("pt-up-1", "booked", FIXED_NOW.plus(Duration.ofDays(6)), "loc-up-1", "Moss-Magee Spine PT"));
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
                            "loc-past-" + i,
                            "Moss-Magee PT — Center City",
                            "1513 Race St",
                            "1513 Race St, Philadelphia, PA 19102",
                            "215-587-3000",
                            false));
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

        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        AuditService auditService = mock(AuditService.class);

        PhysicalTherapyManualSessionEntity manualNewest = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                TODAY.minusDays(1),
                PhysicalTherapyModality.AQUATIC_THERAPY,
                "Ivy Rehab — South Philly",
                "Dana Kim, PT",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));
        PhysicalTherapyManualSessionEntity manualDupClinic = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                TODAY.minusDays(6),
                PhysicalTherapyModality.UNSURE,
                "moss-magee  pt — center city",
                "Override Therapist, PT",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.WORSE, 0));

        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        PATIENT_UUID, TODAY.minusDays(180)))
                .thenReturn(List.of(manualNewest, manualDupClinic));
        when(epicRatingRepo.findByPatientId(PATIENT_UUID)).thenReturn(List.of());

        PhysicalTherapyService service =
                createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService);

        // 1. Summary fetches Location only for next upcoming PT visit and reports merged count + latest relief
        PhysicalTherapySummary summary = service.loadSummary(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo());
        assertThat(gateway.lastFromDate).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(gateway.lastStatuses).containsExactly("booked", "arrived", "checked-in", "fulfilled");
        assertThat(gateway.locationCalls).containsExactly("loc-up-1");
        assertThat(gateway.referralCalls.get()).isEqualTo(0);
        assertThat(summary.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_AND_COMPLETED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.completedCount()).isEqualTo(14);
        assertThat(summary.primaryClinicName()).isEqualTo("Moss-Magee Spine PT");
        assertThat(summary.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40));

        // 2. Full sessions load merges 12 Epic + 2 manual -> Visit #14..#10, 9 remaining, autocomplete deduped
        gateway.locationCalls.clear();
        PhysicalTherapySessions sessions =
                service.loadSessions(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo());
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

        // Autocomplete: Epic wins on normalized clinic name; sorted newest-first
        assertThat(sessions.locationSuggestions())
                .extracting(PhysicalTherapyLocationSuggestion::clinicName)
                .containsExactly(
                        "Moss-Magee PT — Chestnut St",
                        "Moss-Magee Spine PT",
                        "Ivy Rehab — South Philly",
                        "Moss-Magee PT — Center City");
        PhysicalTherapyLocationSuggestion deduped =
                sessions.locationSuggestions().get(3);
        assertThat(deduped.source()).isEqualTo(PhysicalTherapySessionSource.EPIC);
        assertThat(deduped.streetAddress()).isEqualTo("1513 Race St, Philadelphia, PA 19102");
        assertThat(deduped.lastTherapistName()).isEqualTo("Alex Rivera, PT, DPT");
        assertThat(deduped.lastVisitDate()).isEqualTo(TODAY.minusDays(4));

        // 3. loadCompletedPage fetches locations strictly for Epic items in the requested slice
        gateway.locationCalls.clear();
        PhysicalTherapyCompletedPage page2 =
                service.loadCompletedPage(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo(), 2);
        assertThat(page2.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(9, 8, 7, 6, 5);
        assertThat(gateway.locationCalls)
                .containsExactlyInAnyOrder("loc-past-4", "loc-past-5", "loc-past-6", "loc-past-7", "loc-past-8");

        // 4. Out-of-range page returns empty without location calls; non-positive normalizes to page 1
        gateway.locationCalls.clear();
        PhysicalTherapyCompletedPage beyond =
                service.loadCompletedPage(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo(), 99);
        assertThat(beyond.sessions()).isEmpty();
        assertThat(beyond.hasMore()).isFalse();
        assertThat(gateway.locationCalls).isEmpty();

        PhysicalTherapyCompletedPage normalized =
                service.loadCompletedPage(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo(), 0);
        assertThat(normalized.currentPage()).isEqualTo(1);
        assertThat(normalized.sessions())
                .extracting(PhysicalTherapySession::visitNumber)
                .containsExactly(14, 13, 12, 11, 10);
    }

    @Test
    void coversUpcomingOnlyReferralActiveCompletedOnlyAndNoRecordsStates() {
        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        AuditService auditService = mock(AuditService.class);
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(epicRatingRepo.findByPatientId(any())).thenReturn(List.of());

        // UPCOMING_ONLY (Robert Chen)
        StubGateway upcomingOnlyGw = new StubGateway();
        upcomingOnlyGw.appointments = List.of(
                ptAppt("pt-robert", "booked", FIXED_NOW.plus(Duration.ofDays(10)), "loc-pt", "Moss-Magee Spine PT"));
        PhysicalTherapySessions robert = createService(
                        upcomingOnlyGw, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                .loadSessions(PATIENT_UUID, "mock-robert-chen", FhirCallContext.demo());
        assertThat(robert.status()).isEqualTo(PhysicalTherapyStatus.UPCOMING_ONLY);
        assertThat(robert.latestReliefRating()).isNull();

        // REFERRAL_ACTIVE (Jordan Ellis)
        StubGateway referralGw = new StubGateway();
        referralGw.referrals = List.of(new FhirReferralSummary(
                "ref-pt-new",
                "active",
                Instant.parse("2026-12-28T10:00:00Z"),
                "Dr. Lee",
                List.of("Physical Therapy"),
                List.of("Moss-Magee Spine PT Evaluation"),
                List.of("Moss-Magee Spine PT"),
                "Outpatient therapy referral"));
        PhysicalTherapySummary jordanSummary = createService(
                        referralGw, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                .loadSummary(PATIENT_UUID, "mock-jordan-ellis", FhirCallContext.demo());
        assertThat(jordanSummary.status()).isEqualTo(PhysicalTherapyStatus.REFERRAL_ACTIVE);
        assertThat(jordanSummary.activeReferral()).isNotNull();

        // NO_RECORDS (Maya Brooks initially)
        StubGateway emptyGw = new StubGateway();
        PhysicalTherapySessions mayaEmpty = createService(
                        emptyGw, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                .loadSessions(PATIENT_UUID, "mock-maya-brooks", FhirCallContext.demo());
        assertThat(mayaEmpty.status()).isEqualTo(PhysicalTherapyStatus.NO_RECORDS);
        assertThat(mayaEmpty.locationSuggestions()).isEmpty();

        // COMPLETED_ONLY (Maya Brooks after logging a manual session)
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        PATIENT_UUID, TODAY.minusDays(180)))
                .thenReturn(List.of(new PhysicalTherapyManualSessionEntity(
                        PATIENT_UUID,
                        TODAY,
                        PhysicalTherapyModality.UNSURE,
                        "Outside PT Clinic",
                        null,
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0))));
        PhysicalTherapySessions mayaCompletedOnly = createService(
                        emptyGw, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                .loadSessions(PATIENT_UUID, "mock-maya-brooks", FhirCallContext.demo());
        assertThat(mayaCompletedOnly.status()).isEqualTo(PhysicalTherapyStatus.COMPLETED_ONLY);
        assertThat(mayaCompletedOnly.firstCompletedPage().totalCompletedCount()).isEqualTo(1);
        assertThat(mayaCompletedOnly.latestReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0));
        assertThat(mayaCompletedOnly.firstCompletedPage().sessions().getFirst().clinicianName())
                .isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void validatesManualCrudAndHardDeletesWithNonPhiAuditDetails() {
        StubGateway gateway = new StubGateway();
        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        AuditService auditService = mock(AuditService.class);
        when(manualRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(epicRatingRepo.findByPatientId(any())).thenReturn(List.of());

        PhysicalTherapyService service =
                createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService);

        // Validation rejects future date, date < today - 180, blank clinic
        assertThatThrownBy(() -> service.createManualSession(
                        PATIENT_UUID,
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
        assertThatThrownBy(() -> service.createManualSession(
                        PATIENT_UUID,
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
        assertThatThrownBy(() -> service.createManualSession(
                        PATIENT_UUID,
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

        // Valid create trims clinic and normalizes blank therapist to null
        service.createManualSession(
                PATIENT_UUID,
                "pat-1",
                FhirCallContext.demo(),
                new PhysicalTherapyManualSessionInput(
                        TODAY,
                        PhysicalTherapyModality.LUMBAR_STABILIZATION,
                        "  Ivy Rehab  ",
                        "   ",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 35)),
                ACTOR);
        ArgumentCaptor<PhysicalTherapyManualSessionEntity> entityCaptor =
                ArgumentCaptor.forClass(PhysicalTherapyManualSessionEntity.class);
        verify(manualRepo).saveAndFlush(entityCaptor.capture());
        assertThat(entityCaptor.getValue().getClinicName()).isEqualTo("Ivy Rehab");
        assertThat(entityCaptor.getValue().getTherapistName()).isNull();

        ArgumentCaptor<Map<String, Object>> detailsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService)
                .recordInCurrentTransaction(
                        eq(AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED),
                        eq(ACTOR.issuer()),
                        eq(ACTOR.subject()),
                        eq(ACTOR.fhirUser()),
                        eq(ACTOR.role()),
                        eq(PATIENT_UUID),
                        eq(ACTOR.remoteIp()),
                        detailsCaptor.capture());
        assertThat(detailsCaptor.getValue())
                .containsKeys("sessionId", "reliefOutcome", "sessionSource")
                .doesNotContainKeys("clinicName", "therapistName");

        // Unowned edit/delete throws PhysicalTherapySessionNotFoundException
        UUID missingId = UUID.randomUUID();
        when(manualRepo.findLockedByIdAndPatientId(missingId, PATIENT_UUID)).thenReturn(Optional.empty());
        assertThatThrownBy(() ->
                        service.deleteManualSession(PATIENT_UUID, "pat-1", FhirCallContext.demo(), missingId, ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);

        // Owned delete hard-deletes and records PHYSICAL_THERAPY_SESSION_DELETED
        PhysicalTherapyManualSessionEntity owned = new PhysicalTherapyManualSessionEntity(
                PATIENT_UUID,
                TODAY,
                PhysicalTherapyModality.UNSURE,
                "Ivy Rehab",
                null,
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0));
        when(manualRepo.findLockedByIdAndPatientId(owned.getId(), PATIENT_UUID)).thenReturn(Optional.of(owned));
        service.deleteManualSession(PATIENT_UUID, "pat-1", FhirCallContext.demo(), owned.getId(), ACTOR);
        verify(manualRepo).delete(owned);
        verify(auditService)
                .recordInCurrentTransaction(
                        eq(AuditEventType.PHYSICAL_THERAPY_SESSION_DELETED),
                        any(),
                        eq(ACTOR.subject()),
                        any(),
                        any(),
                        eq(PATIENT_UUID),
                        any(),
                        any());
    }

    @Test
    void verifiesEpicFhirOwnershipOnRatingUpsertAndRejectsInvalidOrUnownedIds() {
        StubGateway gateway = new StubGateway();
        gateway.appointments = List.of(
                ptAppt("pt-fulfilled-1", "fulfilled", FIXED_NOW.minus(Duration.ofDays(3)), "loc-1", "Moss-Magee PT"),
                ptAppt("pt-booked-1", "booked", FIXED_NOW.plus(Duration.ofDays(3)), "loc-1", "Moss-Magee PT"),
                ptAppt("pt-ot-1", "fulfilled", FIXED_NOW.minus(Duration.ofDays(2)), "loc-ot", "Building A"));
        gateway.locations.put(
                "loc-1",
                new FhirLocationDetails("loc-1", "Moss-Magee PT", "1513 Race St", "1513 Race St", null, false));
        gateway.locations.put(
                "loc-ot",
                new FhirLocationDetails(
                        "loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", "1513 Race St", null, false));

        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        AuditService auditService = mock(AuditService.class);
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(epicRatingRepo.findLockedByPatientIdAndFhirAppointmentId(PATIENT_UUID, "pt-fulfilled-1"))
                .thenReturn(Optional.empty());
        when(epicRatingRepo.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(epicRatingRepo.findByPatientId(PATIENT_UUID))
                .thenReturn(List.of(new PhysicalTherapyEpicSessionRatingEntity(
                        PATIENT_UUID,
                        "pt-fulfilled-1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 55))));

        PhysicalTherapyService service =
                createService(gateway, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService);

        // Invalid syntax rejected before FHIR call
        assertThatThrownBy(() -> service.rateEpicSession(
                        PATIENT_UUID,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "bad/id?x=1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);

        // Upcoming booked appointment rejected
        assertThatThrownBy(() -> service.rateEpicSession(
                        PATIENT_UUID,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-booked-1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);

        // Unknown / other patient's appointment rejected
        assertThatThrownBy(() -> service.rateEpicSession(
                        PATIENT_UUID,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-other-patient",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);

        // OT-excluded appointment rejected without writing rating
        assertThatThrownBy(() -> service.rateEpicSession(
                        PATIENT_UUID,
                        "pat-1",
                        FhirCallContext.epic("tok"),
                        "pt-ot-1",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40),
                        ACTOR))
                .isInstanceOf(PhysicalTherapySessionNotFoundException.class);
        verify(epicRatingRepo, never()).saveAndFlush(any());

        // Valid matched fulfilled PT appointment upserts and audits
        PhysicalTherapyRatingUpdateResult result = service.rateEpicSession(
                PATIENT_UUID,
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
        verify(epicRatingRepo).saveAndFlush(any(PhysicalTherapyEpicSessionRatingEntity.class));
        verify(auditService)
                .recordInCurrentTransaction(
                        eq(AuditEventType.PHYSICAL_THERAPY_RELIEF_RATED),
                        any(),
                        eq(ACTOR.subject()),
                        any(),
                        any(),
                        eq(PATIENT_UUID),
                        any(),
                        any());
    }

    @Test
    void rechecksLocationExclusionAndHandles401IllegalStateAndNon401Failures() {
        PhysicalTherapyManualSessionRepository manualRepo = mock(PhysicalTherapyManualSessionRepository.class);
        PhysicalTherapyEpicSessionRatingRepository epicRatingRepo =
                mock(PhysicalTherapyEpicSessionRatingRepository.class);
        AuditService auditService = mock(AuditService.class);
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of());
        when(epicRatingRepo.findByPatientId(any())).thenReturn(List.of());

        // Location.name exposes Occupational Therapy -> excluded
        StubGateway lateExclusionGw = new StubGateway();
        lateExclusionGw.appointments = List.of(
                ptAppt("pt-disguised-ot", "booked", FIXED_NOW.plus(Duration.ofDays(4)), "loc-ot", "Building A"));
        lateExclusionGw.locations.put(
                "loc-ot",
                new FhirLocationDetails(
                        "loc-ot", "Moss-Magee Occupational Therapy", "1513 Race St", "1513 Race St", null, false));
        PhysicalTherapySummary summary = createService(
                        lateExclusionGw, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                .loadSummary(PATIENT_UUID, "pat-1", FhirCallContext.epic("tok"));
        assertThat(summary.status()).isEqualTo(PhysicalTherapyStatus.NO_RECORDS);
        assertThat(summary.upcomingCount()).isEqualTo(0);

        // Fail-fast 401 cancellation during practitioner enrichment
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
        assertThatThrownBy(() -> createService(
                                stage2AuthFail,
                                FIXED_CLOCK,
                                Duration.ofSeconds(5),
                                manualRepo,
                                epicRatingRepo,
                                auditService)
                        .loadSessions(PATIENT_UUID, "pat-1", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        if (slowStarted.getCount() == 0) {
            assertThat(slowInterrupted.get()).isTrue();
        }

        // IllegalStateException propagates (demo disabled)
        StubGateway demoDisabled = new StubGateway();
        demoDisabled.appointmentsFailure = new IllegalStateException("spine.demo.enabled=false");
        assertThatThrownBy(() -> createService(
                                demoDisabled,
                                FIXED_CLOCK,
                                Duration.ofSeconds(2),
                                manualRepo,
                                epicRatingRepo,
                                auditService)
                        .loadSummary(PATIENT_UUID, "mock-elena-vance", FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class);

        // Non-401 error and timeout wrap into FhirDataUnavailableException (even if manual rows exist)
        StubGateway down = new StubGateway();
        down.appointmentsFailure = new RuntimeException("503");
        when(manualRepo.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(any(), any()))
                .thenReturn(List.of(new PhysicalTherapyManualSessionEntity(
                        PATIENT_UUID,
                        TODAY,
                        PhysicalTherapyModality.UNSURE,
                        "Manual Clinic",
                        null,
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0))));
        assertThatThrownBy(() -> createService(
                                down, FIXED_CLOCK, Duration.ofSeconds(2), manualRepo, epicRatingRepo, auditService)
                        .loadSessions(PATIENT_UUID, "pat-1", FhirCallContext.epic("tok")))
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
        assertThatThrownBy(() -> createService(
                                slow, FIXED_CLOCK, Duration.ofMillis(120), manualRepo, epicRatingRepo, auditService)
                        .loadCompletedPage(PATIENT_UUID, "pat-1", FhirCallContext.epic("tok"), 1))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private static PhysicalTherapyService createService(
            FhirOutpatientGateway gateway,
            Clock clock,
            Duration socketTimeout,
            PhysicalTherapyManualSessionRepository manualRepo,
            PhysicalTherapyEpicSessionRatingRepository epicRatingRepo,
            AuditService auditService) {
        PhysicalTherapyProperties ptProps = PhysicalTherapyProperties.defaults();
        FhirAppointmentLoader loader = new FhirAppointmentLoader(
                gateway,
                new FhirCallScope(
                        new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout)));
        return new PhysicalTherapyService(
                loader,
                new PhysicalTherapyVisitClassifier(ptProps),
                ptProps,
                OutpatientProperties.defaults(),
                clock,
                manualRepo,
                epicRatingRepo,
                auditService);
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
