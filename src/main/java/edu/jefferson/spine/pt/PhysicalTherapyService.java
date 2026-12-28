package edu.jefferson.spine.pt;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates the read-only three-stage concurrent Physical Therapy FHIR R4 read pipeline using
 * JDK 27 {@link StructuredTaskScope} (JEP 533) with a configurable lookback window (default
 * {@code 180} days), stateless completed-session pagination, fail-fast HTTP {@code 401} sibling
 * cancellation, slice-scoped {@code Location} reads, and conditional {@code ServiceRequest}
 * fallback.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through {@link FhirOutpatientGateway}
 * routed by {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the
 * seeded loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}). Queries only Phase 1 read-only resources ({@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, {@code Location}, {@code ServiceRequest}). Never
 * queries {@code Encounter} or {@code Procedure}, performs zero local database writes, and emits
 * zero fabricated clinical percentages.
 */
@Service
public class PhysicalTherapyService {

    private static final Logger log = LoggerFactory.getLogger(PhysicalTherapyService.class);
    private static final List<String> PT_QUERY_STATUSES = List.of("booked", "arrived", "checked-in", "fulfilled");
    private static final Set<String> UPCOMING_STATUSES = Set.of("booked", "arrived", "checked-in");
    private static final Duration DEFAULT_APPOINTMENT_DURATION = Duration.ofMinutes(60);
    private static final DateTimeFormatter UPCOMING_DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("MMM d · h:mm a z", Locale.US);
    private static final DateTimeFormatter COMPLETED_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

    private final FhirOutpatientGateway outpatientGateway;
    private final PtVisitClassifier classifier;
    private final PhysicalTherapyProperties ptProperties;
    private final OutpatientProperties outpatientProperties;
    private final MyChartProperties myChartProperties;
    private final FhirProperties fhirProperties;
    private final Clock clock;

    /**
     * Creates the Physical Therapy orchestration service.
     *
     * @param outpatientGateway FHIR R4 outpatient gateway routing Epic and Demo calls
     * @param classifier configurable outpatient PT classifier with higher-precedence exclusions
     * @param ptProperties PT lookback window, page size, phone fallback, and classification config
     * @param outpatientProperties shared outpatient clinic timezone configuration
     * @param myChartProperties optional external MyChart PreCheck-In portal URL
     * @param fhirProperties FHIR timeout configuration applied per {@link StructuredTaskScope} stage
     * @param clock injectable UTC clock for deterministic cutoff evaluation
     */
    public PhysicalTherapyService(
            FhirOutpatientGateway outpatientGateway,
            PtVisitClassifier classifier,
            PhysicalTherapyProperties ptProperties,
            OutpatientProperties outpatientProperties,
            MyChartProperties myChartProperties,
            FhirProperties fhirProperties,
            Clock clock) {
        this.outpatientGateway = outpatientGateway;
        this.classifier = classifier;
        this.ptProperties = ptProperties;
        this.outpatientProperties = outpatientProperties;
        this.myChartProperties = myChartProperties;
        this.fhirProperties = fhirProperties;
        this.clock = clock;
    }

    /**
     * Loads the compact PT summary powering the parallel {@code #pt-summary} HTMX card on
     * {@code /patient}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must be
     * resolved strictly from server-side session state (never client request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return assembled {@link PtSummaryView}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws PhysicalTherapyDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtSummaryView loadSummary(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());

        try {
            long totalStart = System.nanoTime();
            PtPipelineBase base = runStages1And2(fhirPatientId, callContext, fromDate, now);

            List<FhirAppointmentSummary> matchedUpcoming = base.matchedUpcoming();
            Map<String, FhirLocationDetails> locations = Map.of();
            if (!matchedUpcoming.isEmpty()) {
                FhirAppointmentSummary firstUpcoming = matchedUpcoming.getFirst();
                locations = fetchStage3Locations(List.of(firstUpcoming), callContext);
                if (!isPtMatch(firstUpcoming, base.practitioners(), locationFor(firstUpcoming, locations))) {
                    matchedUpcoming = matchedUpcoming.subList(1, matchedUpcoming.size());
                }
            }

            FhirReferralSummary activeReferral = null;
            if (matchedUpcoming.isEmpty()) {
                activeReferral = selectNewestPtReferral(fetchStage3Referrals(fhirPatientId, callContext));
            }

            PtStatus status =
                    deriveStatus(matchedUpcoming, base.matchedCompleted().size(), activeReferral);
            String badgeLabel = badgeLabelFor(status);
            String nextVisitFormatted = matchedUpcoming.isEmpty()
                    ? null
                    : formatUpcomingDateTime(requireStart(matchedUpcoming.getFirst()), clinicZone);
            String primaryClinicName =
                    matchedUpcoming.isEmpty() ? null : resolveClinicName(matchedUpcoming.getFirst(), locations);
            String latestCompletedFormatted = base.matchedCompleted().isEmpty()
                    ? null
                    : formatCompletedDate(requireStart(base.matchedCompleted().getFirst()), clinicZone);
            PtReferralView referralView = activeReferral != null && matchedUpcoming.isEmpty()
                    ? buildReferralView(activeReferral, clinicZone)
                    : null;

            log.debug(
                    "PT summary pipeline completed: dataSource={}, status={}, upcoming={}, completed={}, referral={}, totalMs={}",
                    callContext.dataSource(),
                    status,
                    matchedUpcoming.size(),
                    base.matchedCompleted().size(),
                    referralView != null,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

            return new PtSummaryView(
                    status,
                    badgeLabel,
                    nextVisitFormatted,
                    primaryClinicName,
                    matchedUpcoming.size(),
                    base.matchedCompleted().size(),
                    latestCompletedFormatted,
                    referralView,
                    ptProperties.schedulingPhone(),
                    ptProperties.schedulingPhoneHref());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PhysicalTherapyDataUnavailableException("Interrupted while loading PT summary", ex);
        }
    }

    /**
     * Loads the full Physical Therapy sessions view (upcoming visits, page 1 of completed sessions,
     * and conditional active PT referral fallback).
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must be
     * resolved strictly from server-side session state (never client request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param patientDisplayName authenticated patient display name from {@code SpineUserPrincipal}
     * @param callContext immutable per-call routing and authorization context
     * @return assembled {@link PtSessionsView}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws PhysicalTherapyDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtSessionsView loadSessions(String fhirPatientId, String patientDisplayName, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());

        try {
            long totalStart = System.nanoTime();
            PtPipelineBase base = runStages1And2(fhirPatientId, callContext, fromDate, now);

            int pageSize = ptProperties.completedPageSize();
            int totalCompleted = base.matchedCompleted().size();
            int firstSliceEnd = Math.min(pageSize, totalCompleted);
            List<FhirAppointmentSummary> completedSlice =
                    base.matchedCompleted().subList(0, firstSliceEnd);

            List<FhirAppointmentSummary> locationTargets =
                    new ArrayList<>(base.matchedUpcoming().size() + completedSlice.size());
            locationTargets.addAll(base.matchedUpcoming());
            locationTargets.addAll(completedSlice);
            Map<String, FhirLocationDetails> locations = fetchStage3Locations(locationTargets, callContext);

            List<FhirAppointmentSummary> matchedUpcoming = base.matchedUpcoming().stream()
                    .filter(appt -> isPtMatch(appt, base.practitioners(), locationFor(appt, locations)))
                    .toList();

            FhirReferralSummary activeReferral = null;
            if (matchedUpcoming.isEmpty()) {
                activeReferral = selectNewestPtReferral(fetchStage3Referrals(fhirPatientId, callContext));
            }

            List<PtSessionCardView> upcomingCards =
                    buildUpcomingCards(matchedUpcoming, base.practitioners(), locations, clinicZone);
            PtCompletedPageView firstPage = buildCompletedPage(
                    completedSlice, 0, firstSliceEnd, totalCompleted, 1, base.practitioners(), locations, clinicZone);
            PtReferralView referralView = activeReferral != null && upcomingCards.isEmpty()
                    ? buildReferralView(activeReferral, clinicZone)
                    : null;
            PtStatus status = deriveStatus(matchedUpcoming, totalCompleted, activeReferral);

            log.debug(
                    "PT sessions pipeline completed: dataSource={}, status={}, upcoming={}, completedTotal={}, page1Count={}, referral={}, totalMs={}",
                    callContext.dataSource(),
                    status,
                    upcomingCards.size(),
                    totalCompleted,
                    firstPage.sessions().size(),
                    referralView != null,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

            return new PtSessionsView(
                    patientDisplayName,
                    status,
                    upcomingCards,
                    firstPage,
                    referralView,
                    ptProperties.schedulingPhone(),
                    ptProperties.schedulingPhoneHref());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PhysicalTherapyDataUnavailableException("Interrupted while loading PT sessions", ex);
        }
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
     * @return stateless {@link PtCompletedPageView}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR subtask returns HTTP {@code 401}
     * @throws PhysicalTherapyDataUnavailableException on non-{@code 401} FHIR errors, timeouts, or
     *     interruption
     */
    public PtCompletedPageView loadCompletedPage(String fhirPatientId, FhirCallContext callContext, int requestedPage) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate fromDate = LocalDate.ofInstant(now, clinicZone).minusDays(ptProperties.lookbackDays());
        int page = Math.max(1, requestedPage);
        int pageSize = ptProperties.completedPageSize();

        try {
            long totalStart = System.nanoTime();
            PtPipelineBase base = runStages1And2(fhirPatientId, callContext, fromDate, now);

            int totalCompleted = base.matchedCompleted().size();
            int startIndex = (page - 1) * pageSize;
            if (startIndex >= totalCompleted) {
                return new PtCompletedPageView(List.of(), page, 0, totalCompleted, false, page + 1);
            }

            int endIndex = Math.min(startIndex + pageSize, totalCompleted);
            List<FhirAppointmentSummary> slice = base.matchedCompleted().subList(startIndex, endIndex);
            Map<String, FhirLocationDetails> locations = fetchStage3Locations(slice, callContext);

            PtCompletedPageView pageView = buildCompletedPage(
                    slice, startIndex, endIndex, totalCompleted, page, base.practitioners(), locations, clinicZone);

            log.debug(
                    "PT completed page pipeline completed: dataSource={}, page={}, sliceCount={}, remaining={}, totalMs={}",
                    callContext.dataSource(),
                    page,
                    pageView.sessions().size(),
                    pageView.remainingCount(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart));

            return pageView;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new PhysicalTherapyDataUnavailableException("Interrupted while loading completed PT sessions", ex);
        }
    }

    private PtPipelineBase runStages1And2(
            String fhirPatientId, FhirCallContext callContext, LocalDate fromDate, Instant now)
            throws InterruptedException {
        List<FhirAppointmentSummary> allAppointments = fetchStage1Appointments(fhirPatientId, callContext, fromDate);

        List<FhirAppointmentSummary> upcomingCandidates = filterAndSortUpcoming(allAppointments, now);
        List<FhirAppointmentSummary> completedCandidates = filterAndSortCompleted(allAppointments);

        EnrichmentMaps practitioners = fetchStage2Practitioners(upcomingCandidates, completedCandidates, callContext);

        List<FhirAppointmentSummary> matchedUpcoming = upcomingCandidates.stream()
                .filter(appt -> isPtMatch(appt, practitioners, null))
                .toList();
        List<FhirAppointmentSummary> matchedCompleted = completedCandidates.stream()
                .filter(appt -> isPtMatch(appt, practitioners, null))
                .toList();

        return new PtPipelineBase(matchedUpcoming, matchedCompleted, practitioners);
    }

    private List<FhirAppointmentSummary> fetchStage1Appointments(
            String fhirPatientId, FhirCallContext callContext, LocalDate fromDate) throws InterruptedException {
        try (var scope = openScope()) {
            var task = scope.fork(() -> outpatientGateway.fetchAppointments(
                    fhirPatientId, callContext, "appointment", PT_QUERY_STATUSES, fromDate));
            scope.join();
            return task.get();
        }
    }

    private EnrichmentMaps fetchStage2Practitioners(
            List<FhirAppointmentSummary> upcoming, List<FhirAppointmentSummary> completed, FhirCallContext callContext)
            throws InterruptedException {
        Set<String> practitionerIds = Stream.concat(upcoming.stream(), completed.stream())
                .map(FhirAppointmentSummary::practitionerId)
                .filter(Objects::nonNull)
                .filter(id -> !id.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (practitionerIds.isEmpty()) {
            return EnrichmentMaps.empty();
        }

        try (var scope = openScope()) {
            List<PractitionerTasks> tasks = practitionerIds.stream()
                    .map(id -> new PractitionerTasks(
                            id,
                            scope.fork(() -> outpatientGateway.fetchPractitioner(id, callContext)),
                            scope.fork(() -> outpatientGateway.fetchPractitionerRoles(id, callContext))))
                    .toList();
            scope.join();

            Map<String, FhirPractitionerDetails> practitioners = new LinkedHashMap<>();
            Map<String, List<FhirPractitionerRoleDetails>> roles = new LinkedHashMap<>();
            for (PractitionerTasks task : tasks) {
                task.practitioner().get().ifPresent(details -> practitioners.put(task.practitionerId(), details));
                roles.put(task.practitionerId(), task.roles().get());
            }
            return new EnrichmentMaps(practitioners, roles);
        }
    }

    private Map<String, FhirLocationDetails> fetchStage3Locations(
            List<FhirAppointmentSummary> appointments, FhirCallContext callContext) throws InterruptedException {
        Set<String> locationIds = new LinkedHashSet<>();
        for (FhirAppointmentSummary appt : appointments) {
            if (appt.locationId() != null && !appt.locationId().isBlank()) {
                locationIds.add(appt.locationId());
            }
        }
        if (locationIds.isEmpty()) {
            return Map.of();
        }

        try (var scope = openScope()) {
            Map<String, StructuredTaskScope.Subtask<Optional<FhirLocationDetails>>> tasks = new LinkedHashMap<>();
            for (String locationId : locationIds) {
                tasks.put(locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, callContext)));
            }
            scope.join();

            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            tasks.forEach((id, task) -> task.get().ifPresent(loc -> locations.put(id, loc)));
            return Map.copyOf(locations);
        }
    }

    private List<FhirReferralSummary> fetchStage3Referrals(String fhirPatientId, FhirCallContext callContext)
            throws InterruptedException {
        try (var scope = openScope()) {
            var task = scope.fork(() -> outpatientGateway.fetchActiveReferrals(fhirPatientId, callContext));
            scope.join();
            return task.get();
        }
    }

    private StructuredTaskScope<Object, Void, RuntimeException> openScope() {
        var joiner = StructuredTaskScope.Joiner.awaitAllSuccessfulOrThrow(ex -> switch (ex) {
            case FhirUnauthorizedException auth -> auth;
            case IllegalStateException illegalState -> illegalState;
            default -> {
                log.debug(
                        "Physical Therapy FHIR stage failed: {}", ex.getClass().getSimpleName());
                yield new PhysicalTherapyDataUnavailableException("Physical Therapy FHIR data unavailable", ex);
            }
        });
        return StructuredTaskScope.open(joiner, cfg -> cfg.withTimeout(fhirProperties.socketTimeout()));
    }

    private static List<FhirAppointmentSummary> filterAndSortUpcoming(
            List<FhirAppointmentSummary> appointments, Instant now) {
        return appointments.stream()
                .filter(appt -> UPCOMING_STATUSES.contains(appt.status().toLowerCase(Locale.ROOT)))
                .filter(appt -> appt.start() != null)
                .filter(appt -> effectiveEnd(appt).isAfter(now))
                .sorted(Comparator.comparing(PhysicalTherapyService::requireStart))
                .toList();
    }

    private static List<FhirAppointmentSummary> filterAndSortCompleted(List<FhirAppointmentSummary> appointments) {
        return appointments.stream()
                .filter(appt -> "fulfilled".equalsIgnoreCase(appt.status()))
                .filter(appt -> appt.start() != null)
                .sorted(Comparator.comparing(PhysicalTherapyService::requireStart)
                        .reversed())
                .toList();
    }

    private static Instant effectiveEnd(FhirAppointmentSummary appt) {
        Instant end = appt.end();
        if (end != null) {
            return end;
        }
        return requireStart(appt).plus(DEFAULT_APPOINTMENT_DURATION);
    }

    private static Instant requireStart(FhirAppointmentSummary appt) {
        Instant start = appt.start();
        if (start == null) {
            throw new IllegalStateException("Filtered appointment missing start instant");
        }
        return start;
    }

    private boolean isPtMatch(
            FhirAppointmentSummary appt, EnrichmentMaps practitioners, @Nullable FhirLocationDetails location) {
        FhirPractitionerDetails prac =
                appt.practitionerId() != null ? practitioners.byId().get(appt.practitionerId()) : null;
        List<FhirPractitionerRoleDetails> roles = appt.practitionerId() != null
                ? practitioners.rolesById().getOrDefault(appt.practitionerId(), List.of())
                : List.of();
        return classifier.isPtAppointment(appt, prac, roles, location);
    }

    private @Nullable FhirReferralSummary selectNewestPtReferral(List<FhirReferralSummary> referrals) {
        return referrals.stream()
                .filter(ref -> "active".equalsIgnoreCase(ref.status()))
                .filter(classifier::isPtReferral)
                .max(Comparator.comparing(
                        FhirReferralSummary::authoredOn, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    private List<PtSessionCardView> buildUpcomingCards(
            List<FhirAppointmentSummary> matchedUpcoming,
            EnrichmentMaps practitioners,
            Map<String, FhirLocationDetails> locations,
            ZoneId clinicZone) {
        List<PtSessionCardView> cards = new ArrayList<>(matchedUpcoming.size());
        String configuredPortalUrl = myChartProperties.safePortalUrl();
        for (FhirAppointmentSummary appt : matchedUpcoming) {
            cards.add(buildSessionCard(appt, null, false, configuredPortalUrl, practitioners, locations, clinicZone));
        }
        return List.copyOf(cards);
    }

    private PtCompletedPageView buildCompletedPage(
            List<FhirAppointmentSummary> slice,
            int startIndex,
            int endIndex,
            int totalCompleted,
            int page,
            EnrichmentMaps practitioners,
            Map<String, FhirLocationDetails> locations,
            ZoneId clinicZone) {
        List<PtSessionCardView> cards = new ArrayList<>(slice.size());
        for (int i = 0; i < slice.size(); i++) {
            FhirAppointmentSummary appt = slice.get(i);
            FhirLocationDetails location = locationFor(appt, locations);
            if (!isPtMatch(appt, practitioners, location)) {
                continue;
            }
            int visitNumber = totalCompleted - (startIndex + i);
            cards.add(buildSessionCard(appt, visitNumber, true, null, practitioners, locations, clinicZone));
        }
        int remaining = Math.max(0, totalCompleted - endIndex);
        return new PtCompletedPageView(cards, page, remaining, totalCompleted, remaining > 0, page + 1);
    }

    private PtSessionCardView buildSessionCard(
            FhirAppointmentSummary appt,
            @Nullable Integer visitNumber,
            boolean completed,
            @Nullable String configuredPortalUrl,
            EnrichmentMaps practitioners,
            Map<String, FhirLocationDetails> locations,
            ZoneId clinicZone) {
        FhirPractitionerDetails prac =
                appt.practitionerId() != null ? practitioners.byId().get(appt.practitionerId()) : null;
        List<FhirPractitionerRoleDetails> roles = appt.practitionerId() != null
                ? practitioners.rolesById().getOrDefault(appt.practitionerId(), List.of())
                : List.of();
        FhirLocationDetails location = locationFor(appt, locations);

        String clinicianName = resolveClinicianName(appt, prac);
        String roleOrSpecialty = resolveRoleOrSpecialty(appt, roles);
        String clinicName = resolveClinicName(appt, locations);
        boolean telehealth = classifier.isTelehealthVisit(appt, location);

        boolean hasPhysicalStreet = !telehealth && location != null && hasText(location.streetAddress());
        String displayAddress = null;
        String mapsUrl = null;
        if (hasPhysicalStreet && location != null) {
            displayAddress =
                    hasText(location.formattedAddress()) ? location.formattedAddress() : location.streetAddress();
            if (displayAddress != null) {
                mapsUrl = "https://maps.google.com/?q=" + URLEncoder.encode(displayAddress, StandardCharsets.UTF_8);
            }
        }

        String clinicPhone = location != null && hasText(location.phone()) ? location.phone() : null;
        String clinicPhoneHref = clinicPhone != null ? sanitizePhoneHref(clinicPhone) : null;
        String visitSummary = firstNonBlank(appt.description(), appt.appointmentType());
        boolean showPreCheckIn = !completed && "booked".equalsIgnoreCase(appt.status());
        String preCheckInUrl = showPreCheckIn ? configuredPortalUrl : null;
        String formattedDate = completed
                ? formatCompletedDate(requireStart(appt), clinicZone)
                : formatUpcomingDateTime(requireStart(appt), clinicZone);

        return new PtSessionCardView(
                appt.fhirId(),
                appt.status(),
                visitNumber,
                completed,
                formattedDate,
                clinicianName,
                roleOrSpecialty,
                clinicName,
                displayAddress,
                clinicPhone,
                clinicPhoneHref,
                visitSummary,
                telehealth,
                mapsUrl,
                showPreCheckIn,
                preCheckInUrl);
    }

    private PtReferralView buildReferralView(FhirReferralSummary referral, ZoneId clinicZone) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = firstNonBlank(codeText, referral.reasonText());
        String authoredFormatted = referral.authoredOn() != null
                ? COMPLETED_DATE_FORMAT.format(ZonedDateTime.ofInstant(referral.authoredOn(), clinicZone))
                : null;
        return new PtReferralView(
                referral.fhirId(),
                referral.requesterDisplay(),
                targetDisplay,
                description,
                authoredFormatted,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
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

    private static String badgeLabelFor(PtStatus status) {
        return switch (status) {
            case UPCOMING_AND_COMPLETED, UPCOMING_ONLY -> "Scheduled";
            case REFERRAL_ACTIVE -> "Ready to Schedule";
            case NO_RECORDS -> "Not Scheduled";
        };
    }

    private static @Nullable String resolveClinicName(
            FhirAppointmentSummary appt, Map<String, FhirLocationDetails> locations) {
        FhirLocationDetails location = locationFor(appt, locations);
        return location != null && hasText(location.name()) ? location.name() : appt.locationDisplay();
    }

    private static String resolveClinicianName(
            FhirAppointmentSummary appt, @Nullable FhirPractitionerDetails practitioner) {
        String practitionerName = practitioner != null ? practitioner.displayName() : null;
        if (practitionerName != null && !practitionerName.isBlank()) {
            return practitionerName;
        }
        String actorDisplay = appt.practitionerDisplay();
        if (actorDisplay != null && !actorDisplay.isBlank()) {
            return actorDisplay;
        }
        return "Physical Therapy Team";
    }

    private @Nullable String resolveRoleOrSpecialty(
            FhirAppointmentSummary appt, List<FhirPractitionerRoleDetails> roles) {
        String fallbackRole = null;
        String fallbackSpecialty = null;

        for (FhirPractitionerRoleDetails role : roles) {
            String firstRole = firstPresent(role.roles());
            if (fallbackRole == null && firstRole != null) {
                fallbackRole = firstRole;
            }
            for (String specialty : role.specialties()) {
                if (fallbackSpecialty == null && hasText(specialty)) {
                    fallbackSpecialty = specialty;
                }
                if (classifier.matchesPtSpecialtyLabel(specialty)) {
                    if (firstRole != null && !firstRole.equalsIgnoreCase(specialty)) {
                        return firstRole + " · " + specialty;
                    }
                    return specialty;
                }
            }
        }

        if (fallbackRole != null && fallbackSpecialty != null && !fallbackRole.equalsIgnoreCase(fallbackSpecialty)) {
            return fallbackRole + " · " + fallbackSpecialty;
        }
        if (fallbackSpecialty != null) {
            return fallbackSpecialty;
        }
        if (fallbackRole != null) {
            return fallbackRole;
        }
        return firstPresent(appt.specialties());
    }

    private static @Nullable FhirLocationDetails locationFor(
            FhirAppointmentSummary appt, Map<String, FhirLocationDetails> locations) {
        return appt.locationId() != null ? locations.get(appt.locationId()) : null;
    }

    private static String formatUpcomingDateTime(Instant instant, ZoneId zone) {
        return UPCOMING_DATE_TIME_FORMAT.format(ZonedDateTime.ofInstant(instant, zone));
    }

    private static String formatCompletedDate(Instant instant, ZoneId zone) {
        return COMPLETED_DATE_FORMAT.format(ZonedDateTime.ofInstant(instant, zone));
    }

    private static @Nullable String sanitizePhoneHref(String phone) {
        String digits = phone.replaceAll("[^0-9+]", "");
        return digits.isBlank() ? null : digits;
    }

    private static boolean hasText(@Nullable String value) {
        return value != null && !value.isBlank();
    }

    private static @Nullable String firstNonBlank(@Nullable String first, @Nullable String second) {
        if (hasText(first)) {
            return first;
        }
        if (hasText(second)) {
            return second;
        }
        return null;
    }

    private static @Nullable String firstPresent(List<String> values) {
        for (String value : values) {
            if (hasText(value)) {
                return value;
            }
        }
        return null;
    }

    private record PtPipelineBase(
            List<FhirAppointmentSummary> matchedUpcoming,
            List<FhirAppointmentSummary> matchedCompleted,
            EnrichmentMaps practitioners) {}

    private record PractitionerTasks(
            String practitionerId,
            StructuredTaskScope.Subtask<Optional<FhirPractitionerDetails>> practitioner,
            StructuredTaskScope.Subtask<List<FhirPractitionerRoleDetails>> roles) {}

    private record EnrichmentMaps(
            Map<String, FhirPractitionerDetails> byId, Map<String, List<FhirPractitionerRoleDetails>> rolesById) {
        static EnrichmentMaps empty() {
            return new EnrichmentMaps(Map.of(), Map.of());
        }
    }
}
