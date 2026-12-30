package edu.jefferson.spine.fhir;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Pure filtering, sorting, and display-label fallback helpers shared across appointment-based FHIR
 * R4 domain services.
 *
 * <p><strong>Data Provenance:</strong> Operates solely on in-memory FHIR R4 DTOs
 * ({@link FhirAppointmentSummary}, {@link FhirPractitionerDetails},
 * {@link FhirPractitionerRoleDetails}, {@link FhirLocationDetails}, {@link FhirReferralSummary})
 * retrieved via {@link FhirOutpatientGateway}. Performs zero I/O and zero UI date/HTML formatting.
 */
public final class FhirAppointments {

    /** Active upcoming FHIR {@code Appointment.status} codes shared by outpatient workflows. */
    public static final Set<String> ACTIVE_APPOINTMENT_STATUSES = Set.of("booked", "arrived", "checked-in");

    private static final Duration DEFAULT_APPOINTMENT_DURATION = Duration.ofMinutes(60);

    private FhirAppointments() {}

    /**
     * Filters to active upcoming appointments whose effective end instant is strictly after
     * {@code now}, sorted chronologically by start instant.
     *
     * <p><strong>Preconditions:</strong> {@code now} must be supplied from an injectable UTC clock
     * for deterministic cutoff behavior.
     *
     * @param appointments raw FHIR appointment summaries
     * @param now current cutoff instant
     * @return immutable upcoming appointment list ordered earliest-first
     */
    public static List<FhirAppointmentSummary> filterAndSortUpcoming(
            List<FhirAppointmentSummary> appointments, Instant now) {
        return appointments.stream()
                .filter(appt ->
                        ACTIVE_APPOINTMENT_STATUSES.contains(appt.status().toLowerCase(Locale.ROOT)))
                .filter(appt -> appt.start() != null)
                .filter(appt -> effectiveEnd(appt).isAfter(now))
                .sorted(Comparator.comparing(FhirAppointments::requireStart))
                .toList();
    }

    /**
     * Filters to {@code fulfilled} appointments with a non-null start instant, sorted reverse
     * chronologically (most recent first).
     *
     * @param appointments raw FHIR appointment summaries
     * @return immutable completed appointment list ordered latest-first
     */
    public static List<FhirAppointmentSummary> filterAndSortFulfilledDescending(
            List<FhirAppointmentSummary> appointments) {
        return appointments.stream()
                .filter(appt -> "fulfilled".equalsIgnoreCase(appt.status()))
                .filter(appt -> appt.start() != null)
                .sorted(Comparator.comparing(FhirAppointments::requireStart).reversed())
                .toList();
    }

    /**
     * Returns the appointment's end instant, falling back to {@code start + 60 minutes} when
     * {@link FhirAppointmentSummary#end()} is {@code null}.
     *
     * <p><strong>Preconditions:</strong> {@link FhirAppointmentSummary#start()} must be non-null.
     *
     * @param appointment appointment summary
     * @return effective end instant
     * @throws IllegalStateException if {@code appointment.start()} is {@code null}
     */
    public static Instant effectiveEnd(FhirAppointmentSummary appointment) {
        Instant end = appointment.end();
        if (end != null) {
            return end;
        }
        return requireStart(appointment).plus(DEFAULT_APPOINTMENT_DURATION);
    }

    /**
     * Extracts a non-null start instant from an appointment already filtered to contain one.
     *
     * <p><strong>Preconditions:</strong> Call only on appointments guaranteed to have a non-null
     * {@link FhirAppointmentSummary#start()} (such as results of
     * {@link #filterAndSortUpcoming(List, Instant)} or
     * {@link #filterAndSortFulfilledDescending(List)}).
     *
     * @param appointment appointment summary
     * @return non-null start instant
     * @throws IllegalStateException if {@code appointment.start()} is {@code null}
     */
    public static Instant requireStart(FhirAppointmentSummary appointment) {
        Instant start = appointment.start();
        if (start == null) {
            throw new IllegalStateException("Filtered appointment missing start instant");
        }
        return start;
    }

    /**
     * Looks up the fetched {@link FhirLocationDetails} for an appointment's location ID, or
     * {@code null} when unreferenced or absent from {@code locations}.
     *
     * @param appointment appointment summary
     * @param locations fetched location map keyed by FHIR {@code Location.id}
     * @return matching location details, or {@code null}
     */
    public static @Nullable FhirLocationDetails locationFor(
            FhirAppointmentSummary appointment, Map<String, FhirLocationDetails> locations) {
        String locationId = appointment.locationId();
        return locationId != null ? locations.get(locationId) : null;
    }

    /**
     * Resolves the clinic display name, preferring a non-blank {@code Location.name} over the
     * appointment's participant location display text.
     *
     * @param appointment appointment summary
     * @param location fetched {@code Location} details, or {@code null}
     * @return preferred clinic name, or {@code null} if neither source has text
     */
    public static @Nullable String resolveClinicName(
            FhirAppointmentSummary appointment, @Nullable FhirLocationDetails location) {
        if (location != null) {
            String locationName = location.name();
            if (locationName != null && !locationName.isBlank()) {
                return locationName;
            }
        }
        return appointment.locationDisplay();
    }

    /**
     * Resolves the clinician display name, preferring a non-blank {@code Practitioner.name}, then
     * the appointment's actor display text, and finally {@code fallbackTeamName}.
     *
     * @param appointment appointment summary
     * @param practitioner fetched {@code Practitioner} details, or {@code null}
     * @param fallbackTeamName domain-specific fallback team name when both FHIR sources are blank
     * @return non-null clinician or care-team display name
     */
    public static String resolveClinicianName(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            String fallbackTeamName) {
        if (practitioner != null) {
            String practitionerName = practitioner.displayName();
            if (practitionerName != null && !practitionerName.isBlank()) {
                return practitionerName;
            }
        }
        String actorDisplay = appointment.practitionerDisplay();
        if (actorDisplay != null && !actorDisplay.isBlank()) {
            return actorDisplay;
        }
        return fallbackTeamName;
    }

    /**
     * Selects the best role/specialty subtitle from {@code PractitionerRole} entries (prioritizing
     * any specialty accepted by {@code preferredSpecialtyMatcher}), falling back to appointment
     * specialties.
     *
     * @param appointment appointment summary supplying fallback specialty labels
     * @param roles fetched {@code PractitionerRole} records for the appointment's practitioner
     * @param preferredSpecialtyMatcher domain predicate matching preferred specialty labels
     * @return combined role/specialty label (e.g., {@code "Physician · Orthopedic Spine"}), a
     *     single role or specialty label, or {@code null} if none exist
     */
    public static @Nullable String resolveRoleOrSpecialty(
            FhirAppointmentSummary appointment,
            List<FhirPractitionerRoleDetails> roles,
            Predicate<String> preferredSpecialtyMatcher) {
        String fallbackRole = null;
        String fallbackSpecialty = null;

        for (FhirPractitionerRoleDetails role : roles) {
            String firstRole = firstPresent(role.roles());
            if (fallbackRole == null && firstRole != null) {
                fallbackRole = firstRole;
            }
            for (String specialty : role.specialties()) {
                if (fallbackSpecialty == null && !specialty.isBlank()) {
                    fallbackSpecialty = specialty;
                }
                if (preferredSpecialtyMatcher.test(specialty)) {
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
        return firstPresent(appointment.specialties());
    }

    /**
     * Selects the most recently authored {@code active} referral matching {@code referralMatcher}.
     *
     * @param referrals fetched FHIR {@code ServiceRequest} referral summaries
     * @param referralMatcher domain predicate determining whether a referral belongs to the feature
     * @return newest matching active referral, or {@code null} if none match
     */
    public static @Nullable FhirReferralSummary selectNewestActiveReferral(
            List<FhirReferralSummary> referrals, Predicate<FhirReferralSummary> referralMatcher) {
        return referrals.stream()
                .filter(ref -> "active".equalsIgnoreCase(ref.status()))
                .filter(referralMatcher)
                .max(Comparator.comparing(
                        FhirReferralSummary::authoredOn, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    /**
     * Maps a matched FHIR appointment and its enriched practitioner/location details into a
     * domain-neutral {@link FhirResolvedUpcomingVisit}.
     *
     * <p><strong>Data Provenance:</strong> Pure transformation over in-memory FHIR R4 DTOs
     * retrieved via {@link FhirOutpatientGateway}. Performs zero I/O or UI formatting.
     *
     * <p><strong>Preconditions:</strong> Call only on appointments guaranteed to have a non-null
     * {@link FhirAppointmentSummary#start()} (such as results of
     * {@link #filterAndSortUpcoming(List, Instant)}).
     *
     * @param appointment matched upcoming appointment summary
     * @param practitioner fetched {@code Practitioner} details, or {@code null}
     * @param roles fetched {@code PractitionerRole} records for the appointment's practitioner
     * @param location fetched {@code Location} details, or {@code null}
     * @param classifier domain classifier used for specialty-label preference and telehealth
     *     detection
     * @param fallbackTeamName fallback care-team name when both practitioner and actor display are
     *     blank
     * @return resolved upcoming visit DTO
     * @throws IllegalStateException if {@code appointment.start()} is {@code null}
     */
    public static FhirResolvedUpcomingVisit toResolvedUpcomingVisit(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location,
            FhirVisitClassifier classifier,
            String fallbackTeamName) {
        String clinicianName = resolveClinicianName(appointment, practitioner, fallbackTeamName);
        String roleOrSpecialty = resolveRoleOrSpecialty(appointment, roles, classifier::matchesSpecialtyLabel);
        String clinicName = resolveClinicName(appointment, location);
        boolean telehealth = classifier.isTelehealthVisit(appointment, location);
        String streetAddress = location != null ? blankToNull(location.streetAddress()) : null;
        String formattedAddress = location != null ? blankToNull(location.formattedAddress()) : null;
        String clinicPhone = location != null ? blankToNull(location.phone()) : null;
        String visitSummary = firstNonBlank(appointment.appointmentType(), appointment.description());

        return new FhirResolvedUpcomingVisit(
                appointment.fhirId(),
                appointment.status(),
                requireStart(appointment),
                appointment.end(),
                clinicianName,
                roleOrSpecialty,
                clinicName,
                streetAddress,
                formattedAddress,
                clinicPhone,
                visitSummary,
                telehealth);
    }

    /**
     * Maps a matched active FHIR {@code ServiceRequest} summary into a domain-neutral
     * {@link FhirResolvedActiveReferral}.
     *
     * <p><strong>Data Provenance:</strong> Pure transformation over an in-memory
     * {@link FhirReferralSummary} retrieved from FHIR R4 {@code ServiceRequest} via
     * {@link FhirOutpatientGateway}. Performs zero I/O or UI formatting.
     *
     * @param referral matched active referral summary
     * @return resolved active referral DTO
     */
    public static FhirResolvedActiveReferral toResolvedActiveReferral(FhirReferralSummary referral) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = firstNonBlank(codeText, referral.reasonText());
        return new FhirResolvedActiveReferral(
                referral.fhirId(), referral.requesterDisplay(), targetDisplay, description, referral.authoredOn());
    }

    /**
     * Returns {@code first} when non-null and non-blank, otherwise {@code second} when non-null and
     * non-blank, or {@code null} if both are empty.
     *
     * @param first preferred candidate text
     * @param second fallback candidate text
     * @return first non-blank value, or {@code null}
     */
    public static @Nullable String firstNonBlank(@Nullable String first, @Nullable String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return null;
    }

    /**
     * Normalizes a {@code null} or blank string to {@code null}, otherwise returning {@code value}
     * unchanged.
     *
     * @param value candidate string
     * @return {@code value} when non-blank, or {@code null}
     */
    public static @Nullable String blankToNull(@Nullable String value) {
        return value != null && !value.isBlank() ? value : null;
    }

    /**
     * Strips leading and trailing Unicode whitespace (including space separators such as
     * non-breaking space {@code U+00A0}) from {@code value}, returning {@code null} when
     * {@code value} is {@code null} or blank.
     *
     * @param value candidate string
     * @return Unicode-stripped non-empty string, or {@code null}
     */
    public static @Nullable String stripToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        int start = 0;
        int end = value.length();
        while (start < end) {
            int cp = value.codePointAt(start);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) {
                break;
            }
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = value.codePointBefore(end);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return start == end ? null : value.substring(start, end);
    }

    /**
     * Produces a canonical clinic-name lookup key by collapsing all Unicode whitespace and space
     * separators ({@code [\s\p{Z}]+}) to single ASCII spaces, stripping edges, and lowercasing
     * with {@link Locale#ROOT}.
     *
     * @param clinicName non-null clinic or location name
     * @return normalized deduplication key
     */
    public static String normalizeClinicKey(String clinicName) {
        return clinicName.replaceAll("[\\s\\p{Z}]+", " ").strip().toLowerCase(Locale.ROOT);
    }

    private static @Nullable String firstPresent(List<String> values) {
        for (String value : values) {
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
