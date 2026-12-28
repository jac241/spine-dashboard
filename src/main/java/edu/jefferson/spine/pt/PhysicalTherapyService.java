package edu.jefferson.spine.pt;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates read-only concurrent Physical Therapy FHIR R4 appointment, practitioner, location, and
 * referral reads via {@link FhirAppointmentLoader} and {@link FhirCallScope} with a configurable
 * lookback window (default {@code 180} days), stateless completed-session pagination, slice-scoped
 * {@code Location} reads, and conditional {@code ServiceRequest} fallback, returning pure domain
 * records free of UI formatting or badge copy.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through {@link FhirAppointmentLoader}
 * routed by {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the
 * seeded loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}). Queries only Phase 1 read-only resources ({@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, {@code Location}, {@code ServiceRequest}). Never
 * queries {@code Encounter} or {@code Procedure}, performs zero local database writes, and emits
 * zero fabricated clinical percentages. Presentation formatting lives in
 * {@code edu.jefferson.spine.web.presenter}.
 */
@Service
public class PhysicalTherapyService {

    private static final Logger log = LoggerFactory.getLogger(PhysicalTherapyService.class);
    private static final List<String> PT_QUERY_STATUSES = List.of("booked", "arrived", "checked-in", "fulfilled");
    private static final String DEFAULT_CLINICIAN_TEAM = "Physical Therapy Team";

    private final FhirAppointmentLoader appointmentLoader;
    private final PtVisitClassifier classifier;
    private final PhysicalTherapyProperties ptProperties;
    private final OutpatientProperties outpatientProperties;
    private final Clock clock;

    /**
     * Creates the Physical Therapy orchestration service.
     *
     * @param appointmentLoader shared concurrent FHIR R4 appointment batch loader
     * @param classifier configurable outpatient PT classifier with higher-precedence exclusions
     * @param ptProperties PT lookback window, page size, and classification config
     * @param outpatientProperties shared outpatient clinic timezone configuration for query dates
     * @param clock injectable UTC clock for deterministic cutoff evaluation
     */
    public PhysicalTherapyService(
            FhirAppointmentLoader appointmentLoader,
            PtVisitClassifier classifier,
            PhysicalTherapyProperties ptProperties,
            OutpatientProperties outpatientProperties,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.ptProperties = ptProperties;
        this.outpatientProperties = outpatientProperties;
        this.clock = clock;
    }

    /**
     * Loads the compact pure-domain PT summary backing the {@code #pt-summary} HTMX card.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must be
     * resolved strictly from server-side session state (never client request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link PtSummary}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtSummary loadSummary(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());

        long totalStart = System.nanoTime();
        ClassifiedPtAppointments classified = loadClassifiedAppointments(fhirPatientId, callContext, fromDate, now);

        List<FhirAppointmentSummary> matchedUpcoming = classified.matchedUpcoming();
        Map<String, FhirLocationDetails> locations = Map.of();
        if (!matchedUpcoming.isEmpty()) {
            FhirAppointmentSummary firstUpcoming = matchedUpcoming.getFirst();
            locations = appointmentLoader.fetchLocations(List.of(firstUpcoming), callContext);
            if (!isPtMatch(
                    firstUpcoming,
                    classified.practitioners(),
                    FhirAppointments.locationFor(firstUpcoming, locations))) {
                matchedUpcoming = matchedUpcoming.subList(1, matchedUpcoming.size());
            }
        }

        FhirReferralSummary activeReferral = null;
        if (matchedUpcoming.isEmpty()) {
            activeReferral = FhirAppointments.selectNewestActiveReferral(
                    appointmentLoader.fetchActiveReferrals(fhirPatientId, callContext), classifier::isPtReferral);
        }

        PtStatus status =
                deriveStatus(matchedUpcoming, classified.matchedCompleted().size(), activeReferral);
        Instant nextVisitAt =
                matchedUpcoming.isEmpty() ? null : FhirAppointments.requireStart(matchedUpcoming.getFirst());
        String primaryClinicName = matchedUpcoming.isEmpty()
                ? null
                : FhirAppointments.resolveClinicName(
                        matchedUpcoming.getFirst(),
                        FhirAppointments.locationFor(matchedUpcoming.getFirst(), locations));
        Instant latestCompletedAt = classified.matchedCompleted().isEmpty()
                ? null
                : FhirAppointments.requireStart(classified.matchedCompleted().getFirst());
        PtReferral referral =
                activeReferral != null && matchedUpcoming.isEmpty() ? buildReferral(activeReferral) : null;

        log.debug(
                "PT summary pipeline completed: dataSource={}, status={}, upcoming={}, completed={}, referral={}, totalMs={}",
                callContext.dataSource(),
                status,
                matchedUpcoming.size(),
                classified.matchedCompleted().size(),
                referral != null,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

        return new PtSummary(
                status,
                nextVisitAt,
                primaryClinicName,
                matchedUpcoming.size(),
                classified.matchedCompleted().size(),
                latestCompletedAt,
                referral);
    }

    /**
     * Loads the patient's upcoming PT visits, page 1 of completed sessions, and conditional active
     * PT referral fallback as pure domain records.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must be
     * resolved strictly from server-side session state (never client request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link PtSessions}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtSessions loadSessions(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());

        long totalStart = System.nanoTime();
        ClassifiedPtAppointments classified = loadClassifiedAppointments(fhirPatientId, callContext, fromDate, now);

        int pageSize = ptProperties.completedPageSize();
        int totalCompleted = classified.matchedCompleted().size();
        int firstSliceEnd = Math.min(pageSize, totalCompleted);
        List<FhirAppointmentSummary> completedSlice =
                classified.matchedCompleted().subList(0, firstSliceEnd);

        List<FhirAppointmentSummary> locationTargets =
                new ArrayList<>(classified.matchedUpcoming().size() + completedSlice.size());
        locationTargets.addAll(classified.matchedUpcoming());
        locationTargets.addAll(completedSlice);
        Map<String, FhirLocationDetails> locations = appointmentLoader.fetchLocations(locationTargets, callContext);

        List<FhirAppointmentSummary> matchedUpcoming = classified.matchedUpcoming().stream()
                .filter(appt ->
                        isPtMatch(appt, classified.practitioners(), FhirAppointments.locationFor(appt, locations)))
                .toList();

        FhirReferralSummary activeReferral = null;
        if (matchedUpcoming.isEmpty()) {
            activeReferral = FhirAppointments.selectNewestActiveReferral(
                    appointmentLoader.fetchActiveReferrals(fhirPatientId, callContext), classifier::isPtReferral);
        }

        List<PtSession> upcomingSessions =
                buildUpcomingSessions(matchedUpcoming, classified.practitioners(), locations);
        PtCompletedPage firstPage = buildCompletedPage(
                completedSlice, 0, firstSliceEnd, totalCompleted, 1, classified.practitioners(), locations);
        PtReferral referral =
                activeReferral != null && upcomingSessions.isEmpty() ? buildReferral(activeReferral) : null;
        PtStatus status = deriveStatus(matchedUpcoming, totalCompleted, activeReferral);

        log.debug(
                "PT sessions pipeline completed: dataSource={}, status={}, upcoming={}, completedTotal={}, page1Count={}, referral={}, totalMs={}",
                callContext.dataSource(),
                status,
                upcomingSessions.size(),
                totalCompleted,
                firstPage.sessions().size(),
                referral != null,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

        return new PtSessions(status, upcomingSessions, firstPage, referral);
    }

    /**
     * Loads a single stateless page of completed ({@code fulfilled}) Physical Therapy sessions,
     * fetching {@code Location} resources strictly for the requested slice and never querying
     * {@code ServiceRequest}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must be
     * resolved strictly from server-side session state. Non-positive {@code requestedPage} values
     * normalize to {@code 1}; pages past the final slice return an empty page with
     * {@code hasMore == false}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param requestedPage 1-indexed page number (values {@code < 1} normalize to {@code 1})
     * @return stateless pure domain {@link PtCompletedPage}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtCompletedPage loadCompletedPage(String fhirPatientId, FhirCallContext callContext, int requestedPage) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());
        int page = Math.max(1, requestedPage);
        int pageSize = ptProperties.completedPageSize();

        long totalStart = System.nanoTime();
        List<FhirAppointmentSummary> allAppointments = fetchWindowAppointments(fhirPatientId, callContext, fromDate);
        List<FhirAppointmentSummary> completedCandidates =
                FhirAppointments.filterAndSortFulfilledDescending(allAppointments);
        PractitionerDirectory practitioners = appointmentLoader.fetchPractitioners(completedCandidates, callContext);
        List<FhirAppointmentSummary> matchedCompleted = completedCandidates.stream()
                .filter(appt -> isPtMatch(appt, practitioners, null))
                .toList();

        int totalCompleted = matchedCompleted.size();
        int startIndex = (page - 1) * pageSize;
        if (startIndex >= totalCompleted) {
            return new PtCompletedPage(List.of(), page, 0, totalCompleted, false, page + 1);
        }

        int endIndex = Math.min(startIndex + pageSize, totalCompleted);
        List<FhirAppointmentSummary> slice = matchedCompleted.subList(startIndex, endIndex);
        Map<String, FhirLocationDetails> locations = appointmentLoader.fetchLocations(slice, callContext);

        PtCompletedPage pageResult =
                buildCompletedPage(slice, startIndex, endIndex, totalCompleted, page, practitioners, locations);

        log.debug(
                "PT completed page pipeline completed: dataSource={}, page={}, sliceCount={}, remaining={}, totalMs={}",
                callContext.dataSource(),
                page,
                pageResult.sessions().size(),
                pageResult.remainingCount(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

        return pageResult;
    }

    private List<FhirAppointmentSummary> fetchWindowAppointments(
            String fhirPatientId, FhirCallContext callContext, LocalDate fromDate) {
        return appointmentLoader.fetchAppointments(
                fhirPatientId, callContext, "appointment", PT_QUERY_STATUSES, fromDate);
    }

    private ClassifiedPtAppointments loadClassifiedAppointments(
            String fhirPatientId, FhirCallContext callContext, LocalDate fromDate, Instant now) {
        List<FhirAppointmentSummary> allAppointments = fetchWindowAppointments(fhirPatientId, callContext, fromDate);

        List<FhirAppointmentSummary> upcomingCandidates = FhirAppointments.filterAndSortUpcoming(allAppointments, now);
        List<FhirAppointmentSummary> completedCandidates =
                FhirAppointments.filterAndSortFulfilledDescending(allAppointments);

        List<FhirAppointmentSummary> candidateAppointments =
                Stream.concat(upcomingCandidates.stream(), completedCandidates.stream())
                        .toList();
        PractitionerDirectory practitioners = appointmentLoader.fetchPractitioners(candidateAppointments, callContext);

        List<FhirAppointmentSummary> matchedUpcoming = upcomingCandidates.stream()
                .filter(appt -> isPtMatch(appt, practitioners, null))
                .toList();
        List<FhirAppointmentSummary> matchedCompleted = completedCandidates.stream()
                .filter(appt -> isPtMatch(appt, practitioners, null))
                .toList();

        return new ClassifiedPtAppointments(matchedUpcoming, matchedCompleted, practitioners);
    }

    private boolean isPtMatch(
            FhirAppointmentSummary appt, PractitionerDirectory practitioners, @Nullable FhirLocationDetails location) {
        return classifier.isPtAppointment(
                appt, practitioners.practitionerFor(appt), practitioners.rolesFor(appt), location);
    }

    private List<PtSession> buildUpcomingSessions(
            List<FhirAppointmentSummary> matchedUpcoming,
            PractitionerDirectory practitioners,
            Map<String, FhirLocationDetails> locations) {
        List<PtSession> sessions = new ArrayList<>(matchedUpcoming.size());
        for (FhirAppointmentSummary appt : matchedUpcoming) {
            sessions.add(buildSession(appt, null, false, practitioners, locations));
        }
        return List.copyOf(sessions);
    }

    private PtCompletedPage buildCompletedPage(
            List<FhirAppointmentSummary> slice,
            int startIndex,
            int endIndex,
            int totalCompleted,
            int page,
            PractitionerDirectory practitioners,
            Map<String, FhirLocationDetails> locations) {
        List<PtSession> sessions = new ArrayList<>(slice.size());
        for (int i = 0; i < slice.size(); i++) {
            FhirAppointmentSummary appt = slice.get(i);
            FhirLocationDetails location = FhirAppointments.locationFor(appt, locations);
            if (!isPtMatch(appt, practitioners, location)) {
                continue;
            }
            int visitNumber = totalCompleted - (startIndex + i);
            sessions.add(buildSession(appt, visitNumber, true, practitioners, locations));
        }
        int remaining = Math.max(0, totalCompleted - endIndex);
        return new PtCompletedPage(sessions, page, remaining, totalCompleted, remaining > 0, page + 1);
    }

    private PtSession buildSession(
            FhirAppointmentSummary appt,
            @Nullable Integer visitNumber,
            boolean completed,
            PractitionerDirectory practitioners,
            Map<String, FhirLocationDetails> locations) {
        FhirPractitionerDetails prac = practitioners.practitionerFor(appt);
        List<FhirPractitionerRoleDetails> roles = practitioners.rolesFor(appt);
        FhirLocationDetails location = FhirAppointments.locationFor(appt, locations);

        String clinicianName = FhirAppointments.resolveClinicianName(appt, prac, DEFAULT_CLINICIAN_TEAM);
        String roleOrSpecialty =
                FhirAppointments.resolveRoleOrSpecialty(appt, roles, classifier::matchesPtSpecialtyLabel);
        String clinicName = FhirAppointments.resolveClinicName(appt, location);
        boolean telehealth = classifier.isTelehealthVisit(appt, location);
        String streetAddress = location != null ? FhirAppointments.blankToNull(location.streetAddress()) : null;
        String formattedAddress = location != null ? FhirAppointments.blankToNull(location.formattedAddress()) : null;
        String clinicPhone = location != null ? FhirAppointments.blankToNull(location.phone()) : null;
        String visitSummary = FhirAppointments.firstNonBlank(appt.description(), appt.appointmentType());

        return new PtSession(
                appt.fhirId(),
                appt.status(),
                visitNumber,
                completed,
                FhirAppointments.requireStart(appt),
                appt.end(),
                clinicianName,
                roleOrSpecialty,
                clinicName,
                streetAddress,
                formattedAddress,
                clinicPhone,
                visitSummary,
                telehealth);
    }

    private static PtReferral buildReferral(FhirReferralSummary referral) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = FhirAppointments.firstNonBlank(codeText, referral.reasonText());
        return new PtReferral(
                referral.fhirId(), referral.requesterDisplay(), targetDisplay, description, referral.authoredOn());
    }

    private static PtStatus deriveStatus(
            List<FhirAppointmentSummary> matchedUpcoming,
            int completedCount,
            @Nullable FhirReferralSummary activeReferral) {
        if (!matchedUpcoming.isEmpty() && completedCount > 0) {
            return PtStatus.UPCOMING_AND_COMPLETED;
        }
        if (!matchedUpcoming.isEmpty()) {
            return PtStatus.UPCOMING_ONLY;
        }
        if (activeReferral != null) {
            return PtStatus.REFERRAL_ACTIVE;
        }
        return PtStatus.NO_RECORDS;
    }

    private record ClassifiedPtAppointments(
            List<FhirAppointmentSummary> matchedUpcoming,
            List<FhirAppointmentSummary> matchedCompleted,
            PractitionerDirectory practitioners) {}
}
