package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.audit.AuditService;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirResolvedActiveReferral;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.FhirUpcomingVisitResolution;
import io.micrometer.observation.annotation.Observed;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates Pain Management and PM&amp;R FHIR R4 upcoming-visit and conditional active-referral
 * reads merged with locally persisted manual outside visits.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through {@link FhirAppointmentLoader}
 * reusing {@code FhirOutpatientGateway} routed by {@link FhirCallContext} (live Epic FHIR R4 for
 * {@link FhirDataSource#EPIC}, or the seeded loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}). Queries {@code Appointment}
 * ({@code service-category=appointment}, {@code status=booked,arrived,checked-in},
 * {@code date=ge{today}}), deduplicated {@code Practitioner}, {@code PractitionerRole}, and
 * {@code Location}, plus conditional {@code ServiceRequest?patient={id}&status=active} when zero
 * matched Epic upcoming Pain Management visits remain. Reads and writes patient-entered outside
 * visits exclusively in local PostgreSQL table {@code pain_management_manual_visits}, records
 * non-PHI events atomically in {@code audit_events} within the same short local write transaction,
 * and derives static clinic autocomplete fallbacks from
 * {@code spine.outpatient.pain.suggested-clinics}. Never writes back to Epic FHIR R4, never holds a
 * database transaction across outbound FHIR calls, and fails closed on upstream FHIR outages.
 */
@Service
public class PainVisitService {

    private static final Logger log = LoggerFactory.getLogger(PainVisitService.class);
    static final String DEFAULT_CLINICIAN_TEAM = "Jefferson Pain Management Team";

    private final FhirAppointmentLoader appointmentLoader;
    private final PainManagementVisitClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final PainManagementProperties painManagementProperties;
    private final @Nullable PainManagementManualVisitRepository manualVisitRepository;
    private final @Nullable AuditService auditService;
    private final @Nullable TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Primary Spring DI constructor wiring FHIR reads, local manual visit persistence, atomic
     * mutation auditing, and short-transaction execution.
     */
    @Autowired
    public PainVisitService(
            FhirAppointmentLoader appointmentLoader,
            PainManagementVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            PainManagementProperties painManagementProperties,
            PainManagementManualVisitRepository manualVisitRepository,
            AuditService auditService,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.painManagementProperties = painManagementProperties;
        this.manualVisitRepository = manualVisitRepository;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /**
     * Convenience constructor for unit tests without a Spring {@link TransactionTemplate}.
     *
     * <p><strong>Preconditions:</strong> Intended for non-transactional unit tests with mocked
     * repositories; production code must use the {@link Autowired} constructor.
     */
    public PainVisitService(
            FhirAppointmentLoader appointmentLoader,
            PainManagementVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            PainManagementProperties painManagementProperties,
            PainManagementManualVisitRepository manualVisitRepository,
            AuditService auditService,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.painManagementProperties = painManagementProperties;
        this.manualVisitRepository = manualVisitRepository;
        this.auditService = auditService;
        this.transactionTemplate = null;
        this.clock = clock;
    }

    /**
     * Compatibility constructor for read-only FHIR callers and tests that do not configure local
     * manual outside visit persistence.
     *
     * <p><strong>Preconditions:</strong> Read operations treat local manual visits as empty and use
     * {@link PainManagementProperties#defaults()} for suggested clinics. Manual CRUD methods throw
     * {@link IllegalStateException} on instances constructed without persistence collaborators.
     *
     * @param appointmentLoader shared concurrent FHIR R4 appointment batch loader
     * @param classifier configurable Pain Management visit and referral classifier
     * @param outpatientProperties outpatient timezone configuration
     * @param clock injectable UTC clock
     */
    public PainVisitService(
            FhirAppointmentLoader appointmentLoader,
            PainManagementVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.painManagementProperties = PainManagementProperties.defaults();
        this.manualVisitRepository = null;
        this.auditService = null;
        this.transactionTemplate = null;
        this.clock = clock;
    }

    /**
     * Returns today's calendar date in the configured clinic timezone.
     *
     * @return clinic-local today date
     */
    public LocalDate today() {
        return currentEvaluationWindow().clinicToday();
    }

    /**
     * Returns the inclusive lower-bound date for manual outside pain visit logging
     * ({@code today - 730 days} in the configured clinic timezone).
     *
     * @return clinic-local minimum visit date
     */
    public LocalDate minVisitDate() {
        return currentEvaluationWindow().minVisitDate();
    }

    /**
     * Returns the inclusive upper-bound date for manual outside pain visit logging
     * ({@code today + 365 days} in the configured clinic timezone).
     *
     * @return clinic-local maximum visit date
     */
    public LocalDate maxVisitDate() {
        return currentEvaluationWindow().maxVisitDate();
    }

    /**
     * Loads and merges the patient's upcoming Epic and date-derived manual Pain Management visits,
     * past outside visits, conditional active referral, and deduplicated clinic suggestions.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must come from server-side authenticated session state (never from
     * client-supplied request parameters). Upstream FHIR is read first so outages fail closed even
     * when local manual visits exist.
     *
     * @param patientUuid server-resolved local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PainVisitsOverview}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401} (cancelling
     *     in-flight sibling subtasks immediately)
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    @Observed(name = "spine.pain-management.load-visits")
    public PainVisitsOverview loadVisits(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {
        EvaluationWindow window = currentEvaluationWindow();

        // Fail closed on Epic FHIR outages before returning local manual outside visits.
        FhirUpcomingVisitResolution resolution = appointmentLoader.loadUpcomingVisitsAndReferral(
                fhirPatientId,
                callContext,
                window.clinicToday(),
                window.evaluatedAt(),
                classifier.delegate(),
                DEFAULT_CLINICIAN_TEAM);

        List<PainManagementManualVisitEntity> manualVisits = manualVisitRepository != null
                ? manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientUuid)
                : List.of();

        List<PainManagementManualVisitEntity> upcomingManual = new ArrayList<>();
        List<PainManagementManualVisitEntity> pastManual = new ArrayList<>();
        for (PainManagementManualVisitEntity entity : manualVisits) {
            PainVisitTiming timing = PainVisitAggregator.classifyTiming(
                    entity.getVisitDate(), entity.getVisitTime(), window.clinicToday(), window.clinicTime());
            if (timing == PainVisitTiming.UPCOMING) {
                upcomingManual.add(entity);
            } else {
                pastManual.add(entity);
            }
        }

        List<PainVisit> mergedUpcoming = PainVisitAggregator.mergeUpcomingVisits(
                resolution.upcomingVisits(), upcomingManual, window.clinicZone());
        List<PainVisit> sortedPastManual = PainVisitAggregator.sortPastManualVisits(pastManual, window.clinicZone());

        List<PainClinicSuggestion> clinicSuggestions = PainVisitAggregator.buildClinicSuggestions(
                resolution.upcomingVisits(),
                resolution.activeReferral(),
                manualVisits,
                painManagementProperties.suggestedClinics(),
                DEFAULT_CLINICIAN_TEAM,
                window.clinicZone());

        PainReferral referral = resolution.activeReferral() != null && mergedUpcoming.isEmpty()
                ? toPainReferral(resolution.activeReferral())
                : null;
        PainVisitStatus status = deriveStatus(mergedUpcoming, referral);

        log.debug(
                "Pain Management visits pipeline completed: dataSource={}, upcoming={}, pastManual={}, referral={}, suggestions={}",
                callContext.dataSource(),
                mergedUpcoming.size(),
                sortedPastManual.size(),
                referral != null,
                clinicSuggestions.size());

        return new PainVisitsOverview(
                status,
                mergedUpcoming,
                sortedPastManual,
                referral,
                clinicSuggestions,
                window.minVisitDate(),
                window.maxVisitDate(),
                window.clinicToday());
    }

    /**
     * Loads the patient's compact Pain Management visit summary for the patient home card.
     *
     * <p>Invokes {@link #loadVisits(UUID, String, FhirCallContext)} directly on {@code this}
     * (bypassing the Spring AOP proxy), so calling {@code loadSummary} emits a single
     * {@code spine.pain-management.load-summary} observation rather than a duplicate nested
     * {@code spine.pain-management.load-visits} span.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must come from server-side authenticated session state (never from
     * client-supplied request parameters).
     *
     * @param patientUuid server-resolved local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PainVisitsSummary} containing zero placeholder procedure or
     *     medication counts
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    @Observed(name = "spine.pain-management.load-summary")
    public PainVisitsSummary loadSummary(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {
        PainVisitsOverview overview = loadVisits(patientUuid, fhirPatientId, callContext);
        PainVisit nextVisit = overview.upcomingVisits().isEmpty()
                ? null
                : overview.upcomingVisits().getFirst();
        boolean hasOutsideVisits = !overview.pastManualVisits().isEmpty()
                || overview.upcomingVisits().stream().anyMatch(v -> v.source() == PainVisitSource.MANUAL);
        return new PainVisitsSummary(
                overview.status(),
                overview.upcomingVisits().size(),
                nextVisit,
                overview.activeReferral(),
                hasOutsideVisits);
    }

    /**
     * Loads a single owned manual outside Pain Management visit for inline editing.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid} must come from server-side session
     * state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param visitId manual visit UUID
     * @return owned {@link PainManagementManualVisitEntity}
     * @throws IllegalStateException if this service instance was constructed without local manual
     *     visit persistence
     * @throws PainManagementVisitNotFoundException if absent or owned by a different patient
     */
    public PainManagementManualVisitEntity loadManualVisitForEdit(UUID patientUuid, UUID visitId) {
        return requireManualVisitRepository()
                .findByIdAndPatientId(visitId, patientUuid)
                .orElseThrow(() -> new PainManagementVisitNotFoundException("Manual Pain Management visit not found"));
    }

    /**
     * Persists a new manual outside Pain Management visit and its non-PHI
     * {@code PAIN_MANAGEMENT_VISIT_LOGGED} audit event atomically inside a short local PostgreSQL
     * transaction, then refreshes and returns {@link PainVisitsOverview} outside that transaction.
     *
     * <p><strong>Commit Semantics:</strong> The PostgreSQL insert and audit record commit before
     * invoking {@link #loadVisits(UUID, String, FhirCallContext)}. If the subsequent FHIR refresh
     * fails, the local visit has already been persisted and audited. Invokes {@code loadVisits}
     * directly on {@code this} (bypassing the Spring AOP proxy), emitting a single
     * {@code spine.pain-management.create-manual-visit} observation.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param input validated manual visit input
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainVisitsOverview}
     * @throws IllegalStateException if this service lacks manual visit persistence, or if
     *     {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementVisitValidationException if {@code input} fails date-window, time
     *     precision, or length validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.create-manual-visit")
    public PainVisitsOverview createManualVisit(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            PainManagementManualVisitInput input,
            PainManagementAuditActor actor) {
        PainManagementManualVisitRepository repo = requireManualVisitRepository();
        EvaluationWindow window = currentEvaluationWindow();
        PainManagementManualVisitInput normalized = validateAndNormalizeInput(input, window);

        executeInWriteTransaction(() -> {
            PainManagementManualVisitEntity saved = repo.saveAndFlush(new PainManagementManualVisitEntity(
                    patientUuid,
                    normalized.visitDate(),
                    normalized.visitTime(),
                    normalized.clinicName(),
                    normalized.specialistName(),
                    normalized.notes()));

            PainVisitTiming timing = PainVisitAggregator.classifyTiming(
                    saved.getVisitDate(), saved.getVisitTime(), window.clinicToday(), window.clinicTime());
            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED, patientUuid, actor, saved.getId(), timing);
        });

        return loadVisits(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Pessimistically locks and updates an owned manual outside Pain Management visit along with
     * its non-PHI {@code PAIN_MANAGEMENT_VISIT_UPDATED} audit event atomically inside a short local
     * PostgreSQL transaction (preventing concurrent deletes from being resurrected via detached
     * entity merges), then refreshes {@link PainVisitsOverview} outside that transaction.
     *
     * <p><strong>Commit Semantics:</strong> Ownership is verified under a row lock before input
     * validation so cross-patient or missing IDs always throw
     * {@link PainManagementVisitNotFoundException} rather than leaking validation errors. The local
     * update and audit commit before invoking {@link #loadVisits(UUID, String, FhirCallContext)};
     * any subsequent FHIR refresh failure occurs after the local change is committed.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param visitId manual visit UUID
     * @param input replacement fields
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainVisitsOverview}
     * @throws IllegalStateException if this service lacks manual visit persistence, or if
     *     {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementVisitNotFoundException if absent, concurrently deleted, or owned by a
     *     different patient
     * @throws PainManagementVisitValidationException if {@code input} fails date-window, time
     *     precision, or length validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.update-manual-visit")
    public PainVisitsOverview updateManualVisit(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID visitId,
            PainManagementManualVisitInput input,
            PainManagementAuditActor actor) {
        PainManagementManualVisitRepository repo = requireManualVisitRepository();
        EvaluationWindow window = currentEvaluationWindow();

        executeInWriteTransaction(() -> {
            PainManagementManualVisitEntity entity = repo.findLockedByIdAndPatientId(visitId, patientUuid)
                    .orElseThrow(
                            () -> new PainManagementVisitNotFoundException("Manual Pain Management visit not found"));
            PainManagementManualVisitInput normalized = validateAndNormalizeInput(input, window);
            entity.update(normalized);
            PainManagementManualVisitEntity saved = repo.saveAndFlush(entity);

            PainVisitTiming timing = PainVisitAggregator.classifyTiming(
                    saved.getVisitDate(), saved.getVisitTime(), window.clinicToday(), window.clinicTime());
            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED, patientUuid, actor, saved.getId(), timing);
        });

        return loadVisits(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Pessimistically locks and hard-deletes an owned manual outside Pain Management visit along
     * with its non-PHI {@code PAIN_MANAGEMENT_VISIT_DELETED} audit event atomically inside a short
     * local PostgreSQL transaction, then refreshes {@link PainVisitsOverview} outside that
     * transaction.
     *
     * <p><strong>Commit Semantics:</strong> The local deletion and audit commit before invoking
     * {@link #loadVisits(UUID, String, FhirCallContext)}; any subsequent FHIR refresh failure
     * occurs after the row has been deleted and audited. Concurrent duplicate deletes serialize on
     * the row lock so the second caller receives {@link PainManagementVisitNotFoundException}
     * without emitting a duplicate audit event.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param visitId manual visit UUID
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainVisitsOverview}
     * @throws IllegalStateException if this service lacks manual visit persistence, or if
     *     {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementVisitNotFoundException if absent, concurrently deleted, or owned by a
     *     different patient
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.delete-manual-visit")
    public PainVisitsOverview deleteManualVisit(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID visitId,
            PainManagementAuditActor actor) {
        PainManagementManualVisitRepository repo = requireManualVisitRepository();
        EvaluationWindow window = currentEvaluationWindow();

        executeInWriteTransaction(() -> {
            PainManagementManualVisitEntity entity = repo.findLockedByIdAndPatientId(visitId, patientUuid)
                    .orElseThrow(
                            () -> new PainManagementVisitNotFoundException("Manual Pain Management visit not found"));
            PainVisitTiming timing = PainVisitAggregator.classifyTiming(
                    entity.getVisitDate(), entity.getVisitTime(), window.clinicToday(), window.clinicTime());

            repo.delete(entity);
            repo.flush();

            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_VISIT_DELETED, patientUuid, actor, entity.getId(), timing);
        });

        return loadVisits(patientUuid, fhirPatientId, callContext);
    }

    private void executeInWriteTransaction(Runnable action) {
        if (transactionTemplate == null) {
            action.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    private PainManagementManualVisitRepository requireManualVisitRepository() {
        if (manualVisitRepository == null) {
            throw new IllegalStateException("PainVisitService configured without manual visit persistence");
        }
        return manualVisitRepository;
    }

    private EvaluationWindow currentEvaluationWindow() {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);
        LocalTime clinicTime = LocalTime.ofInstant(now, clinicZone);
        return new EvaluationWindow(
                now,
                clinicZone,
                clinicToday,
                clinicTime,
                clinicToday.minusDays(PainManagementManualVisitInput.MAX_PAST_DAYS),
                clinicToday.plusDays(PainManagementManualVisitInput.MAX_FUTURE_DAYS));
    }

    private static PainManagementManualVisitInput validateAndNormalizeInput(
            PainManagementManualVisitInput input, EvaluationWindow window) {
        LocalDate visitDate = input.visitDate();
        if (visitDate.isBefore(window.minVisitDate()) || visitDate.isAfter(window.maxVisitDate())) {
            throw new PainManagementVisitValidationException(
                    "visitDate",
                    "Visit date must be between " + window.minVisitDate() + " and " + window.maxVisitDate() + ".");
        }

        LocalTime visitTime = input.visitTime();
        if (visitTime != null && (visitTime.getSecond() != 0 || visitTime.getNano() != 0)) {
            throw new PainManagementVisitValidationException("visitTime", "Enter a valid time (HH:MM) or leave blank.");
        }

        String clinicName = input.clinicName().strip();
        if (clinicName.isBlank()) {
            throw new PainManagementVisitValidationException("clinicName", "Pain clinic or location is required.");
        }
        if (clinicName.length() > PainManagementManualVisitInput.MAX_CLINIC_LENGTH) {
            throw new PainManagementVisitValidationException(
                    "clinicName",
                    "Pain clinic or location must be " + PainManagementManualVisitInput.MAX_CLINIC_LENGTH
                            + " characters or fewer.");
        }

        String rawSpecialist = input.specialistName();
        String specialistName = null;
        if (rawSpecialist != null && !rawSpecialist.isBlank()) {
            String stripped = rawSpecialist.strip();
            if (stripped.length() > PainManagementManualVisitInput.MAX_SPECIALIST_LENGTH) {
                throw new PainManagementVisitValidationException(
                        "specialistName",
                        "Specialist or provider must be " + PainManagementManualVisitInput.MAX_SPECIALIST_LENGTH
                                + " characters or fewer.");
            }
            specialistName = stripped;
        }

        String rawNotes = input.notes();
        String notes = null;
        if (rawNotes != null && !rawNotes.isBlank()) {
            String stripped = rawNotes.strip();
            if (stripped.length() > PainManagementManualVisitInput.MAX_NOTES_LENGTH) {
                throw new PainManagementVisitValidationException(
                        "notes",
                        "Visit focus or notes must be " + PainManagementManualVisitInput.MAX_NOTES_LENGTH
                                + " characters or fewer.");
            }
            notes = stripped;
        }

        return new PainManagementManualVisitInput(visitDate, visitTime, clinicName, specialistName, notes);
    }

    private void recordAuditInTransaction(
            AuditEventType eventType,
            UUID patientUuid,
            PainManagementAuditActor actor,
            UUID visitId,
            PainVisitTiming timing) {
        if (auditService == null) {
            throw new IllegalStateException("PainVisitService configured without AuditService");
        }
        auditService.recordInCurrentTransaction(
                eventType,
                actor.issuer(),
                actor.subject(),
                actor.fhirUser(),
                actor.role(),
                patientUuid,
                actor.remoteIp(),
                Map.of(
                        "visitId", visitId.toString(),
                        "visitTiming", timing.name(),
                        "visitSource", PainVisitSource.MANUAL.name()));
    }

    private static PainVisitStatus deriveStatus(List<PainVisit> visits, @Nullable PainReferral activeReferral) {
        if (!visits.isEmpty()) {
            return PainVisitStatus.VISIT_SCHEDULED;
        }
        if (activeReferral != null) {
            return PainVisitStatus.READY_TO_SCHEDULE;
        }
        return PainVisitStatus.NOT_SCHEDULED;
    }

    private static PainReferral toPainReferral(FhirResolvedActiveReferral referral) {
        return new PainReferral(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                referral.authoredOn());
    }

    private record EvaluationWindow(
            Instant evaluatedAt,
            ZoneId clinicZone,
            LocalDate clinicToday,
            LocalTime clinicTime,
            LocalDate minVisitDate,
            LocalDate maxVisitDate) {}
}
