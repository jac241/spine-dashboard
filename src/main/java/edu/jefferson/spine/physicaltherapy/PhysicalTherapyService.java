package edu.jefferson.spine.physicaltherapy;

import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.audit.AuditService;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyHistoryAggregator.MergedCompletedPhysicalTherapySession;
import io.micrometer.observation.annotation.Observed;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates concurrent Physical Therapy FHIR R4 reads merged with local PostgreSQL persistence
 * for manual sessions and per-session symptom relief ratings.
 *
 * <p><strong>Data Provenance:</strong> Reads appointments, practitioners, roles, locations, and
 * conditional referrals via {@link FhirAppointmentLoader} routed by {@link FhirCallContext} (live
 * Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}). Reads and writes locally owned
 * manual sessions in {@code physical_therapy_manual_sessions}, relief-only Epic ratings in
 * {@code physical_therapy_epic_session_ratings}, and append-only non-PHI events in
 * {@code audit_events}. Never writes back to Epic FHIR R4, never queries {@code Encounter} or
 * {@code Procedure}, and fails the entire response cleanly when upstream FHIR is unavailable.
 */
@Service
public class PhysicalTherapyService {

    private static final Logger log = LoggerFactory.getLogger(PhysicalTherapyService.class);
    private static final List<String> APPOINTMENT_QUERY_STATUSES =
            List.of("booked", "arrived", "checked-in", "fulfilled");
    private static final String DEFAULT_CLINICIAN_TEAM = "Physical Therapy Team";
    private static final Pattern FHIR_APPOINTMENT_ID_PATTERN = Pattern.compile("^[A-Za-z0-9\\-\\.]{1,64}$");

    private final FhirAppointmentLoader appointmentLoader;
    private final PhysicalTherapyVisitClassifier classifier;
    private final PhysicalTherapyProperties physicalTherapyProperties;
    private final OutpatientProperties outpatientProperties;
    private final Clock clock;
    private final PhysicalTherapyManualSessionRepository manualSessionRepository;
    private final PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository;
    private final AuditService auditService;
    private final @Nullable TransactionTemplate transactionTemplate;

    /**
     * Primary Spring DI constructor wiring Physical Therapy FHIR reads, local PostgreSQL
     * persistence, atomic mutation auditing, and short-transaction execution.
     */
    @Autowired
    public PhysicalTherapyService(
            FhirAppointmentLoader appointmentLoader,
            PhysicalTherapyVisitClassifier classifier,
            PhysicalTherapyProperties physicalTherapyProperties,
            OutpatientProperties outpatientProperties,
            Clock clock,
            PhysicalTherapyManualSessionRepository manualSessionRepository,
            PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository,
            AuditService auditService,
            TransactionTemplate transactionTemplate) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.physicalTherapyProperties = physicalTherapyProperties;
        this.outpatientProperties = outpatientProperties;
        this.clock = clock;
        this.manualSessionRepository = manualSessionRepository;
        this.epicSessionRatingRepository = epicSessionRatingRepository;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Compatibility constructor for unit and integration tests constructing
     * {@link PhysicalTherapyService} without a Spring {@link TransactionTemplate}.
     *
     * @param appointmentLoader shared concurrent FHIR R4 appointment batch loader
     * @param classifier configurable outpatient Physical Therapy classifier with higher-precedence
     *     exclusions
     * @param physicalTherapyProperties Physical Therapy lookback window, page size, and
     *     classification configuration
     * @param outpatientProperties shared outpatient clinic timezone configuration for query dates
     * @param clock injectable UTC clock for deterministic cutoff evaluation
     * @param manualSessionRepository local PostgreSQL repository for
     *     {@code physical_therapy_manual_sessions}
     * @param epicSessionRatingRepository local PostgreSQL repository for
     *     {@code physical_therapy_epic_session_ratings}
     * @param auditService append-only non-PHI audit service
     */
    public PhysicalTherapyService(
            FhirAppointmentLoader appointmentLoader,
            PhysicalTherapyVisitClassifier classifier,
            PhysicalTherapyProperties physicalTherapyProperties,
            OutpatientProperties outpatientProperties,
            Clock clock,
            PhysicalTherapyManualSessionRepository manualSessionRepository,
            PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository,
            AuditService auditService) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.physicalTherapyProperties = physicalTherapyProperties;
        this.outpatientProperties = outpatientProperties;
        this.clock = clock;
        this.manualSessionRepository = manualSessionRepository;
        this.epicSessionRatingRepository = epicSessionRatingRepository;
        this.auditService = auditService;
        this.transactionTemplate = null;
    }

    /**
     * Returns today's calendar date in the configured clinic timezone.
     *
     * @return clinic-local today date
     */
    public LocalDate today() {
        return currentLookbackWindow().clinicToday();
    }

    /**
     * Returns the inclusive lower-bound date for both Epic Physical Therapy queries and manual
     * session logging ({@code today - lookbackDays} in the configured clinic timezone).
     *
     * @return clinic-local lookback start date
     */
    public LocalDate minVisitDate() {
        return currentLookbackWindow().lookbackStartDate();
    }

    /**
     * Checks whether a candidate Epic FHIR {@code Appointment.id} satisfies the allowed identifier
     * pattern ({@code ^[A-Za-z0-9\-\.]{1,64}$}).
     *
     * @param fhirAppointmentId candidate FHIR appointment ID
     * @return {@code true} when syntactically valid
     */
    public static boolean isValidFhirAppointmentId(@Nullable String fhirAppointmentId) {
        return fhirAppointmentId != null
                && FHIR_APPOINTMENT_ID_PATTERN.matcher(fhirAppointmentId).matches();
    }

    /**
     * Loads the compact pure-domain Physical Therapy summary backing the {@code #pt-summary} HTMX
     * card.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must be resolved strictly from server-side session state (never client
     * request parameters).
     *
     * @param patientUuid server-resolved local {@code patients.id} UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link PhysicalTherapySummary}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    @Observed(name = "spine.physical-therapy.load-summary")
    public PhysicalTherapySummary loadSummary(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {
        LookbackWindow window = currentLookbackWindow();

        ClassifiedPhysicalTherapyAppointments classifiedAppointments = loadClassifiedAppointmentsWithPractitioners(
                fhirPatientId, callContext, window.lookbackStartDate(), window.evaluatedAt());

        List<FhirAppointmentSummary> matchedUpcomingAppointments = classifiedAppointments.matchedUpcomingAppointments();
        Map<String, FhirLocationDetails> locationsById = Map.of();
        if (!matchedUpcomingAppointments.isEmpty()) {
            FhirAppointmentSummary firstUpcomingAppointment = matchedUpcomingAppointments.getFirst();
            locationsById = appointmentLoader.fetchLocations(List.of(firstUpcomingAppointment), callContext);
            if (!isPhysicalTherapyAppointment(
                    firstUpcomingAppointment,
                    classifiedAppointments.practitionerDirectory(),
                    FhirAppointments.locationFor(firstUpcomingAppointment, locationsById))) {
                matchedUpcomingAppointments =
                        matchedUpcomingAppointments.subList(1, matchedUpcomingAppointments.size());
            }
        }

        FhirReferralSummary activeReferral =
                loadActiveReferralIfNoUpcoming(matchedUpcomingAppointments, fhirPatientId, callContext);
        List<MergedCompletedPhysicalTherapySession> mergedCompletedSessions =
                loadMergedCompletedPhysicalTherapySessions(
                                patientUuid,
                                window.lookbackStartDate(),
                                classifiedAppointments.matchedCompletedAppointments(),
                                window.clinicZone())
                        .mergedSessions();

        PhysicalTherapyStatus status =
                deriveStatus(matchedUpcomingAppointments, mergedCompletedSessions.size(), activeReferral);
        Instant nextVisitAt = matchedUpcomingAppointments.isEmpty()
                ? null
                : FhirAppointments.requireStart(matchedUpcomingAppointments.getFirst());
        String primaryClinicName = matchedUpcomingAppointments.isEmpty()
                ? null
                : FhirAppointments.resolveClinicName(
                        matchedUpcomingAppointments.getFirst(),
                        FhirAppointments.locationFor(matchedUpcomingAppointments.getFirst(), locationsById));
        Instant latestCompletedAt = mergedCompletedSessions.isEmpty()
                ? null
                : mergedCompletedSessions.getFirst().sortInstant();
        PhysicalTherapyReliefRating latestReliefRating =
                PhysicalTherapyHistoryAggregator.findLatestReliefRating(mergedCompletedSessions);
        PhysicalTherapyReferral referral =
                activeReferral != null && matchedUpcomingAppointments.isEmpty() ? buildReferral(activeReferral) : null;

        log.debug(
                "Physical Therapy summary pipeline completed: dataSource={}, status={}, upcoming={}, completed={}, rated={}, referral={}",
                callContext.dataSource(),
                status,
                matchedUpcomingAppointments.size(),
                mergedCompletedSessions.size(),
                latestReliefRating != null,
                referral != null);

        return new PhysicalTherapySummary(
                status,
                nextVisitAt,
                primaryClinicName,
                matchedUpcomingAppointments.size(),
                mergedCompletedSessions.size(),
                latestCompletedAt,
                latestReliefRating,
                referral);
    }

    /**
     * Loads the patient's upcoming Physical Therapy visits, page 1 of merged completed sessions,
     * conditional active Physical Therapy referral fallback, latest-rated relief readout, and
     * deduplicated embedded clinic autocomplete suggestions.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must be resolved strictly from server-side session state (never client
     * request parameters).
     *
     * @param patientUuid server-resolved local {@code patients.id} UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link PhysicalTherapySessions}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    @Observed(name = "spine.physical-therapy.load-sessions")
    public PhysicalTherapySessions loadSessions(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {
        LookbackWindow window = currentLookbackWindow();

        ClassifiedPhysicalTherapyAppointments classifiedAppointments = loadClassifiedAppointmentsWithPractitioners(
                fhirPatientId, callContext, window.lookbackStartDate(), window.evaluatedAt());

        // Fetch deduplicated locations for upcoming + completed Epic PT visits so autocomplete has
        // street addresses and post-location exclusions apply consistently.
        List<FhirAppointmentSummary> locationTargets = new ArrayList<>(
                classifiedAppointments.matchedUpcomingAppointments().size()
                        + classifiedAppointments.matchedCompletedAppointments().size());
        locationTargets.addAll(classifiedAppointments.matchedUpcomingAppointments());
        locationTargets.addAll(classifiedAppointments.matchedCompletedAppointments());
        Map<String, FhirLocationDetails> locationsById = appointmentLoader.fetchLocations(locationTargets, callContext);

        List<FhirAppointmentSummary> matchedUpcomingAppointments =
                classifiedAppointments.matchedUpcomingAppointments().stream()
                        .filter(appointment -> isPhysicalTherapyAppointment(
                                appointment,
                                classifiedAppointments.practitionerDirectory(),
                                FhirAppointments.locationFor(appointment, locationsById)))
                        .toList();
        List<FhirAppointmentSummary> matchedCompletedAppointments =
                classifiedAppointments.matchedCompletedAppointments().stream()
                        .filter(appointment -> isPhysicalTherapyAppointment(
                                appointment,
                                classifiedAppointments.practitionerDirectory(),
                                FhirAppointments.locationFor(appointment, locationsById)))
                        .toList();

        FhirReferralSummary activeReferral =
                loadActiveReferralIfNoUpcoming(matchedUpcomingAppointments, fhirPatientId, callContext);
        MergedCompletedPhysicalTherapySessions mergedCompleted = loadMergedCompletedPhysicalTherapySessions(
                patientUuid, window.lookbackStartDate(), matchedCompletedAppointments, window.clinicZone());

        int pageSize = physicalTherapyProperties.completedPageSize();
        int totalCompleted = mergedCompleted.mergedSessions().size();
        int firstSliceEnd = Math.min(pageSize, totalCompleted);
        List<MergedCompletedPhysicalTherapySession> firstSlice =
                mergedCompleted.mergedSessions().subList(0, firstSliceEnd);

        List<PhysicalTherapySession> upcomingSessions = buildUpcomingSessions(
                matchedUpcomingAppointments,
                classifiedAppointments.practitionerDirectory(),
                locationsById,
                window.clinicZone());
        PhysicalTherapyCompletedPage firstPage = buildCompletedPage(
                firstSlice,
                0,
                firstSliceEnd,
                totalCompleted,
                1,
                classifiedAppointments.practitionerDirectory(),
                locationsById,
                window.clinicZone());
        PhysicalTherapyReferral referral =
                activeReferral != null && upcomingSessions.isEmpty() ? buildReferral(activeReferral) : null;
        PhysicalTherapyStatus status = deriveStatus(matchedUpcomingAppointments, totalCompleted, activeReferral);
        PhysicalTherapyReliefRating latestReliefRating =
                PhysicalTherapyHistoryAggregator.findLatestReliefRating(mergedCompleted.mergedSessions());
        List<PhysicalTherapyLocationSuggestion> suggestions = PhysicalTherapyHistoryAggregator.buildLocationSuggestions(
                matchedUpcomingAppointments,
                matchedCompletedAppointments,
                mergedCompleted.manualSessions(),
                classifiedAppointments.practitionerDirectory(),
                locationsById,
                classifier,
                window.clinicZone());

        log.debug(
                "Physical Therapy sessions pipeline completed: dataSource={}, status={}, upcoming={}, completedTotal={}, page1Count={}, suggestions={}",
                callContext.dataSource(),
                status,
                upcomingSessions.size(),
                totalCompleted,
                firstPage.sessions().size(),
                suggestions.size());

        return new PhysicalTherapySessions(
                status,
                upcomingSessions,
                firstPage,
                referral,
                latestReliefRating,
                suggestions,
                window.lookbackStartDate(),
                window.clinicToday());
    }

    /**
     * Loads a single stateless page of merged completed Physical Therapy sessions, fetching
     * {@code Location} resources strictly for the requested slice and never querying
     * {@code ServiceRequest} or building autocomplete suggestions.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId}, and
     * {@code callContext} must be resolved strictly from server-side session state. Non-positive
     * {@code requestedPage} values normalize to {@code 1}; pages past the final slice return an
     * empty page with {@code hasMore == false}.
     *
     * @param patientUuid server-resolved local {@code patients.id} UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param requestedPage 1-indexed page number (values {@code < 1} normalize to {@code 1})
     * @return stateless pure domain {@link PhysicalTherapyCompletedPage}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    @Observed(name = "spine.physical-therapy.load-completed-page")
    public PhysicalTherapyCompletedPage loadCompletedPage(
            UUID patientUuid, String fhirPatientId, FhirCallContext callContext, int requestedPage) {
        LookbackWindow window = currentLookbackWindow();
        int page = Math.max(1, requestedPage);
        int pageSize = physicalTherapyProperties.completedPageSize();

        ClassifiedCompletedPhysicalTherapyAppointments completedAppointments =
                loadClassifiedCompletedAppointmentsWithPractitioners(
                        fhirPatientId, callContext, window.lookbackStartDate());
        List<MergedCompletedPhysicalTherapySession> mergedCompletedSessions =
                loadMergedCompletedPhysicalTherapySessions(
                                patientUuid,
                                window.lookbackStartDate(),
                                completedAppointments.matchedCompletedAppointments(),
                                window.clinicZone())
                        .mergedSessions();

        int totalCompleted = mergedCompletedSessions.size();
        int startIndex = (page - 1) * pageSize;
        if (startIndex >= totalCompleted) {
            return new PhysicalTherapyCompletedPage(List.of(), page, 0, totalCompleted, false, page + 1);
        }

        int endIndex = Math.min(startIndex + pageSize, totalCompleted);
        List<MergedCompletedPhysicalTherapySession> slice = mergedCompletedSessions.subList(startIndex, endIndex);
        List<FhirAppointmentSummary> epicSliceAppointments = slice.stream()
                .filter(entry -> entry.epicAppointment() != null)
                .map(MergedCompletedPhysicalTherapySession::epicAppointment)
                .toList();
        Map<String, FhirLocationDetails> locationsById = epicSliceAppointments.isEmpty()
                ? Map.of()
                : appointmentLoader.fetchLocations(epicSliceAppointments, callContext);

        PhysicalTherapyCompletedPage pageResult = buildCompletedPage(
                slice,
                startIndex,
                endIndex,
                totalCompleted,
                page,
                completedAppointments.practitionerDirectory(),
                locationsById,
                window.clinicZone());

        log.debug(
                "Physical Therapy completed page pipeline completed: dataSource={}, page={}, sliceCount={}, remaining={}",
                callContext.dataSource(),
                page,
                pageResult.sessions().size(),
                pageResult.remainingCount());

        return pageResult;
    }

    /**
     * Persists a new manual Physical Therapy session in PostgreSQL, records
     * {@code PHYSICAL_THERAPY_SESSION_LOGGED} with allowlisted non-PHI details, and returns the
     * refreshed full {@link PhysicalTherapySessions} aggregate.
     *
     * <p>Invokes {@link #loadSessions(UUID, String, FhirCallContext)} directly on {@code this}
     * (bypassing the Spring AOP proxy), so this mutation emits a single
     * {@code spine.physical-therapy.create-manual-session} observation covering both persistence
     * and the aggregate refresh.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state. Must not run
     * inside an outer transaction spanning outbound FHIR calls.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param input validated manual session input
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PhysicalTherapySessions} aggregate
     * @throws PhysicalTherapySessionValidationException if {@code input} fails window or length
     *     validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the aggregate
     */
    @Observed(name = "spine.physical-therapy.create-manual-session")
    public PhysicalTherapySessions createManualSession(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            PhysicalTherapyManualSessionInput input,
            PhysicalTherapyAuditActor actor) {
        PhysicalTherapyManualSessionInput normalizedInput = validateAndNormalizeManualSessionInput(input);
        executeInWriteTransactionWithoutResult(() -> {
            PhysicalTherapyManualSessionEntity manualSession =
                    manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                            patientUuid,
                            normalizedInput.visitDate(),
                            normalizedInput.modality(),
                            normalizedInput.clinicName(),
                            normalizedInput.therapistName(),
                            normalizedInput.reliefRating()));

            recordAuditInTransaction(
                    AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED,
                    patientUuid,
                    actor,
                    Map.of(
                            "sessionId", manualSession.getId().toString(),
                            "reliefOutcome",
                                    normalizedInput.reliefRating().outcome().name(),
                            "sessionSource", PhysicalTherapySessionSource.MANUAL.name()));
        });

        return loadSessions(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Loads a single owned manual Physical Therapy session for inline editing.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid} must come from server-side session
     * state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param sessionId manual session UUID
     * @return owned {@link PhysicalTherapyManualSessionEntity}
     * @throws PhysicalTherapySessionNotFoundException if absent or owned by a different patient
     */
    public PhysicalTherapyManualSessionEntity loadManualSessionForEdit(UUID patientUuid, UUID sessionId) {
        return manualSessionRepository
                .findByIdAndPatientId(sessionId, patientUuid)
                .orElseThrow(
                        () -> new PhysicalTherapySessionNotFoundException("Manual Physical Therapy session not found"));
    }

    /**
     * Updates an owned manual Physical Therapy session in PostgreSQL, records
     * {@code PHYSICAL_THERAPY_SESSION_UPDATED}, and returns the refreshed full
     * {@link PhysicalTherapySessions} aggregate.
     *
     * <p>Invokes {@link #loadSessions(UUID, String, FhirCallContext)} directly on {@code this}
     * (bypassing the Spring AOP proxy), so this mutation emits a single
     * {@code spine.physical-therapy.update-manual-session} observation covering both persistence
     * and the aggregate refresh.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param sessionId manual session UUID
     * @param input validated replacement fields
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PhysicalTherapySessions} aggregate
     * @throws PhysicalTherapySessionNotFoundException if absent or owned by a different patient
     * @throws PhysicalTherapySessionValidationException if {@code input} fails window or length
     *     validation
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the aggregate
     */
    @Observed(name = "spine.physical-therapy.update-manual-session")
    public PhysicalTherapySessions updateManualSession(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID sessionId,
            PhysicalTherapyManualSessionInput input,
            PhysicalTherapyAuditActor actor) {
        executeInWriteTransactionWithoutResult(() -> {
            PhysicalTherapyManualSessionEntity manualSession = manualSessionRepository
                    .findLockedByIdAndPatientId(sessionId, patientUuid)
                    .orElseThrow(() ->
                            new PhysicalTherapySessionNotFoundException("Manual Physical Therapy session not found"));
            PhysicalTherapyManualSessionInput normalizedInput = validateAndNormalizeManualSessionInput(input);
            manualSession.update(normalizedInput);
            manualSessionRepository.saveAndFlush(manualSession);

            recordAuditInTransaction(
                    AuditEventType.PHYSICAL_THERAPY_SESSION_UPDATED,
                    patientUuid,
                    actor,
                    Map.of(
                            "sessionId", manualSession.getId().toString(),
                            "reliefOutcome",
                                    normalizedInput.reliefRating().outcome().name(),
                            "sessionSource", PhysicalTherapySessionSource.MANUAL.name()));
        });

        return loadSessions(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Hard-deletes an owned manual Physical Therapy session from PostgreSQL, commits
     * {@code PHYSICAL_THERAPY_SESSION_DELETED} to {@code audit_events}, and returns the refreshed
     * full {@link PhysicalTherapySessions} aggregate.
     *
     * <p>Invokes {@link #loadSessions(UUID, String, FhirCallContext)} directly on {@code this}
     * (bypassing the Spring AOP proxy), so this mutation emits a single
     * {@code spine.physical-therapy.delete-manual-session} observation covering both persistence
     * and the aggregate refresh.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param sessionId manual session UUID
     * @param actor server-side actor identity for {@code audit_events}
     * @return refreshed {@link PhysicalTherapySessions} aggregate
     * @throws PhysicalTherapySessionNotFoundException if absent or owned by a different patient
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails while refreshing the aggregate
     */
    @Observed(name = "spine.physical-therapy.delete-manual-session")
    public PhysicalTherapySessions deleteManualSession(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID sessionId,
            PhysicalTherapyAuditActor actor) {
        executeInWriteTransactionWithoutResult(() -> {
            PhysicalTherapyManualSessionEntity manualSession = manualSessionRepository
                    .findLockedByIdAndPatientId(sessionId, patientUuid)
                    .orElseThrow(() ->
                            new PhysicalTherapySessionNotFoundException("Manual Physical Therapy session not found"));
            manualSessionRepository.delete(manualSession);
            manualSessionRepository.flush();

            recordAuditInTransaction(
                    AuditEventType.PHYSICAL_THERAPY_SESSION_DELETED,
                    patientUuid,
                    actor,
                    Map.of(
                            "sessionId", manualSession.getId().toString(),
                            "sessionSource", PhysicalTherapySessionSource.MANUAL.name()));
        });

        return loadSessions(patientUuid, fhirPatientId, callContext);
    }

    /**
     * Updates the symptom relief rating on an owned manual Physical Therapy session, commits
     * {@code PHYSICAL_THERAPY_RELIEF_RATED}, and recomputes the card's visit number and
     * latest-rated relief across the merged lookback window.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param sessionId manual session UUID
     * @param rating validated symptom relief rating
     * @param actor server-side actor identity for {@code audit_events}
     * @return updated card model plus recomputed latest-rated relief summary
     * @throws PhysicalTherapySessionNotFoundException if absent or owned by a different patient
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails while recomputing merged stats
     */
    @Observed(name = "spine.physical-therapy.rate-manual-session")
    public PhysicalTherapyRatingUpdateResult rateManualSession(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            UUID sessionId,
            PhysicalTherapyReliefRating rating,
            PhysicalTherapyAuditActor actor) {
        // Verify ownership before calling FHIR, then re-lock inside a short DB transaction after
        // FHIR completes so a concurrent delete during the FHIR round-trip is never resurrected.
        loadManualSessionForEdit(patientUuid, sessionId);
        LookbackWindow window = currentLookbackWindow();

        // Read Epic completed appointments first so upstream FHIR outages fail cleanly before mutating.
        ClassifiedCompletedPhysicalTherapyAppointments completedAppointments =
                loadClassifiedCompletedAppointmentsWithPractitioners(
                        fhirPatientId, callContext, window.lookbackStartDate());

        PhysicalTherapyManualSessionEntity savedSession = executeInWriteTransaction(() -> {
            PhysicalTherapyManualSessionEntity lockedSession = manualSessionRepository
                    .findLockedByIdAndPatientId(sessionId, patientUuid)
                    .orElseThrow(() ->
                            new PhysicalTherapySessionNotFoundException("Manual Physical Therapy session not found"));
            lockedSession.updateRelief(rating);
            PhysicalTherapyManualSessionEntity updated = manualSessionRepository.saveAndFlush(lockedSession);

            recordAuditInTransaction(
                    AuditEventType.PHYSICAL_THERAPY_RELIEF_RATED,
                    patientUuid,
                    actor,
                    Map.of(
                            "sessionId", updated.getId().toString(),
                            "reliefOutcome", rating.outcome().name(),
                            "sessionSource", PhysicalTherapySessionSource.MANUAL.name()));
            return updated;
        });

        List<MergedCompletedPhysicalTherapySession> mergedCompletedSessions =
                loadMergedCompletedPhysicalTherapySessions(
                                patientUuid,
                                window.lookbackStartDate(),
                                completedAppointments.matchedCompletedAppointments(),
                                window.clinicZone())
                        .mergedSessions();
        Integer visitNumber = PhysicalTherapyHistoryAggregator.findVisitNumber(
                mergedCompletedSessions,
                PhysicalTherapySessionSource.MANUAL,
                savedSession.getId().toString());
        PhysicalTherapySession updatedSession = buildManualSession(savedSession, visitNumber, window.clinicZone());
        return new PhysicalTherapyRatingUpdateResult(
                updatedSession,
                PhysicalTherapyHistoryAggregator.findLatestReliefRating(mergedCompletedSessions),
                mergedCompletedSessions.size());
    }

    /**
     * Verifies via live FHIR R4 that {@code fhirAppointmentId} belongs to the authenticated
     * patient's matched {@code fulfilled} Physical Therapy appointments within the lookback window,
     * upserts the relief-only rating in {@code physical_therapy_epic_session_ratings}, records
     * {@code PHYSICAL_THERAPY_RELIEF_RATED}, and returns the refreshed card model plus recomputed
     * latest-rated relief summary.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code callContext}, and {@code actor} must come from server-side session state.
     *
     * @param patientUuid owning local {@code patients.id} surrogate UUID
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param fhirAppointmentId candidate Epic FHIR {@code Appointment.id}
     * @param rating validated symptom relief rating
     * @param actor server-side actor identity for {@code audit_events}
     * @return updated Epic card model plus recomputed latest-rated relief summary
     * @throws PhysicalTherapySessionNotFoundException if {@code fhirAppointmentId} fails format
     *     validation or is not one of the patient's matched {@code fulfilled} Physical Therapy
     *     appointments in the lookback window
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails during ownership verification
     */
    @Observed(name = "spine.physical-therapy.rate-epic-session")
    public PhysicalTherapyRatingUpdateResult rateEpicSession(
            UUID patientUuid,
            String fhirPatientId,
            FhirCallContext callContext,
            String fhirAppointmentId,
            PhysicalTherapyReliefRating rating,
            PhysicalTherapyAuditActor actor) {
        if (!isValidFhirAppointmentId(fhirAppointmentId)) {
            throw new PhysicalTherapySessionNotFoundException("Invalid FHIR appointment identifier");
        }

        LookbackWindow window = currentLookbackWindow();
        ClassifiedCompletedPhysicalTherapyAppointments completedAppointments =
                loadClassifiedCompletedAppointmentsWithPractitioners(
                        fhirPatientId, callContext, window.lookbackStartDate());

        FhirAppointmentSummary targetAppointment = completedAppointments.matchedCompletedAppointments().stream()
                .filter(appointment -> fhirAppointmentId.equals(appointment.fhirId()))
                .findFirst()
                .orElseThrow(() -> new PhysicalTherapySessionNotFoundException(
                        "Epic Physical Therapy appointment not found for patient"));

        Map<String, FhirLocationDetails> locationsById =
                appointmentLoader.fetchLocations(List.of(targetAppointment), callContext);
        if (!isPhysicalTherapyAppointment(
                targetAppointment,
                completedAppointments.practitionerDirectory(),
                FhirAppointments.locationFor(targetAppointment, locationsById))) {
            throw new PhysicalTherapySessionNotFoundException("Epic appointment excluded from Physical Therapy");
        }

        executeInWriteTransactionWithoutResult(() -> {
            PhysicalTherapyEpicSessionRatingEntity ratingEntity = epicSessionRatingRepository
                    .findLockedByPatientIdAndFhirAppointmentId(patientUuid, fhirAppointmentId)
                    .map(existing -> {
                        existing.updateRelief(rating);
                        return existing;
                    })
                    .orElseGet(
                            () -> new PhysicalTherapyEpicSessionRatingEntity(patientUuid, fhirAppointmentId, rating));
            epicSessionRatingRepository.saveAndFlush(ratingEntity);

            recordAuditInTransaction(
                    AuditEventType.PHYSICAL_THERAPY_RELIEF_RATED,
                    patientUuid,
                    actor,
                    Map.of(
                            "fhirAppointmentId", fhirAppointmentId,
                            "reliefOutcome", rating.outcome().name(),
                            "sessionSource", PhysicalTherapySessionSource.EPIC.name()));
        });

        List<MergedCompletedPhysicalTherapySession> mergedCompletedSessions =
                loadMergedCompletedPhysicalTherapySessions(
                                patientUuid,
                                window.lookbackStartDate(),
                                completedAppointments.matchedCompletedAppointments(),
                                window.clinicZone())
                        .mergedSessions();
        Integer visitNumber = PhysicalTherapyHistoryAggregator.findVisitNumber(
                mergedCompletedSessions, PhysicalTherapySessionSource.EPIC, fhirAppointmentId);
        PhysicalTherapySession updatedSession = buildEpicSession(
                targetAppointment,
                visitNumber,
                true,
                rating,
                completedAppointments.practitionerDirectory(),
                locationsById,
                window.clinicZone());
        return new PhysicalTherapyRatingUpdateResult(
                updatedSession,
                PhysicalTherapyHistoryAggregator.findLatestReliefRating(mergedCompletedSessions),
                mergedCompletedSessions.size());
    }

    private LookbackWindow currentLookbackWindow() {
        Instant evaluatedAt = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(evaluatedAt, clinicZone);
        return new LookbackWindow(
                evaluatedAt, clinicZone, clinicToday, clinicToday.minusDays(physicalTherapyProperties.lookbackDays()));
    }

    private void executeInWriteTransactionWithoutResult(Runnable action) {
        if (transactionTemplate == null) {
            action.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> action.run());
    }

    private <T> T executeInWriteTransaction(Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        T result = transactionTemplate.execute(status -> action.get());
        if (result == null) {
            throw new IllegalStateException("Write transaction returned null");
        }
        return result;
    }

    private void recordAuditInTransaction(
            AuditEventType eventType, UUID patientUuid, PhysicalTherapyAuditActor actor, Map<String, Object> details) {
        auditService.recordInCurrentTransaction(
                eventType,
                actor.issuer(),
                actor.subject(),
                actor.fhirUser(),
                actor.role(),
                patientUuid,
                actor.remoteIp(),
                details);
    }

    private PhysicalTherapyManualSessionInput validateAndNormalizeManualSessionInput(
            PhysicalTherapyManualSessionInput input) {
        LookbackWindow window = currentLookbackWindow();
        if (input.visitDate().isAfter(window.clinicToday())) {
            throw new PhysicalTherapySessionValidationException("visitDate", "Visit date cannot be in the future.");
        }
        if (input.visitDate().isBefore(window.lookbackStartDate())) {
            throw new PhysicalTherapySessionValidationException(
                    "visitDate",
                    "Visit date must be within the last " + physicalTherapyProperties.lookbackDays() + " days.");
        }
        String clinicName = input.clinicName().trim();
        if (clinicName.isEmpty()) {
            throw new PhysicalTherapySessionValidationException("clinicName", "PT clinic or location is required.");
        }
        if (clinicName.length() > PhysicalTherapyManualSessionInput.MAX_CLINIC_LENGTH) {
            throw new PhysicalTherapySessionValidationException(
                    "clinicName",
                    "PT clinic or location must be "
                            + PhysicalTherapyManualSessionInput.MAX_CLINIC_LENGTH
                            + " characters or fewer.");
        }
        String therapistName = FhirAppointments.blankToNull(
                input.therapistName() != null ? input.therapistName().trim() : null);
        if (therapistName != null && therapistName.length() > PhysicalTherapyManualSessionInput.MAX_THERAPIST_LENGTH) {
            throw new PhysicalTherapySessionValidationException(
                    "therapistName",
                    "Therapist name must be "
                            + PhysicalTherapyManualSessionInput.MAX_THERAPIST_LENGTH
                            + " characters or fewer.");
        }
        return new PhysicalTherapyManualSessionInput(
                input.visitDate(), input.modality(), clinicName, therapistName, input.reliefRating());
    }

    private List<FhirAppointmentSummary> fetchAppointmentsInLookbackWindow(
            String fhirPatientId, FhirCallContext callContext, LocalDate lookbackStartDate) {
        return appointmentLoader.fetchAppointments(
                fhirPatientId, callContext, "appointment", APPOINTMENT_QUERY_STATUSES, lookbackStartDate);
    }

    private ClassifiedPhysicalTherapyAppointments loadClassifiedAppointmentsWithPractitioners(
            String fhirPatientId, FhirCallContext callContext, LocalDate lookbackStartDate, Instant evaluatedAt) {
        List<FhirAppointmentSummary> allAppointments =
                fetchAppointmentsInLookbackWindow(fhirPatientId, callContext, lookbackStartDate);

        List<FhirAppointmentSummary> upcomingCandidates =
                FhirAppointments.filterAndSortUpcoming(allAppointments, evaluatedAt);
        List<FhirAppointmentSummary> completedCandidates =
                FhirAppointments.filterAndSortFulfilledDescending(allAppointments);

        List<FhirAppointmentSummary> candidateAppointments =
                Stream.concat(upcomingCandidates.stream(), completedCandidates.stream())
                        .toList();
        PractitionerDirectory practitionerDirectory =
                appointmentLoader.fetchPractitioners(candidateAppointments, callContext);

        List<FhirAppointmentSummary> matchedUpcomingAppointments = upcomingCandidates.stream()
                .filter(appointment -> isPhysicalTherapyAppointment(appointment, practitionerDirectory, null))
                .toList();
        List<FhirAppointmentSummary> matchedCompletedAppointments = completedCandidates.stream()
                .filter(appointment -> isPhysicalTherapyAppointment(appointment, practitionerDirectory, null))
                .toList();

        return new ClassifiedPhysicalTherapyAppointments(
                matchedUpcomingAppointments, matchedCompletedAppointments, practitionerDirectory);
    }

    private ClassifiedCompletedPhysicalTherapyAppointments loadClassifiedCompletedAppointmentsWithPractitioners(
            String fhirPatientId, FhirCallContext callContext, LocalDate lookbackStartDate) {
        List<FhirAppointmentSummary> allAppointments =
                fetchAppointmentsInLookbackWindow(fhirPatientId, callContext, lookbackStartDate);
        List<FhirAppointmentSummary> completedCandidates =
                FhirAppointments.filterAndSortFulfilledDescending(allAppointments);
        PractitionerDirectory practitionerDirectory =
                appointmentLoader.fetchPractitioners(completedCandidates, callContext);
        List<FhirAppointmentSummary> matchedCompletedAppointments = completedCandidates.stream()
                .filter(appointment -> isPhysicalTherapyAppointment(appointment, practitionerDirectory, null))
                .toList();
        return new ClassifiedCompletedPhysicalTherapyAppointments(matchedCompletedAppointments, practitionerDirectory);
    }

    private MergedCompletedPhysicalTherapySessions loadMergedCompletedPhysicalTherapySessions(
            UUID patientUuid,
            LocalDate lookbackStartDate,
            List<FhirAppointmentSummary> matchedCompletedAppointments,
            ZoneId clinicZone) {
        List<PhysicalTherapyManualSessionEntity> manualSessions =
                manualSessionRepository.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        patientUuid, lookbackStartDate);
        Map<String, PhysicalTherapyReliefRating> epicRatingsByAppointmentId =
                loadEpicRatingsByAppointmentId(patientUuid);
        List<MergedCompletedPhysicalTherapySession> mergedSessions =
                PhysicalTherapyHistoryAggregator.mergeAndSortCompleted(
                        matchedCompletedAppointments, epicRatingsByAppointmentId, manualSessions, clinicZone);
        return new MergedCompletedPhysicalTherapySessions(mergedSessions, manualSessions);
    }

    private @Nullable FhirReferralSummary loadActiveReferralIfNoUpcoming(
            List<FhirAppointmentSummary> matchedUpcomingAppointments,
            String fhirPatientId,
            FhirCallContext callContext) {
        if (!matchedUpcomingAppointments.isEmpty()) {
            return null;
        }
        return FhirAppointments.selectNewestActiveReferral(
                appointmentLoader.fetchActiveReferrals(fhirPatientId, callContext),
                classifier::isPhysicalTherapyReferral);
    }

    private Map<String, PhysicalTherapyReliefRating> loadEpicRatingsByAppointmentId(UUID patientUuid) {
        List<PhysicalTherapyEpicSessionRatingEntity> ratingEntities =
                epicSessionRatingRepository.findByPatientId(patientUuid);
        if (ratingEntities.isEmpty()) {
            return Map.of();
        }
        Map<String, PhysicalTherapyReliefRating> ratingsByAppointmentId = new LinkedHashMap<>(ratingEntities.size());
        for (PhysicalTherapyEpicSessionRatingEntity ratingEntity : ratingEntities) {
            ratingsByAppointmentId.put(ratingEntity.getFhirAppointmentId(), ratingEntity.toReliefRating());
        }
        return Map.copyOf(ratingsByAppointmentId);
    }

    private boolean isPhysicalTherapyAppointment(
            FhirAppointmentSummary appointment,
            PractitionerDirectory practitionerDirectory,
            @Nullable FhirLocationDetails location) {
        return classifier.isPhysicalTherapyAppointment(
                appointment,
                practitionerDirectory.practitionerFor(appointment),
                practitionerDirectory.rolesFor(appointment),
                location);
    }

    private List<PhysicalTherapySession> buildUpcomingSessions(
            List<FhirAppointmentSummary> matchedUpcomingAppointments,
            PractitionerDirectory practitionerDirectory,
            Map<String, FhirLocationDetails> locationsById,
            ZoneId clinicZone) {
        List<PhysicalTherapySession> sessions = new ArrayList<>(matchedUpcomingAppointments.size());
        for (FhirAppointmentSummary appointment : matchedUpcomingAppointments) {
            sessions.add(
                    buildEpicSession(appointment, null, false, null, practitionerDirectory, locationsById, clinicZone));
        }
        return List.copyOf(sessions);
    }

    private PhysicalTherapyCompletedPage buildCompletedPage(
            List<MergedCompletedPhysicalTherapySession> slice,
            int startIndex,
            int endIndex,
            int totalCompleted,
            int page,
            PractitionerDirectory practitionerDirectory,
            Map<String, FhirLocationDetails> locationsById,
            ZoneId clinicZone) {
        List<PhysicalTherapySession> sessions = new ArrayList<>(slice.size());
        for (int i = 0; i < slice.size(); i++) {
            MergedCompletedPhysicalTherapySession entry = slice.get(i);
            int visitNumber = totalCompleted - (startIndex + i);
            if (entry.epicAppointment() != null) {
                FhirAppointmentSummary appointment = entry.epicAppointment();
                FhirLocationDetails location = FhirAppointments.locationFor(appointment, locationsById);
                if (!isPhysicalTherapyAppointment(appointment, practitionerDirectory, location)) {
                    continue;
                }
                sessions.add(buildEpicSession(
                        appointment,
                        visitNumber,
                        true,
                        entry.reliefRating(),
                        practitionerDirectory,
                        locationsById,
                        clinicZone));
            } else if (entry.manualEntity() != null) {
                sessions.add(buildManualSession(entry.manualEntity(), visitNumber, clinicZone));
            }
        }
        int remaining = Math.max(0, totalCompleted - endIndex);
        return new PhysicalTherapyCompletedPage(sessions, page, remaining, totalCompleted, remaining > 0, page + 1);
    }

    private PhysicalTherapySession buildEpicSession(
            FhirAppointmentSummary appointment,
            @Nullable Integer visitNumber,
            boolean completed,
            @Nullable PhysicalTherapyReliefRating reliefRating,
            PractitionerDirectory practitionerDirectory,
            Map<String, FhirLocationDetails> locationsById,
            ZoneId clinicZone) {
        FhirPractitionerDetails practitioner = practitionerDirectory.practitionerFor(appointment);
        List<FhirPractitionerRoleDetails> roles = practitionerDirectory.rolesFor(appointment);
        FhirLocationDetails location = FhirAppointments.locationFor(appointment, locationsById);

        Instant start = FhirAppointments.requireStart(appointment);
        LocalDate visitDate = LocalDate.ofInstant(start, clinicZone);
        String clinicianName = FhirAppointments.resolveClinicianName(appointment, practitioner, DEFAULT_CLINICIAN_TEAM);
        String roleOrSpecialty = FhirAppointments.resolveRoleOrSpecialty(
                appointment, roles, classifier::matchesPhysicalTherapySpecialtyLabel);
        String clinicName = FhirAppointments.resolveClinicName(appointment, location);
        boolean telehealth = classifier.isTelehealthVisit(appointment, location);
        String streetAddress = location != null ? FhirAppointments.blankToNull(location.streetAddress()) : null;
        String formattedAddress = location != null ? FhirAppointments.blankToNull(location.formattedAddress()) : null;
        String clinicPhone = location != null ? FhirAppointments.blankToNull(location.phone()) : null;
        String visitSummary = FhirAppointments.firstNonBlank(appointment.description(), appointment.appointmentType());

        return new PhysicalTherapySession(
                PhysicalTherapySessionSource.EPIC,
                null,
                appointment.fhirId(),
                appointment.status(),
                visitNumber,
                completed,
                visitDate,
                start,
                appointment.end(),
                null,
                clinicianName,
                roleOrSpecialty,
                clinicName,
                streetAddress,
                formattedAddress,
                clinicPhone,
                visitSummary,
                telehealth,
                reliefRating);
    }

    private static PhysicalTherapySession buildManualSession(
            PhysicalTherapyManualSessionEntity manualSession, @Nullable Integer visitNumber, ZoneId clinicZone) {
        LocalDate visitDate = manualSession.getVisitDate();
        Instant start = visitDate.atStartOfDay(clinicZone).toInstant();
        return new PhysicalTherapySession(
                PhysicalTherapySessionSource.MANUAL,
                manualSession.getId(),
                null,
                "manual",
                visitNumber,
                true,
                visitDate,
                start,
                null,
                manualSession.getModality(),
                FhirAppointments.blankToNull(manualSession.getTherapistName()),
                null,
                manualSession.getClinicName(),
                null,
                null,
                null,
                manualSession.getModality().displayLabel(),
                false,
                manualSession.toReliefRating());
    }

    private static PhysicalTherapyReferral buildReferral(FhirReferralSummary referral) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = FhirAppointments.firstNonBlank(codeText, referral.reasonText());
        return new PhysicalTherapyReferral(
                referral.fhirId(), referral.requesterDisplay(), targetDisplay, description, referral.authoredOn());
    }

    private static PhysicalTherapyStatus deriveStatus(
            List<FhirAppointmentSummary> matchedUpcomingAppointments,
            int completedCount,
            @Nullable FhirReferralSummary activeReferral) {
        if (!matchedUpcomingAppointments.isEmpty() && completedCount > 0) {
            return PhysicalTherapyStatus.UPCOMING_AND_COMPLETED;
        }
        if (!matchedUpcomingAppointments.isEmpty()) {
            return PhysicalTherapyStatus.UPCOMING_ONLY;
        }
        if (activeReferral != null) {
            return PhysicalTherapyStatus.REFERRAL_ACTIVE;
        }
        if (completedCount > 0) {
            return PhysicalTherapyStatus.COMPLETED_ONLY;
        }
        return PhysicalTherapyStatus.NO_RECORDS;
    }

    private record LookbackWindow(
            Instant evaluatedAt, ZoneId clinicZone, LocalDate clinicToday, LocalDate lookbackStartDate) {}

    private record ClassifiedPhysicalTherapyAppointments(
            List<FhirAppointmentSummary> matchedUpcomingAppointments,
            List<FhirAppointmentSummary> matchedCompletedAppointments,
            PractitionerDirectory practitionerDirectory) {}

    private record ClassifiedCompletedPhysicalTherapyAppointments(
            List<FhirAppointmentSummary> matchedCompletedAppointments, PractitionerDirectory practitionerDirectory) {}

    private record MergedCompletedPhysicalTherapySessions(
            List<MergedCompletedPhysicalTherapySession> mergedSessions,
            List<PhysicalTherapyManualSessionEntity> manualSessions) {}
}
