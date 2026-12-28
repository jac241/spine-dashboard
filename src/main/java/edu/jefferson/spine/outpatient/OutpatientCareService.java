package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.MyChartProperties;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.EpicFhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.MockFhirOutpatientGateway;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Orchestrates the three-stage concurrent outpatient FHIR R4 read pipeline using JDK 27
 * {@link StructuredTaskScope} (JEP 533) with fail-fast HTTP {@code 401} sibling cancellation,
 * scoped timeouts, spine classification, timezone formatting, telehealth handling, and
 * surgery-free-unless-scheduled status banner generation.
 *
 * <p><strong>Data Provenance:</strong> Reads per session via explicit {@link FhirDataSource}:
 * {@link FhirDataSource#EPIC} reads live from Epic FHIR R4 via {@link EpicFhirOutpatientGateway},
 * and {@link FhirDataSource#DEMO} reads seeded fixtures via {@link MockFhirOutpatientGateway} when
 * {@code spine.demo.enabled=true}. Covers {@code Appointment} ({@code appointment} and
 * {@code surgery}), {@code Practitioner}, {@code PractitionerRole}, {@code Location}, and
 * {@code ServiceRequest}. Reads zero local clinical tables and performs no database writes.
 */
@Service
public class OutpatientCareService {

    private static final Logger log = LoggerFactory.getLogger(OutpatientCareService.class);
    private static final Set<String> ALLOWED_APPOINTMENT_STATUSES = Set.of("booked", "arrived", "checked-in");
    private static final Duration DEFAULT_APPOINTMENT_DURATION = Duration.ofMinutes(60);
    private static final DateTimeFormatter BANNER_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d", Locale.US);
    private static final DateTimeFormatter CARD_DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("MMM d · h:mm a z", Locale.US);
    private static final DateTimeFormatter REFERRAL_DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

    private final Function<FhirDataSource, FhirOutpatientGateway> gatewayResolver;
    private final SpineVisitClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final MyChartProperties myChartProperties;
    private final FhirProperties fhirProperties;
    private final Clock clock;

    /**
     * Creates the Spring-managed outpatient care orchestration service routing live Epic and
     * optional demo requests side-by-side on the same server instance.
     *
     * @param epicOutpatientGateway live Epic FHIR R4 outpatient gateway (always active)
     * @param mockOutpatientGatewayProvider optional seeded demo outpatient gateway (absent when
     *     {@code spine.demo.enabled=false})
     * @param classifier configurable spine visit/surgery/referral classifier
     * @param outpatientProperties clinic timezone, phone fallback, and classification configuration
     * @param myChartProperties optional external MyChart PreCheck-In portal URL
     * @param fhirProperties FHIR timeout configuration applied per {@link StructuredTaskScope} stage
     * @param clock injectable UTC clock for deterministic time-window cutoff evaluation
     */
    @Autowired
    public OutpatientCareService(
            EpicFhirOutpatientGateway epicOutpatientGateway,
            ObjectProvider<MockFhirOutpatientGateway> mockOutpatientGatewayProvider,
            SpineVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            MyChartProperties myChartProperties,
            FhirProperties fhirProperties,
            Clock clock) {
        this(
                dataSource -> switch (dataSource) {
                    case EPIC -> epicOutpatientGateway;
                    case DEMO -> {
                        MockFhirOutpatientGateway mockGateway = mockOutpatientGatewayProvider.getIfAvailable();
                        if (mockGateway == null) {
                            throw new IllegalStateException(
                                    "Demo FHIR outpatient gateway is unavailable when spine.demo.enabled=false");
                        }
                        yield mockGateway;
                    }
                },
                classifier,
                outpatientProperties,
                myChartProperties,
                fhirProperties,
                clock);
    }

    /**
     * Convenience constructor for unit tests exercising a single {@link FhirOutpatientGateway}.
     *
     * @param outpatientGateway five-method FHIR outpatient gateway
     * @param classifier configurable spine visit/surgery/referral classifier
     * @param outpatientProperties clinic timezone, phone fallback, and classification configuration
     * @param myChartProperties optional external MyChart PreCheck-In portal URL
     * @param fhirProperties FHIR timeout configuration applied per {@link StructuredTaskScope} stage
     * @param clock injectable UTC clock for deterministic time-window cutoff evaluation
     */
    public OutpatientCareService(
            FhirOutpatientGateway outpatientGateway,
            SpineVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            MyChartProperties myChartProperties,
            FhirProperties fhirProperties,
            Clock clock) {
        this(
                dataSource -> outpatientGateway,
                classifier,
                outpatientProperties,
                myChartProperties,
                fhirProperties,
                clock);
    }

    /**
     * Core constructor accepting an explicit per-request gateway resolver.
     *
     * @param gatewayResolver resolves the concrete {@link FhirOutpatientGateway} for a
     *     {@link FhirDataSource} before entering {@link StructuredTaskScope}
     * @param classifier configurable spine visit/surgery/referral classifier
     * @param outpatientProperties clinic timezone, phone fallback, and classification configuration
     * @param myChartProperties optional external MyChart PreCheck-In portal URL
     * @param fhirProperties FHIR timeout configuration applied per {@link StructuredTaskScope} stage
     * @param clock injectable UTC clock for deterministic time-window cutoff evaluation
     */
    public OutpatientCareService(
            Function<FhirDataSource, FhirOutpatientGateway> gatewayResolver,
            SpineVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            MyChartProperties myChartProperties,
            FhirProperties fhirProperties,
            Clock clock) {
        this.gatewayResolver = gatewayResolver;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.myChartProperties = myChartProperties;
        this.fhirProperties = fhirProperties;
        this.clock = clock;
    }

    /**
     * Loads and assembles the patient's outpatient dashboard view across three concurrent
     * {@link StructuredTaskScope} stages using the explicitly selected {@link FhirDataSource}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId}, {@code bearerToken}, and
     * {@code dataSource} must come from the server-side authenticated session principal and
     * {@code OAuth2AuthorizedClientRepository} (never from client request parameters). The concrete
     * gateway is resolved once before opening {@link StructuredTaskScope} and passed explicitly
     * into child virtual threads without relying on thread-local {@code SecurityContextHolder}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param patientDisplayName authenticated patient display name from {@code SpineUserPrincipal}
     * @param bearerToken server-side OAuth2 access token (empty for {@link FhirDataSource#DEMO};
     *     never logged)
     * @param dataSource explicit per-session FHIR gateway source ({@link FhirDataSource#EPIC} or
     *     {@link FhirDataSource#DEMO})
     * @return assembled {@link OutpatientDashboardView}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any subtask in Stage 1, 2, or 3 returns HTTP {@code 401}
     *     (cancelling in-flight sibling subtasks immediately)
     * @throws OutpatientDataUnavailableException if any Stage 1, 2, or 3 FHIR call fails with a
     *     non-{@code 401} error, times out, or is interrupted ({@code 404} on single-resource
     *     {@code Practitioner}/{@code Location} reads still maps to {@link Optional#empty()} in
     *     {@code EpicFhirOutpatientGateway})
     */
    public OutpatientDashboardView loadOutpatientDashboard(
            String fhirPatientId, String patientDisplayName, String bearerToken, FhirDataSource dataSource) {
        FhirOutpatientGateway outpatientGateway = gatewayResolver.apply(dataSource);
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);

        try {
            long totalStart = System.nanoTime();

            long stage1Start = System.nanoTime();
            Stage1Result stage1 = fetchStage1Appointments(outpatientGateway, fhirPatientId, bearerToken, clinicToday);
            long stage1Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stage1Start);

            List<FhirAppointmentSummary> candidateClinicVisits =
                    filterAndSortUpcoming(stage1.clinicAppointments(), now);
            List<FhirAppointmentSummary> candidateSurgeries = filterAndSortUpcoming(stage1.surgeryAppointments(), now);

            long stage2Start = System.nanoTime();
            EnrichmentMaps practitioners =
                    fetchStage2Practitioners(outpatientGateway, candidateClinicVisits, candidateSurgeries, bearerToken);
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
                locations = fetchStage3Locations(outpatientGateway, matchedClinicVisits, bearerToken);
                Map<String, FhirLocationDetails> resolvedLocations = locations;
                matchedClinicVisits = matchedClinicVisits.stream()
                        .filter(appt -> isSpineMatch(appt, practitioners, locationFor(appt, resolvedLocations)))
                        .toList();
            }

            if (matchedClinicVisits.isEmpty()) {
                activeReferral =
                        selectNewestSpineReferral(fetchStage3Referrals(outpatientGateway, fhirPatientId, bearerToken));
            }
            long stage3Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stage3Start);

            StatusBannerView banner =
                    buildStatusBanner(matchedSurgeries, matchedClinicVisits, activeReferral, clinicZone);
            List<SpineVisitCardView> visitCards =
                    buildVisitCards(matchedClinicVisits, practitioners, locations, clinicZone);
            UnscheduledReferralView referralView = activeReferral != null && visitCards.isEmpty()
                    ? buildReferralView(activeReferral, clinicZone)
                    : null;

            long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart);
            log.debug(
                    "Outpatient FHIR pipeline completed: dataSource={}, stage1Ms={}, stage2Ms={}, stage3Ms={}, totalMs={}, visits={}, surgeries={}, referral={}",
                    dataSource,
                    stage1Ms,
                    stage2Ms,
                    stage3Ms,
                    totalMs,
                    visitCards.size(),
                    matchedSurgeries.size(),
                    referralView != null);

            return new OutpatientDashboardView(
                    patientDisplayName,
                    banner,
                    visitCards,
                    referralView,
                    outpatientProperties.schedulingPhone(),
                    outpatientProperties.schedulingPhoneHref());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new OutpatientDataUnavailableException("Interrupted while loading outpatient data", ex);
        }
    }

    private Stage1Result fetchStage1Appointments(
            FhirOutpatientGateway outpatientGateway, String fhirPatientId, String bearerToken, LocalDate clinicToday)
            throws InterruptedException {
        try (var scope = openScope()) {
            var clinicTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, bearerToken, "appointment", clinicToday));
            var surgeryTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, bearerToken, "surgery", clinicToday));
            scope.join();
            return new Stage1Result(clinicTask.get(), surgeryTask.get());
        }
    }

    private EnrichmentMaps fetchStage2Practitioners(
            FhirOutpatientGateway outpatientGateway,
            List<FhirAppointmentSummary> clinicVisits,
            List<FhirAppointmentSummary> surgeries,
            String bearerToken)
            throws InterruptedException {
        var practitionerIds = Stream.concat(clinicVisits.stream(), surgeries.stream())
                .map((appointmentSummary) -> {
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
                            scope.fork(() -> outpatientGateway.fetchPractitioner(id, bearerToken)),
                            scope.fork(() -> outpatientGateway.fetchPractitionerRoles(id, bearerToken))))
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
            FhirOutpatientGateway outpatientGateway,
            List<FhirAppointmentSummary> matchedClinicVisits,
            String bearerToken)
            throws InterruptedException {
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
                        locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, bearerToken)));
            }
            scope.join();

            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            locationTasks.forEach((id, task) -> task.get().ifPresent(loc -> locations.put(id, loc)));
            return Map.copyOf(locations);
        }
    }

    private List<FhirReferralSummary> fetchStage3Referrals(
            FhirOutpatientGateway outpatientGateway, String fhirPatientId, String bearerToken)
            throws InterruptedException {
        try (var scope = openScope()) {
            var referralTask = scope.fork(() -> outpatientGateway.fetchActiveReferrals(fhirPatientId, bearerToken));
            scope.join();
            return referralTask.get();
        }
    }

    private StructuredTaskScope<Object, Void, RuntimeException> openScope() {
        var joiner = StructuredTaskScope.Joiner.awaitAllSuccessfulOrThrow(ex -> switch (ex) {
            case FhirUnauthorizedException auth -> auth;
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
                .sorted(Comparator.comparing(appt -> requireStart(appt)))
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

    private StatusBannerView buildStatusBanner(
            List<FhirAppointmentSummary> matchedSurgeries,
            List<FhirAppointmentSummary> matchedClinicVisits,
            @Nullable FhirReferralSummary activeReferral,
            ZoneId clinicZone) {
        if (!matchedSurgeries.isEmpty()) {
            String dateText = formatBannerDate(requireStart(matchedSurgeries.getFirst()), clinicZone);
            return new StatusBannerView(
                    OutpatientStatus.SURGERY_SCHEDULED,
                    "Surgery Scheduled",
                    "Your spine surgery is scheduled for " + dateText + ".");
        }
        if (matchedClinicVisits.size() == 1) {
            String dateText = formatBannerDate(requireStart(matchedClinicVisits.getFirst()), clinicZone);
            return new StatusBannerView(
                    OutpatientStatus.VISIT_SCHEDULED,
                    "Visit Scheduled",
                    "Your next spine visit is on " + dateText + ".");
        }
        if (matchedClinicVisits.size() > 1) {
            String dateText = formatBannerDate(requireStart(matchedClinicVisits.getFirst()), clinicZone);
            return new StatusBannerView(
                    OutpatientStatus.VISIT_SCHEDULED,
                    "Visit Scheduled",
                    "You have " + matchedClinicVisits.size() + " upcoming spine visits — next on " + dateText + ".");
        }
        if (activeReferral != null) {
            return new StatusBannerView(
                    OutpatientStatus.READY_TO_SCHEDULE,
                    "Ready to Schedule",
                    "You have an active spine referral. Call to schedule your visit.");
        }
        return new StatusBannerView(
                OutpatientStatus.OUTPATIENT_CARE, "Outpatient Care", "You have no upcoming spine visits scheduled.");
    }

    private List<SpineVisitCardView> buildVisitCards(
            List<FhirAppointmentSummary> matchedVisits,
            EnrichmentMaps practitioners,
            Map<String, FhirLocationDetails> locations,
            ZoneId clinicZone) {
        List<SpineVisitCardView> cards = new ArrayList<>(matchedVisits.size());
        String configuredPortalUrl = myChartProperties.safePortalUrl();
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
            String visitSummary = firstNonBlank(appt.appointmentType(), appt.description());
            boolean showPreCheckIn = "booked".equalsIgnoreCase(appt.status());
            String preCheckInUrl = showPreCheckIn ? configuredPortalUrl : null;

            cards.add(new SpineVisitCardView(
                    appt.fhirId(),
                    appt.status(),
                    formatCardDateTime(requireStart(appt), clinicZone),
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
                    preCheckInUrl));
        }
        return List.copyOf(cards);
    }

    private UnscheduledReferralView buildReferralView(FhirReferralSummary referral, ZoneId clinicZone) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = firstNonBlank(codeText, referral.reasonText());
        String authoredFormatted = referral.authoredOn() != null
                ? REFERRAL_DATE_FORMAT.format(ZonedDateTime.ofInstant(referral.authoredOn(), clinicZone))
                : null;
        return new UnscheduledReferralView(
                referral.fhirId(),
                referral.requesterDisplay(),
                targetDisplay,
                description,
                authoredFormatted,
                outpatientProperties.schedulingPhone(),
                outpatientProperties.schedulingPhoneHref());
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

    private static void collectPractitionerIds(Set<String> target, List<FhirAppointmentSummary> appointments) {
        for (FhirAppointmentSummary appt : appointments) {
            if (appt.practitionerId() != null && !appt.practitionerId().isBlank()) {
                target.add(appt.practitionerId());
            }
        }
    }

    private static String formatBannerDate(Instant instant, ZoneId zone) {
        return BANNER_DATE_FORMAT.format(ZonedDateTime.ofInstant(instant, zone));
    }

    private static String formatCardDateTime(Instant instant, ZoneId zone) {
        return CARD_DATE_TIME_FORMAT.format(ZonedDateTime.ofInstant(instant, zone));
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

    private record Stage1Result(
            List<FhirAppointmentSummary> clinicAppointments, List<FhirAppointmentSummary> surgeryAppointments) {}

    /**
     * Groups pending live Epic FHIR R4 reads for {@code GET /Practitioner/{id}} and
     * {@code GET /PractitionerRole?practitioner={id}}. No results are persisted locally.
     *
     * <p><strong>Preconditions:</strong> Both subtasks belong to the same stage-two scope;
     * their results may only be read after that scope joins successfully.
     *
     * @param practitionerId deduplicated FHIR practitioner ID associated with both reads
     * @param practitioner pending optional practitioner details, empty when the resource is absent
     * @param roles pending practitioner roles, empty when no matching roles exist
     */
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
