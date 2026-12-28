package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
 * Orchestrates the three-stage concurrent outpatient FHIR R4 read pipeline using JDK 27
 * {@link StructuredTaskScope} (JEP 533) with fail-fast HTTP {@code 401} sibling cancellation,
 * scoped timeouts, spine classification, and telehealth detection, returning pure domain records
 * free of presentation formatting or UI copy.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through the single
 * {@link FhirOutpatientGateway} routed by {@link FhirCallContext} (live Epic FHIR R4 for
 * {@link FhirDataSource#EPIC}, or the seeded loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}). Covers {@code Appointment}
 * ({@code appointment} and {@code surgery}), {@code Practitioner}, {@code PractitionerRole},
 * {@code Location}, and {@code ServiceRequest}. Reads zero local clinical tables and performs no
 * database writes. Presentation formatting lives in {@code edu.jefferson.spine.web.presenter}.
 */
@Service
public class OutpatientCareService {

    private static final Logger log = LoggerFactory.getLogger(OutpatientCareService.class);
    private static final Set<String> ALLOWED_APPOINTMENT_STATUSES = Set.of("booked", "arrived", "checked-in");
    private static final Duration DEFAULT_APPOINTMENT_DURATION = Duration.ofMinutes(60);

    private final FhirOutpatientGateway outpatientGateway;
    private final SpineVisitClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final FhirProperties fhirProperties;
    private final Clock clock;

    /**
     * Creates the outpatient care orchestration service.
     *
     * @param outpatientGateway single FHIR R4 outpatient gateway routing Epic and Demo calls via
     *     {@link FhirCallContext}
     * @param classifier configurable spine visit/surgery/referral classifier
     * @param outpatientProperties clinic timezone and classification configuration
     * @param fhirProperties FHIR timeout configuration applied per {@link StructuredTaskScope} stage
     * @param clock injectable UTC clock for deterministic time-window cutoff evaluation
     */
    public OutpatientCareService(
            FhirOutpatientGateway outpatientGateway,
            SpineVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            FhirProperties fhirProperties,
            Clock clock) {
        this.outpatientGateway = outpatientGateway;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.fhirProperties = fhirProperties;
        this.clock = clock;
    }

    /**
     * Loads and classifies the patient's upcoming outpatient spine schedule across three concurrent
     * {@link StructuredTaskScope} stages using the supplied {@link FhirCallContext}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from the server-side authenticated session principal and
     * {@code OAuth2AuthorizedClientRepository} (never from client request parameters).
     * {@code callContext} is passed explicitly into child virtual threads without relying on
     * thread-local {@code SecurityContextHolder}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link OutpatientSchedule}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any subtask in Stage 1, 2, or 3 returns HTTP {@code 401}
     *     (cancelling in-flight sibling subtasks immediately)
     * @throws OutpatientDataUnavailableException if any Stage 1, 2, or 3 FHIR call fails with a
     *     non-{@code 401} error, times out, or is interrupted ({@code 404} on single-resource
     *     {@code Practitioner}/{@code Location} reads still maps to {@link Optional#empty()} in the
     *     gateway)
     */
    public OutpatientSchedule loadSchedule(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);

        try {
            long totalStart = System.nanoTime();

            long stage1Start = System.nanoTime();
            Stage1Result stage1 = fetchStage1Appointments(fhirPatientId, callContext, clinicToday);
            long stage1Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stage1Start);

            List<FhirAppointmentSummary> candidateClinicVisits =
                    filterAndSortUpcoming(stage1.clinicAppointments(), now);
            List<FhirAppointmentSummary> candidateSurgeries = filterAndSortUpcoming(stage1.surgeryAppointments(), now);

            long stage2Start = System.nanoTime();
            EnrichmentMaps practitioners =
                    fetchStage2Practitioners(candidateClinicVisits, candidateSurgeries, callContext);
            long stage2Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stage2Start);

            List<FhirAppointmentSummary> matchedClinicVisits = candidateClinicVisits.stream()
                    .filter(appt -> isSpineMatch(appt, practitioners, null))
                    .toList();
            List<FhirAppointmentSummary> matchedSurgeries = candidateSurgeries.stream()
                    .filter(appt -> isSpineMatch(appt, practitioners, null))
                    .toList();

            Map<String, FhirLocationDetails> locations = Map.of();
            FhirReferralSummary activeReferral = null;

            long stage3Start = System.nanoTime();
            if (!matchedClinicVisits.isEmpty()) {
                locations = fetchStage3Locations(matchedClinicVisits, callContext);
                Map<String, FhirLocationDetails> resolvedLocations = locations;
                matchedClinicVisits = matchedClinicVisits.stream()
                        .filter(appt -> isSpineMatch(appt, practitioners, locationFor(appt, resolvedLocations)))
                        .toList();
            }

            if (matchedClinicVisits.isEmpty()) {
                activeReferral = selectNewestSpineReferral(fetchStage3Referrals(fhirPatientId, callContext));
            }
            long stage3Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stage3Start);

            OutpatientStatus status = deriveStatus(matchedSurgeries, matchedClinicVisits, activeReferral);
            Instant nextSurgeryAt = matchedSurgeries.isEmpty() ? null : requireStart(matchedSurgeries.getFirst());
            List<SpineVisit> visits = buildVisits(matchedClinicVisits, practitioners, locations);
            SpineReferral referral = activeReferral != null && visits.isEmpty() ? buildReferral(activeReferral) : null;

            long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart);
            log.debug(
                    "Outpatient FHIR pipeline completed: dataSource={}, stage1Ms={}, stage2Ms={}, stage3Ms={}, totalMs={}, visits={}, surgeries={}, referral={}",
                    callContext.dataSource(),
                    stage1Ms,
                    stage2Ms,
                    stage3Ms,
                    totalMs,
                    visits.size(),
                    matchedSurgeries.size(),
                    referral != null);

            return new OutpatientSchedule(status, nextSurgeryAt, visits, referral);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new OutpatientDataUnavailableException("Interrupted while loading outpatient data", ex);
        }
    }

    private Stage1Result fetchStage1Appointments(
            String fhirPatientId, FhirCallContext callContext, LocalDate clinicToday) throws InterruptedException {
        try (var scope = openScope()) {
            var clinicTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, callContext, "appointment", clinicToday));
            var surgeryTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, callContext, "surgery", clinicToday));
            scope.join();
            return new Stage1Result(clinicTask.get(), surgeryTask.get());
        }
    }

    private EnrichmentMaps fetchStage2Practitioners(
            List<FhirAppointmentSummary> clinicVisits,
            List<FhirAppointmentSummary> surgeries,
            FhirCallContext callContext)
            throws InterruptedException {
        var practitionerIds = Stream.concat(clinicVisits.stream(), surgeries.stream())
                .map(appointmentSummary -> {
                    if (appointmentSummary.practitionerId() != null
                            && !appointmentSummary.practitionerId().isBlank()) {
                        return appointmentSummary.practitionerId();
                    }
                    return null;
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (practitionerIds.isEmpty()) {
            return EnrichmentMaps.empty();
        }

        try (var scope = openScope()) {
            var tasks = practitionerIds.stream()
                    .map(id -> new PractitionerTasks(
                            id,
                            scope.fork(() -> outpatientGateway.fetchPractitioner(id, callContext)),
                            scope.fork(() -> outpatientGateway.fetchPractitionerRoles(id, callContext))))
                    .toList();
            scope.join();

            Map<String, FhirPractitionerDetails> practitioners = new LinkedHashMap<>();
            Map<String, List<FhirPractitionerRoleDetails>> roles = new LinkedHashMap<>();
            tasks.forEach(task -> {
                task.practitioner().get().ifPresent(details -> practitioners.put(task.practitionerId(), details));
                roles.put(task.practitionerId(), task.roles().get());
            });

            return new EnrichmentMaps(practitioners, roles);
        }
    }

    private Map<String, FhirLocationDetails> fetchStage3Locations(
            List<FhirAppointmentSummary> matchedClinicVisits, FhirCallContext callContext) throws InterruptedException {
        Set<String> locationIds = new LinkedHashSet<>();
        for (FhirAppointmentSummary appt : matchedClinicVisits) {
            if (appt.locationId() != null && !appt.locationId().isBlank()) {
                locationIds.add(appt.locationId());
            }
        }
        if (locationIds.isEmpty()) {
            return Map.of();
        }

        try (var scope = openScope()) {
            Map<String, StructuredTaskScope.Subtask<Optional<FhirLocationDetails>>> locationTasks =
                    new LinkedHashMap<>();
            for (String locationId : locationIds) {
                locationTasks.put(
                        locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, callContext)));
            }
            scope.join();

            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            locationTasks.forEach((id, task) -> task.get().ifPresent(loc -> locations.put(id, loc)));
            return Map.copyOf(locations);
        }
    }

    private List<FhirReferralSummary> fetchStage3Referrals(String fhirPatientId, FhirCallContext callContext)
            throws InterruptedException {
        try (var scope = openScope()) {
            var referralTask = scope.fork(() -> outpatientGateway.fetchActiveReferrals(fhirPatientId, callContext));
            scope.join();
            return referralTask.get();
        }
    }

    private StructuredTaskScope<Object, Void, RuntimeException> openScope() {
        var joiner = StructuredTaskScope.Joiner.awaitAllSuccessfulOrThrow(ex -> switch (ex) {
            case FhirUnauthorizedException auth -> auth;
            case IllegalStateException illegalState -> illegalState;
            default -> {
                log.debug("Outpatient FHIR stage failed: {}", ex.getClass().getSimpleName());
                yield new OutpatientDataUnavailableException("Outpatient FHIR data unavailable", ex);
            }
        });
        return StructuredTaskScope.open(joiner, cfg -> cfg.withTimeout(fhirProperties.socketTimeout()));
    }

    private List<FhirAppointmentSummary> filterAndSortUpcoming(List<FhirAppointmentSummary> appointments, Instant now) {
        return appointments.stream()
                .filter(appt ->
                        ALLOWED_APPOINTMENT_STATUSES.contains(appt.status().toLowerCase(Locale.ROOT)))
                .filter(appt -> appt.start() != null)
                .filter(appt -> effectiveEnd(appt).isAfter(now))
                .sorted(Comparator.comparing(OutpatientCareService::requireStart))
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

    private boolean isSpineMatch(
            FhirAppointmentSummary appt, EnrichmentMaps practitioners, @Nullable FhirLocationDetails location) {
        FhirPractitionerDetails prac =
                appt.practitionerId() != null ? practitioners.byId().get(appt.practitionerId()) : null;
        List<FhirPractitionerRoleDetails> roles = appt.practitionerId() != null
                ? practitioners.rolesById().getOrDefault(appt.practitionerId(), List.of())
                : List.of();
        return classifier.isSpineAppointment(appt, prac, roles, location);
    }

    private @Nullable FhirReferralSummary selectNewestSpineReferral(List<FhirReferralSummary> referrals) {
        return referrals.stream()
                .filter(ref -> "active".equalsIgnoreCase(ref.status()))
                .filter(classifier::isSpineReferral)
                .max(Comparator.comparing(
                        FhirReferralSummary::authoredOn, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    private static OutpatientStatus deriveStatus(
            List<FhirAppointmentSummary> matchedSurgeries,
            List<FhirAppointmentSummary> matchedClinicVisits,
            @Nullable FhirReferralSummary activeReferral) {
        if (!matchedSurgeries.isEmpty()) {
            return OutpatientStatus.SURGERY_SCHEDULED;
        }
        if (!matchedClinicVisits.isEmpty()) {
            return OutpatientStatus.VISIT_SCHEDULED;
        }
        if (activeReferral != null) {
            return OutpatientStatus.READY_TO_SCHEDULE;
        }
        return OutpatientStatus.OUTPATIENT_CARE;
    }

    private List<SpineVisit> buildVisits(
            List<FhirAppointmentSummary> matchedVisits,
            EnrichmentMaps practitioners,
            Map<String, FhirLocationDetails> locations) {
        List<SpineVisit> visits = new ArrayList<>(matchedVisits.size());
        for (FhirAppointmentSummary appt : matchedVisits) {
            FhirPractitionerDetails prac =
                    appt.practitionerId() != null ? practitioners.byId().get(appt.practitionerId()) : null;
            List<FhirPractitionerRoleDetails> roles = appt.practitionerId() != null
                    ? practitioners.rolesById().getOrDefault(appt.practitionerId(), List.of())
                    : List.of();
            FhirLocationDetails location = locationFor(appt, locations);

            String clinicianName = resolveClinicianName(appt, prac);
            String roleOrSpecialty = resolveRoleOrSpecialty(appt, roles);
            String clinicName = location != null && hasText(location.name()) ? location.name() : appt.locationDisplay();
            boolean telehealth = classifier.isTelehealthVisit(appt, location);
            String streetAddress =
                    location != null && hasText(location.streetAddress()) ? location.streetAddress() : null;
            String formattedAddress =
                    location != null && hasText(location.formattedAddress()) ? location.formattedAddress() : null;
            String clinicPhone = location != null && hasText(location.phone()) ? location.phone() : null;
            String visitSummary = firstNonBlank(appt.appointmentType(), appt.description());

            visits.add(new SpineVisit(
                    appt.fhirId(),
                    appt.status(),
                    requireStart(appt),
                    appt.end(),
                    clinicianName,
                    roleOrSpecialty,
                    clinicName,
                    streetAddress,
                    formattedAddress,
                    clinicPhone,
                    visitSummary,
                    telehealth));
        }
        return List.copyOf(visits);
    }

    private static SpineReferral buildReferral(FhirReferralSummary referral) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = firstNonBlank(codeText, referral.reasonText());
        return new SpineReferral(
                referral.fhirId(), referral.requesterDisplay(), targetDisplay, description, referral.authoredOn());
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
        return "Jefferson Spine Care Team";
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
                if (classifier.matchesSpineSpecialtyLabel(specialty)) {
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

    private record Stage1Result(
            List<FhirAppointmentSummary> clinicAppointments, List<FhirAppointmentSummary> surgeryAppointments) {}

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
