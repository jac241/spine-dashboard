package edu.jefferson.spine.fhir;

import edu.jefferson.spine.config.OutpatientProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Seeded offline outpatient FHIR gateway active whenever {@code spine.demo.enabled=true} (default
 * in both {@code dev} and {@code prod}).
 *
 * <p><strong>Data Provenance:</strong> Returns synthetic fixture data computed relative to the
 * injected {@link Clock} so demo sessions always show realistic upcoming spine visits for
 * {@code Elena Vance} and an active unscheduled spine referral for {@code Jordan Ellis}. Makes zero
 * external network calls and is selected per session only for {@link FhirDataSource#DEMO} requests.
 */
@Component
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
public class MockFhirOutpatientGateway implements FhirOutpatientGateway {

    private static final Logger log = LoggerFactory.getLogger(MockFhirOutpatientGateway.class);

    private static final String PRAC_THORNE_ID = "mock-prac-thorne";
    private static final String PRAC_PATEL_ID = "mock-prac-patel";
    private static final String LOC_SPINE_CLINIC_ID = "mock-loc-jefferson-spine";
    private static final String LOC_TELEHEALTH_ID = "mock-loc-jefferson-video";

    private static final Map<String, FhirPractitionerDetails> PRACTITIONERS = Map.of(
            PRAC_THORNE_ID,
            new FhirPractitionerDetails(PRAC_THORNE_ID, "Dr. Marcus Thorne, MD", List.of("MD")),
            PRAC_PATEL_ID,
            new FhirPractitionerDetails(PRAC_PATEL_ID, "Maya Patel, PA-C", List.of("PA-C")));

    private static final Map<String, List<FhirPractitionerRoleDetails>> PRACTITIONER_ROLES = Map.of(
            PRAC_THORNE_ID,
            List.of(new FhirPractitionerRoleDetails(
                    "mock-role-thorne",
                    PRAC_THORNE_ID,
                    List.of("Attending Spine Surgeon"),
                    List.of("Orthopedic Spine"),
                    List.of(LOC_SPINE_CLINIC_ID),
                    List.of("Jefferson Spine Clinic"))),
            PRAC_PATEL_ID,
            List.of(new FhirPractitionerRoleDetails(
                    "mock-role-patel",
                    PRAC_PATEL_ID,
                    List.of("Spine Physician Assistant"),
                    List.of("Orthopedic Spine"),
                    List.of(LOC_TELEHEALTH_ID),
                    List.of("Jefferson Video Visit — Spine"))));

    private static final Map<String, FhirLocationDetails> LOCATIONS = Map.of(
            LOC_SPINE_CLINIC_ID,
            new FhirLocationDetails(
                    LOC_SPINE_CLINIC_ID,
                    "Jefferson Spine Clinic",
                    "111 S. 11th St, Suite 400",
                    "111 S. 11th St, Suite 400, Philadelphia, PA 19107",
                    "215-955-7000",
                    false),
            LOC_TELEHEALTH_ID,
            new FhirLocationDetails(
                    LOC_TELEHEALTH_ID, "Jefferson Video Visit — Spine", null, null, "1-800-533-3669", true));

    private final Clock clock;
    private final OutpatientProperties outpatientProperties;

    /**
     * Creates the mock outpatient FHIR gateway.
     *
     * @param clock injectable UTC clock used to keep fixture dates upcoming
     * @param outpatientProperties clinic timezone configuration
     */
    public MockFhirOutpatientGateway(Clock clock, OutpatientProperties outpatientProperties) {
        this.clock = clock;
        this.outpatientProperties = outpatientProperties;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     */
    @Override
    public List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate) {
        long startNanos = System.nanoTime();
        if (!"appointment".equalsIgnoreCase(serviceCategory)) {
            log.debug(
                    "Mock FHIR Appointment search completed: category={}, count=0, durationMs={}",
                    serviceCategory,
                    elapsedMs(startNanos));
            return List.of();
        }
        if (!MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID.equals(fhirPatientId)) {
            log.debug(
                    "Mock FHIR Appointment search completed: category={}, count=0, durationMs={}",
                    serviceCategory,
                    elapsedMs(startNanos));
            return List.of();
        }

        ZoneId zone = outpatientProperties.clinicTimezone();
        LocalDate baseDate = LocalDate.ofInstant(clock.instant(), zone);
        Instant firstStart = ZonedDateTime.of(baseDate.plusDays(5), LocalTime.of(10, 30), zone)
                .toInstant();
        Instant firstEnd = firstStart.plusSeconds(30 * 60L);
        Instant secondStart = ZonedDateTime.of(baseDate.plusDays(14), LocalTime.of(14, 0), zone)
                .toInstant();
        Instant secondEnd = secondStart.plusSeconds(30 * 60L);

        List<FhirAppointmentSummary> results = List.of(
                new FhirAppointmentSummary(
                        "mock-appt-spine-md",
                        "booked",
                        firstStart,
                        firstEnd,
                        "Follow-up & imaging review",
                        "Follow-up & imaging review",
                        List.of("Appointment"),
                        List.of("Spine Consultation"),
                        List.of("Orthopedic Spine"),
                        List.of("Follow-up & imaging review"),
                        PRAC_THORNE_ID,
                        "Dr. Marcus Thorne, MD",
                        LOC_SPINE_CLINIC_ID,
                        "Jefferson Spine Clinic",
                        false),
                new FhirAppointmentSummary(
                        "mock-appt-spine-pa",
                        "booked",
                        secondStart,
                        secondEnd,
                        "Care plan & recovery check-in",
                        "Video Visit",
                        List.of("Appointment"),
                        List.of("Spine Telehealth Follow-Up"),
                        List.of("Orthopedic Spine"),
                        List.of("Care plan check-in"),
                        PRAC_PATEL_ID,
                        "Maya Patel, PA-C",
                        LOC_TELEHEALTH_ID,
                        "Jefferson Video Visit — Spine",
                        true));
        log.debug(
                "Mock FHIR Appointment search completed: category={}, count={}, durationMs={}",
                serviceCategory,
                results.size(),
                elapsedMs(startNanos));
        return results;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     */
    @Override
    public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, String bearerToken) {
        long startNanos = System.nanoTime();
        Optional<FhirPractitionerDetails> result = Optional.ofNullable(PRACTITIONERS.get(practitionerId));
        log.debug(
                "Mock FHIR Practitioner read completed: found={}, durationMs={}",
                result.isPresent(),
                elapsedMs(startNanos));
        return result;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     */
    @Override
    public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(String practitionerId, String bearerToken) {
        long startNanos = System.nanoTime();
        List<FhirPractitionerRoleDetails> results = PRACTITIONER_ROLES.getOrDefault(practitionerId, List.of());
        log.debug(
                "Mock FHIR PractitionerRole search completed: count={}, durationMs={}",
                results.size(),
                elapsedMs(startNanos));
        return results;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     */
    @Override
    public Optional<FhirLocationDetails> fetchLocation(String locationId, String bearerToken) {
        long startNanos = System.nanoTime();
        Optional<FhirLocationDetails> result = Optional.ofNullable(LOCATIONS.get(locationId));
        log.debug(
                "Mock FHIR Location read completed: found={}, durationMs={}",
                result.isPresent(),
                elapsedMs(startNanos));
        return result;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     */
    @Override
    public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, String bearerToken) {
        long startNanos = System.nanoTime();
        if (!MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID.equals(fhirPatientId)) {
            log.debug("Mock FHIR ServiceRequest search completed: count=0, durationMs={}", elapsedMs(startNanos));
            return List.of();
        }
        Instant authored = clock.instant().minusSeconds(4L * 24 * 60 * 60);
        List<FhirReferralSummary> results = List.of(new FhirReferralSummary(
                "mock-ref-spine-jordan",
                "active",
                authored,
                "Dr. Hannah Lee, MD (Primary Care)",
                List.of("Referral"),
                List.of("Spine Consultation"),
                List.of("Jefferson Spine Clinic — Dr. Marcus Thorne, MD"),
                "Initial lumbar evaluation and care plan review"));
        log.debug(
                "Mock FHIR ServiceRequest search completed: count={}, durationMs={}",
                results.size(),
                elapsedMs(startNanos));
        return results;
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
