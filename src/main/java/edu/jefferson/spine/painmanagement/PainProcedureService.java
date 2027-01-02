package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.audit.AuditActor;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.audit.AuditService;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import io.micrometer.observation.annotation.Observed;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.StructuredTaskScope;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates spine pain procedure reads from FHIR R4 merged with locally persisted manual
 * outside procedures, plus transactional CRUD writes with atomic non-PHI auditing.
 *
 * <p><strong>Data Provenance:</strong> Executes live FHIR R4 reads routed by
 * {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the seeded
 * loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}): {@code GET /Procedure?patient={id}} plus optional deduplicated
 * {@code GET /Practitioner/{id}} and {@code GET /Location/{id}} enrichment reads strictly when
 * referenced IDs exist on matched procedures without inline display text. Reads and writes
 * patient-entered outside procedures exclusively in local PostgreSQL table
 * {@code pain_management_manual_procedures}, reads local {@code pain_management_manual_visits}
 * strictly for decoupled {@code Recent} clinic autocomplete suggestions, and records non-PHI events
 * atomically in {@code audit_events} inside the same short local write transaction. Never writes
 * back to Epic FHIR R4, never holds a database transaction across outbound FHIR calls, and fails
 * closed on upstream FHIR outages.
 */
@Service
public class PainProcedureService {

    private static final Logger log = LoggerFactory.getLogger(PainProcedureService.class);
    private static final String DEFAULT_PROCEDURE_TITLE = "Spine Pain Procedure";

    private final FhirOutpatientGateway outpatientGateway;
    private final FhirCallScope callScope;
    private final PainProcedureClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final PainManagementProperties painManagementProperties;
    private final PainManagementManualProcedureRepository manualProcedureRepository;
    private final PainManagementManualVisitRepository manualVisitRepository;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Spring DI constructor wiring FHIR reads, local manual procedure/visit persistence, atomic
     * mutation auditing, and short-transaction execution.
     */
    public PainProcedureService(
            FhirOutpatientGateway outpatientGateway,
            FhirCallScope callScope,
            PainProcedureClassifier classifier,
            OutpatientProperties outpatientProperties,
            PainManagementProperties painManagementProperties,
            PainManagementManualProcedureRepository manualProcedureRepository,
            PainManagementManualVisitRepository manualVisitRepository,
            AuditService auditService,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.outpatientGateway = outpatientGateway;
        this.callScope = callScope;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.painManagementProperties = painManagementProperties;
        this.manualProcedureRepository = manualProcedureRepository;
        this.manualVisitRepository = manualVisitRepository;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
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
     * Returns the inclusive lower-bound date for manual outside spine pain procedure logging
     * ({@code 1990-01-01}).
     *
     * @return minimum procedure date
     */
    public LocalDate minProcedureDate() {
        return PainManagementManualProcedureInput.MIN_PROCEDURE_DATE;
    }

    /**
     * Returns the inclusive upper-bound date for manual outside spine pain procedure logging
     * (clinic-local today).
     *
     * @return clinic-local maximum procedure date
     */
    public LocalDate maxProcedureDate() {
        return currentEvaluationWindow().clinicToday();
    }

    /**
     * Loads and merges all completed Epic spine pain procedures and local manual outside
     * procedures for the authenticated patient, sorted newest-first by clinic-local calendar date
     * descending (null Epic dates last; deterministic tie-breakers: {@code EPIC} before
     * {@code MANUAL}, timestamp descending, ID ascending), alongside decoupled clinic suggestions.
     *
     * <p><strong>Data Provenance:</strong> Queries FHIR R4 {@code GET /Procedure?patient={id}}
     * (plus optional concurrent, deduplicated {@code GET /Practitioner/{id}} and
     * {@code GET /Location/{id}} enrichment reads) first so upstream outages fail closed even when
     * local manual procedures exist, then reads local PostgreSQL tables
     * {@code pain_management_manual_procedures} and {@code pain_management_manual_visits} (for
     * {@code Recent} clinic suggestions only). HTTP {@code 404} enrichment misses omit the missing
     * name without failing the list.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must come from server-side authenticated session state (never from
     * client-supplied request parameters). {@code callContext} is propagated explicitly into
     * virtual-thread subtasks without relying on thread-local {@code SecurityContextHolder}.
     *
     * @param patientUuid server-resolved local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PainProceduresOverview}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401} (cancelling
     *     in-flight sibling subtasks immediately)
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    @Observed(name = "spine.pain-management.load-procedures")
    public PainProceduresOverview loadProcedures(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {
        EvaluationWindow window = currentEvaluationWindow();

        // Fail closed on Epic FHIR outages before reading local manual procedures.
        List<FhirProcedureSummary> rawProcedures = callScope.runSingle(
                "pain-procedures", () -> outpatientGateway.fetchProcedures(fhirPatientId, callContext));

        List<FhirProcedureSummary> matched = rawProcedures.stream()
                .filter(proc -> "completed".equalsIgnoreCase(proc.status()))
                .filter(classifier::isPainProcedure)
                .toList();

        Enrichment enrichment = fetchMissingDisplayDetails(matched, callContext);
        List<PainProcedure> epicProcedures = matched.stream()
                .map(proc -> toEpicPainProcedure(proc, enrichment, window.clinicZone()))
                .toList();

        List<PainManagementManualProcedureEntity> manualProcedures =
                manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(patientUuid);
        List<PainManagementManualVisitEntity> manualVisits =
                manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientUuid);

        List<PainProcedure> merged =
                PainProcedureAggregator.mergeProcedures(epicProcedures, manualProcedures, window.clinicZone());
        List<PainClinicSuggestion> clinicSuggestions = PainProcedureAggregator.buildClinicSuggestions(
                epicProcedures,
                manualProcedures,
                manualVisits,
                painManagementProperties.suggestedClinics(),
                window.clinicZone());

        log.debug(
                "Pain Management procedures pipeline completed: dataSource={}, fetched={}, matchedEpic={}, manual={}, merged={}, suggestions={}, enrichedPractitioners={}, enrichedLocations={}",
                callContext.dataSource(),
                rawProcedures.size(),
                epicProcedures.size(),
                manualProcedures.size(),
                merged.size(),
                clinicSuggestions.size(),
                enrichment.practitioners().size(),
                enrichment.locations().size());

        return new PainProceduresOverview(
                merged,
                clinicSuggestions,
                PainManagementManualProcedureInput.MIN_PROCEDURE_DATE,
                window.clinicToday(),
                window.clinicToday());
    }

    /**
     * Loads a single owned manual outside spine pain procedure for inline editing or pre-validation
     * ownership verification.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid} must come from server-side session
     * state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param procedureId manual procedure UUID
     * @return owned {@link PainManagementManualProcedureEntity}
     * @throws PainManagementProcedureNotFoundException if absent or owned by a different patient
     */
    public PainManagementManualProcedureEntity loadManualProcedureForEdit(UUID patientUuid, UUID procedureId) {
        return manualProcedureRepository
                .findByIdAndPatientId(procedureId, patientUuid)
                .orElseThrow(() ->
                        new PainManagementProcedureNotFoundException("Manual Pain Management procedure not found"));
    }

    /**
     * Loads a single owned manual outside spine pain procedure mapped to {@link PainProcedure} for
     * restoring one card without querying Epic FHIR R4 or reloading unrelated open drafts.
     *
     * <p><strong>Data Provenance:</strong> Reads exclusively from local PostgreSQL table
     * {@code pain_management_manual_procedures}.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid} must come from server-side session
     * state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param procedureId manual procedure UUID
     * @return owned manual {@link PainProcedure}
     * @throws PainManagementProcedureNotFoundException if absent or owned by a different patient
     */
    public PainProcedure loadManualProcedure(UUID patientUuid, UUID procedureId) {
        return PainProcedureAggregator.toManualPainProcedure(loadManualProcedureForEdit(patientUuid, procedureId));
    }

    /**
     * Persists a new manual outside spine pain procedure and its non-PHI
     * {@code PAIN_MANAGEMENT_PROCEDURE_LOGGED} audit event atomically inside a short local
     * PostgreSQL transaction, then refreshes and returns {@link PainProceduresOverview} outside
     * that transaction.
     *
     * <p><strong>Commit Semantics:</strong> The PostgreSQL insert and audit record commit before
     * invoking {@link #loadProcedures(UUID, String, FhirCallContext)} directly on {@code this}
     * (emitting a single {@code spine.pain-management.create-manual-procedure} observation). If the
     * subsequent FHIR refresh fails, the local procedure has already been persisted and audited.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param input manual procedure input to validate and persist
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainProceduresOverview}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementProcedureValidationException if {@code input} fails date-window,
     *     cross-field relief/duration, or length validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.create-manual-procedure")
    public PainProceduresOverview createManualProcedure(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            PainManagementManualProcedureInput input,
            AuditActor actor) {
        EvaluationWindow window = currentEvaluationWindow();
        PainManagementManualProcedureInput normalized = validateAndNormalizeInput(input, window);

        transactionTemplate.executeWithoutResult(_ -> {
            PainManagementManualProcedureEntity saved = manualProcedureRepository.saveAndFlush(
                    new PainManagementManualProcedureEntity(patientUuid, normalized));
            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED,
                    patientUuid,
                    actor,
                    saved.getId(),
                    saved.getReliefLevel());
        });

        return loadProcedures(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Pessimistically locks and updates an owned manual outside spine pain procedure along with its
     * non-PHI {@code PAIN_MANAGEMENT_PROCEDURE_UPDATED} audit event atomically inside a short local
     * PostgreSQL transaction, then refreshes {@link PainProceduresOverview} outside that
     * transaction.
     *
     * <p><strong>Commit Semantics:</strong> Ownership is verified under a
     * {@code PESSIMISTIC_WRITE} row lock before input validation so missing or cross-patient IDs
     * always throw {@link PainManagementProcedureNotFoundException} rather than leaking validation
     * errors or resurrecting concurrently deleted rows. Invokes
     * {@link #loadProcedures(UUID, String, FhirCallContext)} directly on {@code this} after commit.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param procedureId manual procedure UUID
     * @param input replacement fields
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainProceduresOverview}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementProcedureNotFoundException if absent, concurrently deleted, or owned by
     *     a different patient
     * @throws PainManagementProcedureValidationException if {@code input} fails date-window,
     *     cross-field relief/duration, or length validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.update-manual-procedure")
    public PainProceduresOverview updateManualProcedure(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID procedureId,
            PainManagementManualProcedureInput input,
            AuditActor actor) {
        EvaluationWindow window = currentEvaluationWindow();

        transactionTemplate.executeWithoutResult(_ -> {
            PainManagementManualProcedureEntity entity = manualProcedureRepository
                    .findLockedByIdAndPatientId(procedureId, patientUuid)
                    .orElseThrow(() ->
                            new PainManagementProcedureNotFoundException("Manual Pain Management procedure not found"));
            PainManagementManualProcedureInput normalized = validateAndNormalizeInput(input, window);
            entity.update(normalized);
            PainManagementManualProcedureEntity saved = manualProcedureRepository.saveAndFlush(entity);
            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_PROCEDURE_UPDATED,
                    patientUuid,
                    actor,
                    saved.getId(),
                    saved.getReliefLevel());
        });

        return loadProcedures(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Pessimistically locks and hard-deletes an owned manual outside spine pain procedure along
     * with its non-PHI {@code PAIN_MANAGEMENT_PROCEDURE_DELETED} audit event atomically inside a
     * short local PostgreSQL transaction, then refreshes {@link PainProceduresOverview} outside
     * that transaction.
     *
     * <p><strong>Commit Semantics:</strong> The local deletion and audit commit before invoking
     * {@link #loadProcedures(UUID, String, FhirCallContext)} directly on {@code this}; concurrent
     * duplicate deletes serialize on the row lock so the second caller receives
     * {@link PainManagementProcedureNotFoundException} without emitting a duplicate audit event.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param procedureId manual procedure UUID
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PainProceduresOverview}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested during refresh when
     *     {@code spine.demo.enabled=false}
     * @throws PainManagementProcedureNotFoundException if absent, concurrently deleted, or owned by
     *     a different patient
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401} during refresh
     *     (after local commit)
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the overview
     *     (after local commit)
     */
    @Observed(name = "spine.pain-management.delete-manual-procedure")
    public PainProceduresOverview deleteManualProcedure(
            UUID patientUuid, String fhirPatientId, FhirCallContext callContext, UUID procedureId, AuditActor actor) {
        transactionTemplate.executeWithoutResult(_ -> {
            PainManagementManualProcedureEntity entity = manualProcedureRepository
                    .findLockedByIdAndPatientId(procedureId, patientUuid)
                    .orElseThrow(() ->
                            new PainManagementProcedureNotFoundException("Manual Pain Management procedure not found"));
            PainReliefLevel reliefLevel = entity.getReliefLevel();
            UUID entityId = entity.getId();

            manualProcedureRepository.delete(entity);
            manualProcedureRepository.flush();

            recordAuditInTransaction(
                    AuditEventType.PAIN_MANAGEMENT_PROCEDURE_DELETED, patientUuid, actor, entityId, reliefLevel);
        });

        return loadProcedures(patientUuid, fhirPatientId, callContext);
    }

    private EvaluationWindow currentEvaluationWindow() {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);
        return new EvaluationWindow(clinicZone, clinicToday);
    }

    private static PainManagementManualProcedureInput validateAndNormalizeInput(
            PainManagementManualProcedureInput input, EvaluationWindow window) {
        LocalDate procedureDate = input.procedureDate();
        LocalDate minDate = PainManagementManualProcedureInput.MIN_PROCEDURE_DATE;
        LocalDate maxDate = window.clinicToday();
        if (procedureDate.isBefore(minDate) || procedureDate.isAfter(maxDate)) {
            throw new PainManagementProcedureValidationException(
                    "procedureDate", "Procedure date must be between " + minDate + " and " + maxDate + ".");
        }

        PainReliefLevel reliefLevel = input.reliefLevel();
        boolean stillActive = input.reliefStillActive();
        Integer durationValue = input.reliefDurationValue();
        PainReliefDurationUnit durationUnit = input.reliefDurationUnit();

        if (reliefLevel == PainReliefLevel.NO_RELIEF) {
            if (stillActive || durationValue != null || durationUnit != null) {
                throw new PainManagementProcedureValidationException(
                        "reliefDurationMode", "Duration cannot be recorded when relief is No Relief.");
            }
        } else if (stillActive) {
            if (durationValue != null || durationUnit != null) {
                throw new PainManagementProcedureValidationException(
                        "reliefDurationValue", "Leave duration blank when relief is still active.");
            }
        } else if (durationValue == null && durationUnit != null) {
            throw new PainManagementProcedureValidationException(
                    "reliefDurationValue", "Enter how long relief lasted.");
        } else if (durationValue != null && durationUnit == null) {
            throw new PainManagementProcedureValidationException(
                    "reliefDurationUnit", "Select days, weeks, or months.");
        } else if (durationValue != null && durationUnit != null && !durationUnit.isValidValue(durationValue)) {
            throw new PainManagementProcedureValidationException(
                    "reliefDurationValue",
                    "Duration in " + durationUnit.displayLabel().toLowerCase(java.util.Locale.ROOT)
                            + " must be between " + durationUnit.minValue() + " and " + durationUnit.maxValue() + ".");
        }

        String spinalLevel = PainManagementManualProcedureInput.normalizeSpinalLevel(input.spinalLevel());
        if (spinalLevel != null && spinalLevel.length() > PainManagementManualProcedureInput.MAX_SPINAL_LEVEL_LENGTH) {
            throw new PainManagementProcedureValidationException(
                    "spinalLevel",
                    "Spinal level(s) must be " + PainManagementManualProcedureInput.MAX_SPINAL_LEVEL_LENGTH
                            + " characters or fewer.");
        }

        String clinicName = FhirAppointments.stripToNull(input.clinicName());
        if (clinicName != null && clinicName.length() > PainManagementManualProcedureInput.MAX_CLINIC_LENGTH) {
            throw new PainManagementProcedureValidationException(
                    "clinicName",
                    "Clinic or facility must be " + PainManagementManualProcedureInput.MAX_CLINIC_LENGTH
                            + " characters or fewer.");
        }

        String performerName = FhirAppointments.stripToNull(input.performerName());
        if (performerName != null && performerName.length() > PainManagementManualProcedureInput.MAX_PERFORMER_LENGTH) {
            throw new PainManagementProcedureValidationException(
                    "performerName",
                    "Clinician or provider must be " + PainManagementManualProcedureInput.MAX_PERFORMER_LENGTH
                            + " characters or fewer.");
        }

        return new PainManagementManualProcedureInput(
                input.procedureType(),
                spinalLevel,
                input.laterality(),
                procedureDate,
                reliefLevel,
                stillActive,
                durationValue,
                durationUnit,
                clinicName,
                performerName);
    }

    private void recordAuditInTransaction(
            AuditEventType eventType,
            UUID patientUuid,
            AuditActor actor,
            UUID procedureId,
            PainReliefLevel reliefLevel) {
        auditService.recordInCurrentTransaction(
                eventType,
                actor,
                patientUuid,
                Map.of(
                        "procedureId", procedureId.toString(),
                        "procedureSource", PainProcedureSource.MANUAL.name(),
                        "reliefLevel", reliefLevel.name()));
    }

    private Enrichment fetchMissingDisplayDetails(List<FhirProcedureSummary> procedures, FhirCallContext callContext) {
        Set<String> practitionerIds = new LinkedHashSet<>();
        Set<String> locationIds = new LinkedHashSet<>();
        for (FhirProcedureSummary proc : procedures) {
            String practitionerDisplay = proc.performerDisplay();
            String practitionerId = proc.performerPractitionerId();
            if ((practitionerDisplay == null || practitionerDisplay.isBlank())
                    && practitionerId != null
                    && !practitionerId.isBlank()) {
                practitionerIds.add(practitionerId);
            }
            String locationDisplay = proc.locationDisplay();
            String locationId = proc.locationId();
            if ((locationDisplay == null || locationDisplay.isBlank()) && locationId != null && !locationId.isBlank()) {
                locationIds.add(locationId);
            }
        }
        if (practitionerIds.isEmpty() && locationIds.isEmpty()) {
            return Enrichment.empty();
        }

        return callScope.run("pain-procedure-enrichment", scope -> {
            Map<String, StructuredTaskScope.Subtask<Optional<FhirPractitionerDetails>>> practitionerTasks =
                    new LinkedHashMap<>();
            for (String practitionerId : practitionerIds) {
                practitionerTasks.put(
                        practitionerId,
                        scope.fork(() -> outpatientGateway.fetchPractitioner(practitionerId, callContext)));
            }
            Map<String, StructuredTaskScope.Subtask<Optional<FhirLocationDetails>>> locationTasks =
                    new LinkedHashMap<>();
            for (String locationId : locationIds) {
                locationTasks.put(
                        locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, callContext)));
            }
            scope.join();

            Map<String, FhirPractitionerDetails> practitioners = new LinkedHashMap<>();
            practitionerTasks.forEach((id, task) -> task.get().ifPresent(details -> practitioners.put(id, details)));
            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            locationTasks.forEach((id, task) -> task.get().ifPresent(details -> locations.put(id, details)));
            return new Enrichment(Map.copyOf(practitioners), Map.copyOf(locations));
        });
    }

    private static PainProcedure toEpicPainProcedure(
            FhirProcedureSummary proc, Enrichment enrichment, ZoneId clinicZone) {
        String title = resolveTitle(proc);
        String performerName = resolvePerformerName(proc, enrichment.practitioners());
        String locationName = resolveLocationName(proc, enrichment.locations());
        String bodySite = joinBodySites(proc.bodySites());
        Instant performedAt = proc.performedAt();
        LocalDate performedDate = performedAt != null ? LocalDate.ofInstant(performedAt, clinicZone) : null;
        return new PainProcedure(
                PainProcedureSource.EPIC,
                null,
                proc.fhirId(),
                title,
                null,
                null,
                null,
                performedDate,
                performedAt,
                performerName,
                locationName,
                bodySite,
                null,
                null,
                null,
                null);
    }

    private static String resolveTitle(FhirProcedureSummary proc) {
        String codeText = proc.codeText();
        if (codeText != null && !codeText.isBlank()) {
            return codeText.trim();
        }
        for (String label : proc.codeLabels()) {
            if (!label.isBlank()) {
                return label.trim();
            }
        }
        return DEFAULT_PROCEDURE_TITLE;
    }

    private static @Nullable String resolvePerformerName(
            FhirProcedureSummary proc, Map<String, FhirPractitionerDetails> practitioners) {
        String performerDisplay = proc.performerDisplay();
        if (performerDisplay != null && !performerDisplay.isBlank()) {
            return performerDisplay.trim();
        }
        String practitionerId = proc.performerPractitionerId();
        if (practitionerId != null && !practitionerId.isBlank()) {
            FhirPractitionerDetails details = practitioners.get(practitionerId);
            String displayName = details != null ? details.displayName() : null;
            if (displayName != null && !displayName.isBlank()) {
                return displayName.trim();
            }
        }
        return null;
    }

    private static @Nullable String resolveLocationName(
            FhirProcedureSummary proc, Map<String, FhirLocationDetails> locations) {
        String locationDisplay = proc.locationDisplay();
        if (locationDisplay != null && !locationDisplay.isBlank()) {
            return locationDisplay.trim();
        }
        String locationId = proc.locationId();
        if (locationId != null && !locationId.isBlank()) {
            FhirLocationDetails details = locations.get(locationId);
            String locationName = details != null ? details.name() : null;
            if (locationName != null && !locationName.isBlank()) {
                return locationName.trim();
            }
        }
        return null;
    }

    private static @Nullable String joinBodySites(List<String> bodySites) {
        List<String> cleaned = bodySites.stream()
                .filter(site -> !site.isBlank())
                .map(String::trim)
                .toList();
        return cleaned.isEmpty() ? null : String.join(", ", cleaned);
    }

    private record EvaluationWindow(ZoneId clinicZone, LocalDate clinicToday) {}

    private record Enrichment(
            Map<String, FhirPractitionerDetails> practitioners, Map<String, FhirLocationDetails> locations) {

        static Enrichment empty() {
            return new Enrichment(Map.of(), Map.of());
        }
    }
}
