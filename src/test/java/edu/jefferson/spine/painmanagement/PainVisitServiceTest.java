package edu.jefferson.spine.painmanagement;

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
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests for {@link PainVisitService} verifying upcoming-only FHIR filtering, date-derived
 * manual outside visit classification, timeless-first upcoming merging, newest-first past outside
 * visits, deduplicated clinic suggestions, uniform {@code VISIT_SCHEDULED} referral hiding,
 * fail-closed outage handling, CRUD validation/ownership rules, and non-PHI auditing.
 */
class PainVisitServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST
    private static final LocalDate CLINIC_TODAY = LocalDate.of(2027, 1, 6);
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final UUID PATIENT_UUID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final PainManagementAuditActor ACTOR =
            new PainManagementAuditActor("urn:spine:demo", "actor-sub-1", "Patient/pat-1", "ROLE_PATIENT", "127.0.0.1");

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
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-elena", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.activeReferral()).isNull();
        assertThat(overview.upcomingVisits()).hasSize(1);
        PainVisit visit = overview.upcomingVisits().getFirst();
        assertThat(visit.source()).isEqualTo(PainVisitSource.EPIC);
        assertThat(visit.fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(visit.clinicianName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(visit.clinicName()).isEqualTo("Jefferson Pain Center");
        assertThat(visit.clinicPhone()).isEqualTo("215-955-6500");

        assertThat(gateway.requestedLocationIds).containsExactly("loc-pain");
        assertThat(gateway.referralCalls.get()).isZero();
        assertThat(gateway.requestedServiceCategories).containsExactly("appointment");
        assertThat(gateway.requestedStatuses).containsExactly(List.of("booked", "arrived", "checked-in"));
        assertThat(gateway.requestedFromDates).containsExactly(CLINIC_TODAY);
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
        PainVisitsSummary summary = service.loadSummary(PATIENT_UUID, "pat-multi", FhirCallContext.epic("tok"));

        assertThat(summary.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.nextVisit()).isNotNull();
        assertThat(summary.nextVisit().fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(summary.hasOutsideVisits()).isFalse();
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
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-jordan", FhirCallContext.epic("tok"));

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
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-empty", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThat(overview.upcomingVisits()).isEmpty();
        assertThat(overview.pastManualVisits()).isEmpty();
        assertThat(overview.activeReferral()).isNull();
        assertThat(gateway.referralCalls.get()).isEqualTo(1);
    }

    @Test
    void classifiesSameDayTimelessAndTimedManualVisitsMergesUpcomingAndSortsPastNewestFirst() {
        StubGateway gateway = new StubGateway();
        // Fixed clock is 2027-01-06 10:00 AM EST
        FhirAppointmentSummary epicSameDay = appointment(
                "pain-epic-today",
                "booked",
                Instant.parse("2027-01-06T16:30:00Z"), // 11:30 AM EST
                Instant.parse("2027-01-06T17:00:00Z"),
                "Follow-up",
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        gateway.appointments = List.of(epicSameDay);

        PainManagementManualVisitEntity todayTimeless = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY, null, "Outside Clinic Today", null, "No time set");
        PainManagementManualVisitEntity todayFutureTimed = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY,
                LocalTime.of(10, 0), // exactly current time -> UPCOMING
                "Exact Now Clinic",
                "Dr. Exact, MD",
                null);
        PainManagementManualVisitEntity todayPastTimed = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY,
                LocalTime.of(9, 59), // strictly earlier -> PAST
                "Earlier Today Clinic",
                "Dr. Earlier, MD",
                null);
        PainManagementManualVisitEntity yesterdayTimed = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(1), LocalTime.of(14, 0), "Yesterday Clinic", null, null);
        PainManagementManualVisitEntity yesterdayTimeless = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(1), null, "Yesterday Timeless", null, null);

        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(
                        List.of(todayTimeless, todayFutureTimed, todayPastTimed, yesterdayTimed, yesterdayTimeless));

        PainVisitService service =
                newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults());
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-merge", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        // Timeless today sorts FIRST, then 10:00 AM manual, then 11:30 AM Epic
        assertThat(overview.upcomingVisits())
                .extracting(PainVisit::clinicName)
                .containsExactly("Outside Clinic Today", "Exact Now Clinic", "Jefferson Pain Center");
        // Timeless manual visit has null start (never fabricated) and null clinician (never fallback team)
        PainVisit timelessView = overview.upcomingVisits().getFirst();
        assertThat(timelessView.start()).isNull();
        assertThat(timelessView.clinicianName()).isNull();
        assertThat(timelessView.source()).isEqualTo(PainVisitSource.MANUAL);

        // Past ordered newest-first: today 09:59, yesterday 14:00, yesterday timeless (NULLS LAST)
        assertThat(overview.pastManualVisits())
                .extracting(PainVisit::clinicName)
                .containsExactly("Earlier Today Clinic", "Yesterday Clinic", "Yesterday Timeless");

        PainVisitsSummary summary = service.loadSummary(PATIENT_UUID, "pat-merge", FhirCallContext.epic("tok"));
        assertThat(summary.hasOutsideVisits()).isTrue();
        assertThat(summary.upcomingCount()).isEqualTo(3);
        assertThat(summary.nextVisit()).isNotNull();
        assertThat(summary.nextVisit().clinicName()).isEqualTo("Outside Clinic Today");
    }

    @Test
    void upcomingManualVisitHidesActiveReferralAndPastOnlyVisitSetsHasOutsideVisits() {
        StubGateway gateway = new StubGateway();
        gateway.appointments = List.of();
        gateway.referrals = List.of(new FhirReferralSummary(
                "ref-pain-1",
                "active",
                Instant.parse("2026-12-28T14:00:00Z"),
                "Dr. Lee",
                List.of("Pain Management"),
                List.of("Pain Management Consultation"),
                List.of("Jefferson Pain Center"),
                null));

        PainManagementManualVisitEntity futureManual = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.plusDays(5),
                null,
                "Rothman Orthopaedics — Pain Management",
                "Dr. Morales",
                null);
        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of(futureManual));

        PainVisitService service =
                newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults());
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-ref", FhirCallContext.epic("tok"));
        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.activeReferral()).isNull();
        // Raw referral clinic still appears as Epic suggestion even though referral card is hidden.
        assertThat(overview.clinicSuggestions()).anySatisfy(s -> {
            assertThat(s.clinicName()).isEqualTo("Jefferson Pain Center");
            assertThat(s.source()).isEqualTo(PainClinicSuggestion.Source.EPIC);
        });

        // Past-only manual visit keeps READY_TO_SCHEDULE referral visible while flagging hasOutsideVisits=true
        PainManagementManualVisitEntity pastManual = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(2), null, "Old Outside Clinic", null, null);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of(pastManual));
        PainVisitsSummary summary = service.loadSummary(PATIENT_UUID, "pat-ref", FhirCallContext.epic("tok"));
        assertThat(summary.status()).isEqualTo(PainVisitStatus.READY_TO_SCHEDULE);
        assertThat(summary.activeReferral()).isNotNull();
        assertThat(summary.hasOutsideVisits()).isTrue();
    }

    @Test
    void deduplicatesClinicSuggestionsWithEpicPrecedenceAndDropsFallbackTeamLabel() {
        StubGateway gateway = new StubGateway();
        // Appointment has blank practitioner so Epic falls back to DEFAULT_CLINICIAN_TEAM
        FhirAppointmentSummary epicNoPrac = appointment(
                "pain-epic-1",
                "booked",
                Instant.parse("2027-01-12T15:00:00Z"),
                Instant.parse("2027-01-12T15:30:00Z"),
                "Pain consult",
                List.of("Pain Management"),
                List.of("Pain Management"),
                null,
                null,
                "loc-pain",
                "Jefferson Pain Center — Center City",
                false);
        gateway.appointments = List.of(epicNoPrac);
        gateway.locations.put(
                "loc-pain",
                new FhirLocationDetails(
                        "loc-pain",
                        "Jefferson Pain Center — Center City",
                        "833 Chestnut St",
                        "833 Chestnut St, Philadelphia, PA 19107",
                        null,
                        false));

        PainManagementManualVisitEntity matchingEpic = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(10),
                null,
                "  jefferson   pain center — center city  ",
                "Dr. Real Specialist, MD",
                null);
        PainManagementManualVisitEntity recentOnly = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(3), null, "Main Line Spine & Pain", "Dr. Local, MD", null);
        PainManagementManualVisitEntity recentMatchingSuggested = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(7),
                null,
                "rothman orthopaedics — pain management",
                "Dr. J. Morales, MD",
                null);

        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of(recentOnly, recentMatchingSuggested, matchingEpic));

        PainVisitService service =
                newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults());
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-sugg", FhirCallContext.epic("tok"));

        assertThat(overview.clinicSuggestions())
                .extracting(PainClinicSuggestion::clinicName, PainClinicSuggestion::source)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "Jefferson Pain Center — Center City", PainClinicSuggestion.Source.EPIC),
                        org.assertj.core.groups.Tuple.tuple(
                                "Main Line Spine & Pain", PainClinicSuggestion.Source.RECENT),
                        org.assertj.core.groups.Tuple.tuple(
                                "rothman orthopaedics — pain management", PainClinicSuggestion.Source.RECENT),
                        org.assertj.core.groups.Tuple.tuple(
                                "Penn Pain Medicine — Tuttleman", PainClinicSuggestion.Source.SUGGESTED));

        PainClinicSuggestion epicSuggestion = overview.clinicSuggestions().getFirst();
        assertThat(epicSuggestion.streetAddress()).isEqualTo("833 Chestnut St, Philadelphia, PA 19107");
        // Falls back to Recent's real specialist instead of "Jefferson Pain Management Team"
        assertThat(epicSuggestion.lastSpecialistName()).isEqualTo("Dr. Real Specialist, MD");
        assertThat(epicSuggestion.lastSpecialistName()).isNotEqualTo(PainVisitService.DEFAULT_CLINICIAN_TEAM);

        // Empty suggested-clinics config disables static defaults
        PainManagementProperties emptySuggestedProps = new PainManagementProperties(
                "1-800-JEFF-NOW",
                "18005333669",
                PainManagementProperties.Classification.defaults(),
                PainManagementProperties.Procedures.defaults(),
                PainManagementProperties.Medications.defaults(),
                List.of());
        PainVisitService noDefaultsService = newService(gateway, repo, mock(AuditService.class), emptySuggestedProps);
        assertThat(noDefaultsService
                        .loadVisits(PATIENT_UUID, "pat-sugg", FhirCallContext.epic("tok"))
                        .clinicSuggestions())
                .noneMatch(s -> s.source() == PainClinicSuggestion.Source.SUGGESTED);
    }

    @Test
    void crudValidatesBoundsChecksOwnershipBeforeValidationAndAuditsWithoutPhi() {
        StubGateway gateway = new StubGateway();
        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        AuditService auditService = mock(AuditService.class);
        when(repo.saveAndFlush(any(PainManagementManualVisitEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of());

        PainVisitService service = newService(gateway, repo, auditService, PainManagementProperties.defaults());

        // Reject out-of-bounds dates
        assertThatThrownBy(() -> service.createManualVisit(
                        PATIENT_UUID,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY.minusDays(731), null, "Clinic", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("visitDate");
        assertThatThrownBy(() -> service.createManualVisit(
                        PATIENT_UUID,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY.plusDays(366), null, "Clinic", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class);

        // Accept boundary dates (-730d and +365d) and audit non-PHI fields only
        service.createManualVisit(
                PATIENT_UUID,
                "pat-crud",
                FhirCallContext.epic("tok"),
                new PainManagementManualVisitInput(
                        CLINIC_TODAY.plusDays(365), LocalTime.of(10, 30), "  Rothman Pain  ", "  Dr. M  ", "  Notes  "),
                ACTOR);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService)
                .recordInCurrentTransaction(
                        eq(AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED),
                        eq("urn:spine:demo"),
                        eq("actor-sub-1"),
                        eq("Patient/pat-1"),
                        eq("ROLE_PATIENT"),
                        eq(PATIENT_UUID),
                        eq("127.0.0.1"),
                        detailsCaptor.capture());
        assertThat(detailsCaptor.getValue())
                .containsEntry("visitTiming", "UPCOMING")
                .containsEntry("visitSource", "MANUAL")
                .containsKey("visitId")
                .doesNotContainKeys("clinicName", "specialistName", "notes");

        // Reject Unicode whitespace-only clinicName and seconds-precision visitTime
        assertThatThrownBy(() -> service.createManualVisit(
                        PATIENT_UUID,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY, null, "\u2003\u2003", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("clinicName");
        assertThatThrownBy(() -> service.createManualVisit(
                        PATIENT_UUID,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(
                                CLINIC_TODAY, LocalTime.of(10, 30, 45), "Rothman Pain", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("visitTime");

        // Update checks ownership via locked lookup before validation
        UUID foreignId = UUID.randomUUID();
        when(repo.findLockedByIdAndPatientId(foreignId, PATIENT_UUID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateManualVisit(
                        PATIENT_UUID,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        foreignId,
                        new PainManagementManualVisitInput(CLINIC_TODAY.minusDays(999), null, "", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitNotFoundException.class);
        verify(repo, never()).delete(any());

        // Delete locks row and records PAST timing for past entity
        PainManagementManualVisitEntity pastEntity = new PainManagementManualVisitEntity(
                PATIENT_UUID, CLINIC_TODAY.minusDays(730), null, "Old Clinic", null, null);
        when(repo.findLockedByIdAndPatientId(pastEntity.getId(), PATIENT_UUID)).thenReturn(Optional.of(pastEntity));
        service.deleteManualVisit(PATIENT_UUID, "pat-crud", FhirCallContext.epic("tok"), pastEntity.getId(), ACTOR);
        verify(repo).delete(pastEntity);
        verify(auditService)
                .recordInCurrentTransaction(
                        eq(AuditEventType.PAIN_MANAGEMENT_VISIT_DELETED),
                        any(),
                        any(),
                        any(),
                        any(),
                        eq(PATIENT_UUID),
                        any(),
                        eq(Map.of(
                                "visitId", pastEntity.getId().toString(),
                                "visitTiming", "PAST",
                                "visitSource", "MANUAL")));
    }

    @Test
    void sameDateSpecialistSuggestionUsesVisitTimeBeforeCreationOrderAndSupportsFourArgConstructor() {
        StubGateway gateway = new StubGateway();
        // Afternoon visit logged first, morning visit logged second on same date:
        // afternoon specialist MUST win even though morning visit was created later.
        PainManagementManualVisitEntity afternoonVisit = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(1),
                LocalTime.of(14, 0),
                "Same Day Clinic",
                "Dr. Afternoon, MD",
                null);
        PainManagementManualVisitEntity morningVisit = new PainManagementManualVisitEntity(
                PATIENT_UUID,
                CLINIC_TODAY.minusDays(1),
                LocalTime.of(9, 0),
                "Same Day Clinic",
                "Dr. Morning, MD",
                null);

        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of(morningVisit, afternoonVisit));

        PainVisitService service =
                newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults());
        PainVisitsOverview overview = service.loadVisits(PATIENT_UUID, "pat-same-day", FhirCallContext.epic("tok"));
        assertThat(overview.clinicSuggestions())
                .filteredOn(s -> "Same Day Clinic".equals(s.clinicName()))
                .singleElement()
                .satisfies(s -> assertThat(s.lastSpecialistName()).isEqualTo("Dr. Afternoon, MD"));

        // Four-arg compatibility constructor works for read-only loadVisits and rejects CRUD
        FhirProperties fhirProps = new FhirProperties(
                "https://example.invalid/FHIR/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(5));
        FhirAppointmentLoader loader = new FhirAppointmentLoader(gateway, new FhirCallScope(fhirProps));
        PainVisitService readOnlyService = new PainVisitService(
                loader,
                new PainManagementVisitClassifier(PainManagementProperties.defaults()),
                OutpatientProperties.defaults(),
                FIXED_CLOCK);
        PainVisitsOverview readOnlyOverview =
                readOnlyService.loadVisits(PATIENT_UUID, "pat-readonly", FhirCallContext.epic("tok"));
        assertThat(readOnlyOverview.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThatThrownBy(() -> readOnlyService.loadManualVisitForEdit(PATIENT_UUID, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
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

        assertThatThrownBy(() -> service.loadVisits(PATIENT_UUID, "pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(siblingInterrupted.get()).isTrue();
    }

    @Test
    void wrapsNon401FailureInFhirDataUnavailableExceptionEvenWhenManualVisitsExist() {
        StubGateway gateway = new StubGateway();
        gateway.onFetchAppointments = () -> {
            throw new RuntimeException("Upstream 500");
        };
        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(PATIENT_UUID))
                .thenReturn(List.of(new PainManagementManualVisitEntity(
                        PATIENT_UUID, CLINIC_TODAY.plusDays(3), null, "Outside Clinic", null, null)));

        PainVisitService service =
                newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults());

        assertThatThrownBy(() -> service.loadVisits(PATIENT_UUID, "pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
        verify(repo, never()).findByPatientIdOrderByVisitDateDescCreatedAtDesc(any());
    }

    private static PainVisitService newService(StubGateway gateway, Duration socketTimeout) {
        PainManagementManualVisitRepository repo = mock(PainManagementManualVisitRepository.class);
        when(repo.findByPatientIdOrderByVisitDateDescCreatedAtDesc(any())).thenReturn(List.of());
        return newService(gateway, repo, mock(AuditService.class), PainManagementProperties.defaults(), socketTimeout);
    }

    private static PainVisitService newService(
            StubGateway gateway,
            PainManagementManualVisitRepository repo,
            AuditService auditService,
            PainManagementProperties painProps) {
        return newService(gateway, repo, auditService, painProps, Duration.ofSeconds(5));
    }

    private static PainVisitService newService(
            StubGateway gateway,
            PainManagementManualVisitRepository repo,
            AuditService auditService,
            PainManagementProperties painProps,
            Duration socketTimeout) {
        FhirProperties fhirProps =
                new FhirProperties("https://example.invalid/FHIR/R4", null, Duration.ofSeconds(2), socketTimeout);
        FhirAppointmentLoader loader = new FhirAppointmentLoader(gateway, new FhirCallScope(fhirProps));
        PainManagementVisitClassifier classifier = new PainManagementVisitClassifier(painProps);
        return new PainVisitService(
                loader, classifier, OutpatientProperties.defaults(), painProps, repo, auditService, FIXED_CLOCK);
    }

    private static FhirAppointmentSummary appointment(
            String id,
            String status,
            Instant start,
            Instant end,
            String description,
            List<String> serviceTypes,
            List<String> specialties,
            @Nullable String practitionerId,
            @Nullable String practitionerDisplay,
            @Nullable String locationId,
            @Nullable String locationDisplay,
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
