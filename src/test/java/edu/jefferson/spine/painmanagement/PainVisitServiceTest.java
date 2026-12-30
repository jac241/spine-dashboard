package edu.jefferson.spine.painmanagement;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static edu.jefferson.spine.support.FhirWireMockStubs.EPIC_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.appointment;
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
import static org.assertj.core.groups.Tuple.tuple;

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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spring integration tests for {@link PainVisitService} against the shared cached context,
 * Testcontainers PostgreSQL, and WireMock FHIR R4 server, verifying upcoming-only FHIR filtering,
 * date-derived manual outside visit classification, timeless-first upcoming merging, newest-first
 * past outside visits, deduplicated clinic suggestions, uniform {@code VISIT_SCHEDULED} referral
 * hiding, transactional CRUD with {@code PESSIMISTIC_WRITE} locking and atomic non-PHI auditing,
 * post-commit FHIR outage preservation, and fail-closed read outage handling.
 */
class PainVisitServiceTest extends AbstractWebIntegrationTest {

    private static final Instant FIXED_NOW = Instant.parse("2027-01-06T15:00:00Z"); // Jan 6, 10:00 AM EST
    private static final LocalDate CLINIC_TODAY = LocalDate.of(2027, 1, 6);
    private static final AuditActor ACTOR =
            new AuditActor("urn:spine:demo", "actor-sub-1", "Patient/pat-1", "ROLE_PATIENT", "127.0.0.1");

    @Autowired
    private PainVisitService painVisitService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PainManagementManualVisitRepository manualVisitRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Test
    void visitScheduledSingleSkipsReferralsFiltersNoiseAndScopesLocations() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-elena");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment painVisit = appointment(
                "pain-1",
                "booked",
                Instant.parse("2027-01-09T18:30:00Z"),
                Instant.parse("2027-01-09T19:00:00Z"),
                "Injection follow-up",
                null,
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        Appointment pastPainVisit = appointment(
                "pain-past",
                "booked",
                Instant.parse("2027-01-06T14:00:00Z"),
                Instant.parse("2027-01-06T14:30:00Z"),
                "Earlier visit",
                null,
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        Appointment spineVisit = appointment(
                "spine-1",
                "booked",
                Instant.parse("2027-01-07T15:30:00Z"),
                Instant.parse("2027-01-07T16:00:00Z"),
                "Spine consult",
                null,
                List.of("Spine Consultation"),
                List.of("Orthopedic Spine"),
                "prac-thorne",
                "Dr. Marcus Thorne, MD",
                "loc-spine",
                "Jefferson Spine Clinic",
                false);
        Appointment ptVisit = appointment(
                "pt-1",
                "booked",
                Instant.parse("2027-01-08T15:30:00Z"),
                Instant.parse("2027-01-08T16:15:00Z"),
                "Spine PT",
                null,
                List.of("Physical Therapy"),
                List.of("Physical Therapy"),
                "prac-pt",
                "Alex Rivera, PT, DPT",
                "loc-pt",
                "Moss-Magee Spine PT",
                false);

        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-elena",
                "appointment",
                List.of(painVisit, pastPainVisit, spineVisit, ptVisit));
        stubPractitioner(WIRE_MOCK, EPIC_BASE, practitioner("prac-nair", "Dr. Priya Nair, MD", List.of()));
        stubPractitionerRoles(
                WIRE_MOCK,
                EPIC_BASE,
                "prac-nair",
                List.of(practitionerRole(
                        "role-nair",
                        "prac-nair",
                        List.of("Pain Specialist"),
                        List.of("Pain Management"),
                        List.of(),
                        List.of())));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location(
                        "loc-pain",
                        "Jefferson Pain Center",
                        "909 Walnut St, Suite 200",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-6500",
                        false));

        PainVisitsOverview overview =
                painVisitService.loadVisits(patientUuid, "pat-elena", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.activeReferral()).isNull();
        assertThat(overview.upcomingVisits()).hasSize(1);
        PainVisit visit = overview.upcomingVisits().getFirst();
        assertThat(visit.source()).isEqualTo(PainVisitSource.EPIC);
        assertThat(visit.fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(visit.clinicianName()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(visit.clinicName()).isEqualTo("Jefferson Pain Center");
        assertThat(visit.clinicPhone()).isEqualTo("215-955-6500");

        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                        .withQueryParam("service-category", equalTo("appointment"))
                        .withQueryParam("status", equalTo("booked,arrived,checked-in"))
                        .withQueryParam("date", equalTo("ge2027-01-06")));
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-pain")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-spine")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/Location/loc-pt")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")));
    }

    @Test
    void visitScheduledMultipleSortsChronologicallyAscendingAndSummaryHighlightsEarliest() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-multi");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment laterPmr = appointment(
                "pmr-2",
                "booked",
                Instant.parse("2027-01-20T18:00:00Z"),
                Instant.parse("2027-01-20T18:30:00Z"),
                "Epidural injection follow-up",
                null,
                List.of("PM&R"),
                List.of("Physiatry"),
                "prac-pmr",
                "Dr. Physiatry, MD",
                "loc-pmr",
                "Jefferson PM&R Clinic",
                false);
        Appointment earlierPain = appointment(
                "pain-1",
                "booked",
                Instant.parse("2027-01-12T15:00:00Z"),
                Instant.parse("2027-01-12T15:30:00Z"),
                "Initial pain consult",
                null,
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "Dr. Priya Nair, MD",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-multi", "appointment", List.of(laterPmr, earlierPain));

        PainVisitsSummary summary = painVisitService.loadSummary(patientUuid, "pat-multi", FhirCallContext.epic("tok"));

        assertThat(summary.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(summary.upcomingCount()).isEqualTo(2);
        assertThat(summary.nextVisit()).isNotNull();
        assertThat(summary.nextVisit().fhirAppointmentId()).isEqualTo("pain-1");
        assertThat(summary.hasOutsideVisits()).isFalse();
        assertThat(summary.activeReferral()).isNull();
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")));
    }

    @Test
    void postLocationExclusionTriggersConditionalServiceRequestFallback() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-jordan");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment ambiguousPain = appointment(
                "pain-late-ex",
                "booked",
                Instant.parse("2027-01-10T15:00:00Z"),
                Instant.parse("2027-01-10T15:30:00Z"),
                "Pain evaluation",
                null,
                List.of("Pain Management"),
                List.of(),
                "prac-1",
                "Dr. Clinic",
                "loc-pt",
                "Building A",
                false);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-jordan", "appointment", List.of(ambiguousPain));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location("loc-pt", "Moss-Magee Physical Therapy", "1513 Race St", null, null, null, null, false));
        stubReferrals(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-jordan",
                List.of(
                        referral(
                                "ref-pain-old",
                                "active",
                                Instant.parse("2026-12-10T12:00:00Z"),
                                "Dr. Hannah Lee, MD",
                                List.of("Pain Management"),
                                List.of("Older Pain Consult"),
                                List.of("Jefferson Pain Center"),
                                null),
                        referral(
                                "ref-pain-completed",
                                "completed",
                                Instant.parse("2026-12-30T12:00:00Z"),
                                "Dr. Hannah Lee, MD",
                                List.of("Pain Management"),
                                List.of("Completed Pain Consult"),
                                List.of("Jefferson Pain Center"),
                                null),
                        referral(
                                "ref-spine",
                                "active",
                                Instant.parse("2026-12-29T12:00:00Z"),
                                "Dr. Hannah Lee, MD",
                                List.of("Neurosurgery"),
                                List.of("Spine Consultation"),
                                List.of("Jefferson Spine Clinic"),
                                null),
                        referral(
                                "ref-pain-new",
                                "active",
                                Instant.parse("2026-12-28T14:00:00Z"),
                                "Dr. Hannah Lee, MD",
                                List.of("Pain Management"),
                                List.of("Pain Management Consultation"),
                                List.of("Jefferson Pain Center"),
                                "Lumbar pain")));

        PainVisitsOverview overview =
                painVisitService.loadVisits(patientUuid, "pat-jordan", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.READY_TO_SCHEDULE);
        assertThat(overview.upcomingVisits()).isEmpty();
        assertThat(overview.activeReferral()).isNotNull();
        assertThat(overview.activeReferral().fhirReferralId()).isEqualTo("ref-pain-new");
        assertThat(overview.activeReferral().description()).isEqualTo("Pain Management Consultation");
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")));
    }

    @Test
    void returnsNotScheduledWhenNoUpcomingVisitsOrMatchingReferralsExist() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-empty");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-empty", "appointment", List.of());
        stubReferrals(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-empty",
                List.of(referral(
                        "ref-pt",
                        "active",
                        Instant.parse("2026-12-28T14:00:00Z"),
                        "Dr. Lee",
                        List.of("Physical Therapy"),
                        List.of("Moss-Magee Spine PT"),
                        List.of("Moss-Magee Spine PT"),
                        null)));

        PainVisitsOverview overview =
                painVisitService.loadVisits(patientUuid, "pat-empty", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.NOT_SCHEDULED);
        assertThat(overview.upcomingVisits()).isEmpty();
        assertThat(overview.pastManualVisits()).isEmpty();
        assertThat(overview.activeReferral()).isNull();
        WIRE_MOCK.verify(1, getRequestedFor(urlPathEqualTo(EPIC_BASE + "/ServiceRequest")));
    }

    @Test
    void classifiesSameDayTimelessAndTimedManualVisitsMergesUpcomingAndSortsPastNewestFirst() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-merge");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment epicSameDay = appointment(
                "pain-epic-today",
                "booked",
                Instant.parse("2027-01-06T16:30:00Z"), // 11:30 AM EST
                Instant.parse("2027-01-06T17:00:00Z"),
                "Follow-up",
                null,
                List.of("Pain Management"),
                List.of("Pain Management"),
                "prac-nair",
                "",
                "loc-pain",
                "Jefferson Pain Center",
                false);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-merge", "appointment", List.of(epicSameDay));

        manualVisitRepository.saveAllAndFlush(List.of(
                new PainManagementManualVisitEntity(
                        patientUuid, CLINIC_TODAY, null, "Outside Clinic Today", null, "No time set"),
                new PainManagementManualVisitEntity(
                        patientUuid, CLINIC_TODAY, LocalTime.of(10, 0), "Exact Now Clinic", "Dr. Exact, MD", null),
                new PainManagementManualVisitEntity(
                        patientUuid,
                        CLINIC_TODAY,
                        LocalTime.of(9, 59),
                        "Earlier Today Clinic",
                        "Dr. Earlier, MD",
                        null),
                new PainManagementManualVisitEntity(
                        patientUuid, CLINIC_TODAY.minusDays(1), LocalTime.of(14, 0), "Yesterday Clinic", null, null),
                new PainManagementManualVisitEntity(
                        patientUuid, CLINIC_TODAY.minusDays(1), null, "Yesterday Timeless", null, null)));

        PainVisitsOverview overview =
                painVisitService.loadVisits(patientUuid, "pat-merge", FhirCallContext.epic("tok"));

        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.upcomingVisits())
                .extracting(PainVisit::clinicName)
                .containsExactly("Outside Clinic Today", "Exact Now Clinic", "Jefferson Pain Center");
        PainVisit timelessView = overview.upcomingVisits().getFirst();
        assertThat(timelessView.start()).isNull();
        assertThat(timelessView.clinicianName()).isNull();
        assertThat(timelessView.source()).isEqualTo(PainVisitSource.MANUAL);

        assertThat(overview.pastManualVisits())
                .extracting(PainVisit::clinicName)
                .containsExactly("Earlier Today Clinic", "Yesterday Clinic", "Yesterday Timeless");

        PainVisitsSummary summary = painVisitService.loadSummary(patientUuid, "pat-merge", FhirCallContext.epic("tok"));
        assertThat(summary.hasOutsideVisits()).isTrue();
        assertThat(summary.upcomingCount()).isEqualTo(3);
        assertThat(summary.nextVisit()).isNotNull();
        assertThat(summary.nextVisit().clinicName()).isEqualTo("Outside Clinic Today");
    }

    @Test
    void upcomingManualVisitHidesActiveReferralAndPastOnlyVisitSetsHasOutsideVisits() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-ref");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-ref", "appointment", List.of());
        stubReferrals(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-ref",
                List.of(referral(
                        "ref-pain-1",
                        "active",
                        Instant.parse("2026-12-28T14:00:00Z"),
                        "Dr. Lee",
                        List.of("Pain Management"),
                        List.of("Pain Management Consultation"),
                        List.of("Jefferson Pain Center"),
                        null)));

        PainManagementManualVisitEntity futureManual =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientUuid,
                        CLINIC_TODAY.plusDays(5),
                        null,
                        "Rothman Orthopaedics \u2014 Pain Management",
                        "Dr. Morales",
                        null));

        PainVisitsOverview overview = painVisitService.loadVisits(patientUuid, "pat-ref", FhirCallContext.epic("tok"));
        assertThat(overview.status()).isEqualTo(PainVisitStatus.VISIT_SCHEDULED);
        assertThat(overview.activeReferral()).isNull();
        assertThat(overview.clinicSuggestions()).anySatisfy(s -> {
            assertThat(s.clinicName()).isEqualTo("Jefferson Pain Center");
            assertThat(s.source()).isEqualTo(PainClinicSuggestion.Source.EPIC);
        });

        // Replace with a past-only manual visit -> READY_TO_SCHEDULE referral returns while hasOutsideVisits=true
        manualVisitRepository.delete(futureManual);
        manualVisitRepository.flush();
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid, CLINIC_TODAY.minusDays(2), null, "Old Outside Clinic", null, null));

        PainVisitsSummary summary = painVisitService.loadSummary(patientUuid, "pat-ref", FhirCallContext.epic("tok"));
        assertThat(summary.status()).isEqualTo(PainVisitStatus.READY_TO_SCHEDULE);
        assertThat(summary.activeReferral()).isNotNull();
        assertThat(summary.hasOutsideVisits()).isTrue();
    }

    @Test
    void deduplicatesClinicSuggestionsWithEpicPrecedenceDropsFallbackTeamAndUsesVisitTimeTieBreak() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-sugg");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);

        Appointment epicNoPrac = appointment(
                "pain-epic-1",
                "booked",
                Instant.parse("2027-01-12T15:00:00Z"),
                Instant.parse("2027-01-12T15:30:00Z"),
                "Pain consult",
                null,
                List.of("Pain Management"),
                List.of("Pain Management"),
                null,
                null,
                "loc-pain",
                "Jefferson Pain Center \u2014 Center City",
                false);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-sugg", "appointment", List.of(epicNoPrac));
        stubLocation(
                WIRE_MOCK,
                EPIC_BASE,
                location(
                        "loc-pain",
                        "Jefferson Pain Center \u2014 Center City",
                        "833 Chestnut St",
                        "Philadelphia",
                        "PA",
                        "19107",
                        null,
                        false));

        // Afternoon visit persisted first, morning visit persisted second on same date: afternoon wins
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid,
                CLINIC_TODAY.minusDays(10),
                null,
                "  jefferson   pain center \u2014 center city  ",
                "Dr. Real Specialist, MD",
                null));
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid,
                CLINIC_TODAY.minusDays(3),
                LocalTime.of(14, 0),
                "Main Line Spine & Pain",
                "Dr. Afternoon, MD",
                null));
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid,
                CLINIC_TODAY.minusDays(3),
                LocalTime.of(9, 0),
                "Main Line Spine & Pain",
                "Dr. Morning, MD",
                null));
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid,
                CLINIC_TODAY.minusDays(7),
                null,
                "rothman orthopaedics \u2014 pain management",
                "Dr. J. Morales, MD",
                null));

        PainVisitsOverview overview = painVisitService.loadVisits(patientUuid, "pat-sugg", FhirCallContext.epic("tok"));

        assertThat(overview.clinicSuggestions())
                .extracting(PainClinicSuggestion::clinicName, PainClinicSuggestion::source)
                .containsExactly(
                        tuple("Jefferson Pain Center \u2014 Center City", PainClinicSuggestion.Source.EPIC),
                        tuple("Main Line Spine & Pain", PainClinicSuggestion.Source.RECENT),
                        tuple("rothman orthopaedics \u2014 pain management", PainClinicSuggestion.Source.RECENT),
                        tuple("Penn Pain Medicine \u2014 Tuttleman", PainClinicSuggestion.Source.SUGGESTED));

        PainClinicSuggestion epicSuggestion = overview.clinicSuggestions().getFirst();
        assertThat(epicSuggestion.streetAddress()).isEqualTo("833 Chestnut St, Philadelphia, PA 19107");
        assertThat(epicSuggestion.lastSpecialistName()).isEqualTo("Dr. Real Specialist, MD");
        assertThat(epicSuggestion.lastSpecialistName()).isNotEqualTo(PainVisitService.DEFAULT_CLINICIAN_TEAM);

        assertThat(overview.clinicSuggestions().get(1).lastSpecialistName()).isEqualTo("Dr. Afternoon, MD");
    }

    @Test
    void crudValidatesBoundsChecksOwnershipBeforeValidationAuditsAtomicallyAndPreservesCommitOnRefreshOutage() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-crud");
        UUID otherPatientUuid = createPatient("pat-other");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(WIRE_MOCK, EPIC_BASE, "pat-crud", "appointment", List.of());

        // Reject out-of-bounds dates, Unicode whitespace clinicName, and seconds-precision visitTime
        assertThatThrownBy(() -> painVisitService.createManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY.minusDays(731), null, "Clinic", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("visitDate");
        assertThatThrownBy(() -> painVisitService.createManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY.plusDays(366), null, "Clinic", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class);
        assertThatThrownBy(() -> painVisitService.createManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(CLINIC_TODAY, null, "\u2003\u2003", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("clinicName");
        assertThatThrownBy(() -> painVisitService.createManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(
                                CLINIC_TODAY, LocalTime.of(10, 30, 45), "Rothman Pain", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitValidationException.class)
                .extracting(ex -> ((PainManagementVisitValidationException) ex).field())
                .isEqualTo("visitTime");
        assertThat(auditEventRepository.findAll()).isEmpty();

        // Valid create commits PostgreSQL row and non-PHI audit atomically
        PainVisitsOverview created = painVisitService.createManualVisit(
                patientUuid,
                "pat-crud",
                FhirCallContext.epic("tok"),
                new PainManagementManualVisitInput(
                        CLINIC_TODAY.plusDays(365), LocalTime.of(10, 30), "  Rothman Pain  ", "  Dr. M  ", "  Notes  "),
                ACTOR);
        assertThat(created.upcomingVisits()).singleElement().satisfies(v -> {
            assertThat(v.clinicName()).isEqualTo("Rothman Pain");
            assertThat(v.clinicianName()).isEqualTo("Dr. M");
            assertThat(v.visitSummary()).isEqualTo("Notes");
        });
        UUID createdId = manualVisitRepository
                .findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientUuid)
                .getFirst()
                .getId();
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED))
                .singleElement()
                .satisfies((AuditEventEntity ev) -> {
                    assertThat(ev.getPatientId()).isEqualTo(patientUuid);
                    assertThat(ev.getActorSubject()).isEqualTo("actor-sub-1");
                    assertThat(ev.getDetails())
                            .containsEntry("visitId", createdId.toString())
                            .containsEntry("visitTiming", "UPCOMING")
                            .containsEntry("visitSource", "MANUAL")
                            .doesNotContainKeys("clinicName", "specialistName", "notes");
                });

        // Cross-patient update checks ownership under lock BEFORE input validation
        PainManagementManualVisitEntity otherVisit = manualVisitRepository.saveAndFlush(
                new PainManagementManualVisitEntity(otherPatientUuid, CLINIC_TODAY, null, "Other Clinic", null, null));
        assertThatThrownBy(() -> painVisitService.updateManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        otherVisit.getId(),
                        new PainManagementManualVisitInput(CLINIC_TODAY.minusDays(999), null, "", null, null),
                        ACTOR))
                .isInstanceOf(PainManagementVisitNotFoundException.class);
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED))
                .isEmpty();

        // Owned update shifts visit to past boundary (-730d) and commits PAIN_MANAGEMENT_VISIT_UPDATED
        PainVisitsOverview updated = painVisitService.updateManualVisit(
                patientUuid,
                "pat-crud",
                FhirCallContext.epic("tok"),
                createdId,
                new PainManagementManualVisitInput(CLINIC_TODAY.minusDays(730), null, "Old Clinic", null, null),
                ACTOR);
        assertThat(updated.upcomingVisits()).isEmpty();
        assertThat(updated.pastManualVisits()).singleElement().satisfies(v -> {
            assertThat(v.clinicName()).isEqualTo("Old Clinic");
            assertThat(v.clinicianName()).isNull();
        });
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED))
                .singleElement()
                .satisfies(ev -> assertThat(ev.getDetails())
                        .containsEntry("visitId", createdId.toString())
                        .containsEntry("visitTiming", "PAST")
                        .containsEntry("visitSource", "MANUAL"));

        // Owned delete hard-deletes row and commits PAIN_MANAGEMENT_VISIT_DELETED
        PainVisitsOverview afterDelete = painVisitService.deleteManualVisit(
                patientUuid, "pat-crud", FhirCallContext.epic("tok"), createdId, ACTOR);
        assertThat(afterDelete.pastManualVisits()).isEmpty();
        assertThat(manualVisitRepository.findByIdAndPatientId(createdId, patientUuid))
                .isEmpty();
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_DELETED))
                .singleElement()
                .satisfies(ev -> assertThat(ev.getDetails())
                        .containsEntry("visitId", createdId.toString())
                        .containsEntry("visitTiming", "PAST")
                        .containsEntry("visitSource", "MANUAL"));

        // Post-commit FHIR outage preserves local PostgreSQL commit and audit row
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("patient", equalTo("pat-crud"))
                .willReturn(fhirStatus(503)));
        assertThatThrownBy(() -> painVisitService.createManualVisit(
                        patientUuid,
                        "pat-crud",
                        FhirCallContext.epic("tok"),
                        new PainManagementManualVisitInput(
                                CLINIC_TODAY.plusDays(4), null, "Committed Despite Outage", null, null),
                        ACTOR))
                .isInstanceOf(FhirDataUnavailableException.class);
        assertThat(manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientUuid))
                .extracting(PainManagementManualVisitEntity::getClinicName)
                .containsExactly("Committed Despite Outage");
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED))
                .hasSize(2);
    }

    @Test
    void propagates401AndAbortsSlowSiblingSubtask() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-401");
        stubEmptyEnrichmentDefaults(WIRE_MOCK, EPIC_BASE);
        stubAppointments(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-401",
                "appointment",
                List.of(appointment(
                        "pain-1",
                        "booked",
                        Instant.parse("2027-01-09T18:30:00Z"),
                        Instant.parse("2027-01-09T19:00:00Z"),
                        "Pain follow-up",
                        null,
                        List.of("Pain Management"),
                        List.of("Pain Management"),
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center",
                        false)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Practitioner/prac-nair"))
                .willReturn(fhirOk(practitioner("prac-nair", "Dr. Priya Nair, MD", List.of()))
                        .withFixedDelay(5_000)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-nair"))
                .willReturn(fhirStatus(401)));

        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> painVisitService.loadVisits(patientUuid, "pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .isLessThan(2_000);
    }

    @Test
    void wrapsNon401FailureInFhirDataUnavailableExceptionEvenWhenManualVisitsExist() {
        testClock.fixAt(FIXED_NOW);
        UUID patientUuid = createPatient("pat-500");
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientUuid, CLINIC_TODAY.plusDays(3), null, "Outside Clinic", null, null));

        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/Appointment"))
                .withQueryParam("patient", equalTo("pat-500"))
                .willReturn(fhirStatus(500)));

        assertThatThrownBy(() -> painVisitService.loadVisits(patientUuid, "pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private UUID createPatient(String fhirPatientId) {
        return patientRepository
                .saveAndFlush(new PatientEntity(fhirPatientId, null, null, "Test Patient " + fhirPatientId))
                .getId();
    }
}
