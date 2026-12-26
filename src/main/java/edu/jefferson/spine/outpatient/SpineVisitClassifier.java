package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable OR-match inclusion lists and higher-precedence exclusion rules across
 * FHIR clinic appointments, scheduled surgeries, and active referrals.
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in {@link OutpatientProperties}
 * against transient DTOs returned by {@code FhirOutpatientGateway}. Stores no patient data.
 *
 * <p><strong>Matching Rules:</strong> Exclusions always take precedence over inclusions across all
 * three item types so Physical Therapy, PT, Occupational Therapy, Pain Management, Pain Center,
 * and Anesthesiology items never appear as Spine Visits or spine surgeries. Short tokens of length
 * {@code <= 3} (such as {@code "PT"}) match on word boundaries to avoid substring false positives
 * (for example, {@code "Optometry"} or {@code "Department"}).
 */
@Component
public class SpineVisitClassifier {

    private final OutpatientProperties.Classification rules;
    private final List<TermMatcher> departmentMatchers;
    private final List<TermMatcher> specialtyMatchers;
    private final List<TermMatcher> serviceTypeMatchers;
    private final List<TermMatcher> practitionerNameMatchers;
    private final List<TermMatcher> referralKeywordMatchers;
    private final List<TermMatcher> exclusionMatchers;
    private final List<TermMatcher> telehealthMatchers;

    /**
     * Creates the classifier from configured outpatient classification properties.
     *
     * @param outpatientProperties outpatient configuration containing classification lists
     */
    public SpineVisitClassifier(OutpatientProperties outpatientProperties) {
        this.rules = outpatientProperties.classification();
        this.departmentMatchers = compile(rules.departmentNames());
        this.specialtyMatchers = compile(rules.specialties());
        this.serviceTypeMatchers = compile(rules.serviceTypes());
        this.practitionerNameMatchers = compile(rules.practitionerNames());
        this.referralKeywordMatchers = compile(rules.referralKeywords());
        this.exclusionMatchers = compile(rules.exclusions());
        this.telehealthMatchers = compile(rules.telehealthKeywords());
    }

    /**
     * Returns whether an appointment (clinic visit or scheduled surgery) matches spine inclusion
     * rules without hitting any higher-precedence exclusion rule.
     *
     * @param appointment appointment summary to evaluate
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries for the appointment's practitioner
     * @param location optional enriched {@code Location} details
     * @return {@code true} if the appointment is classified as spine care and not excluded
     */
    public boolean isSpineAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        if (isExcludedAppointment(appointment, roles, location)) {
            return false;
        }
        return matchesAppointmentInclusion(appointment, practitioner, roles, location);
    }

    /**
     * Returns whether an appointment matches any higher-precedence exclusion term (used both
     * before Stage 3 location reads and again after Stage 3 fetches {@code Location.name}).
     *
     * @param appointment appointment summary to check
     * @param roles enriched {@code PractitionerRole} entries
     * @param location optional enriched {@code Location} details
     * @return {@code true} if excluded by any configured exclusion term
     */
    public boolean isExcludedAppointment(
            FhirAppointmentSummary appointment,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        List<String> textToCheck = new ArrayList<>();
        addIfPresent(textToCheck, appointment.description());
        addIfPresent(textToCheck, appointment.appointmentType());
        addIfPresent(textToCheck, appointment.locationDisplay());
        textToCheck.addAll(appointment.serviceCategories());
        textToCheck.addAll(appointment.serviceTypes());
        textToCheck.addAll(appointment.specialties());
        textToCheck.addAll(appointment.reasons());
        for (FhirPractitionerRoleDetails role : roles) {
            textToCheck.addAll(role.roles());
            textToCheck.addAll(role.specialties());
            textToCheck.addAll(role.locationDisplays());
        }
        if (location != null) {
            addIfPresent(textToCheck, location.name());
        }
        return matchesAny(exclusionMatchers, textToCheck);
    }

    /**
     * Returns whether an active {@code ServiceRequest} referral matches spine referral rules and
     * does not hit any higher-precedence exclusion rule.
     *
     * @param referral active referral summary
     * @return {@code true} if classified as an active spine referral
     */
    public boolean isSpineReferral(FhirReferralSummary referral) {
        List<String> textToCheck = new ArrayList<>();
        textToCheck.addAll(referral.categories());
        textToCheck.addAll(referral.codes());
        textToCheck.addAll(referral.performerDisplays());
        addIfPresent(textToCheck, referral.reasonText());

        if (matchesAny(exclusionMatchers, textToCheck)) {
            return false;
        }
        return matchesAny(referralKeywordMatchers, textToCheck);
    }

    /**
     * Returns whether a single specialty or role string matches the configured spine specialty
     * keywords (used to select the most relevant role label for display).
     *
     * @param text specialty or role label
     * @return {@code true} if the label matches configured spine specialties or department names
     */
    public boolean matchesSpineSpecialtyLabel(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        List<String> single = List.of(text);
        return matchesAny(specialtyMatchers, single) || matchesAny(departmentMatchers, single);
    }

    /**
     * Returns whether structured FHIR flags or configured telehealth keywords indicate a
     * video/telehealth visit.
     *
     * @param appointment appointment summary
     * @param location optional enriched {@code Location} details
     * @return {@code true} when telehealth is detected
     */
    public boolean isTelehealthVisit(FhirAppointmentSummary appointment, @Nullable FhirLocationDetails location) {
        if (appointment.virtualIndicator()) {
            return true;
        }
        if (location != null && location.virtualLocation()) {
            return true;
        }
        List<String> textToCheck = new ArrayList<>();
        addIfPresent(textToCheck, appointment.description());
        addIfPresent(textToCheck, appointment.appointmentType());
        addIfPresent(textToCheck, appointment.locationDisplay());
        textToCheck.addAll(appointment.serviceTypes());
        if (location != null) {
            addIfPresent(textToCheck, location.name());
        }
        return matchesAny(telehealthMatchers, textToCheck);
    }

    private boolean matchesAppointmentInclusion(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        if (matchesExactId(rules.locationIds(), appointment.locationId())) {
            return true;
        }
        if (location != null && matchesExactId(rules.locationIds(), location.fhirId())) {
            return true;
        }
        if (matchesExactId(rules.practitionerIds(), appointment.practitionerId())) {
            return true;
        }
        if (practitioner != null && matchesExactId(rules.practitionerIds(), practitioner.fhirId())) {
            return true;
        }

        List<String> departmentTexts = new ArrayList<>();
        addIfPresent(departmentTexts, appointment.locationDisplay());
        addIfPresent(departmentTexts, appointment.description());
        if (location != null) {
            addIfPresent(departmentTexts, location.name());
        }
        for (FhirPractitionerRoleDetails role : roles) {
            departmentTexts.addAll(role.locationDisplays());
            if (role.locationIds().stream().anyMatch(id -> matchesExactId(rules.locationIds(), id))) {
                return true;
            }
        }
        if (matchesAny(departmentMatchers, departmentTexts)) {
            return true;
        }

        List<String> specialtyTexts = new ArrayList<>(appointment.specialties());
        for (FhirPractitionerRoleDetails role : roles) {
            specialtyTexts.addAll(role.specialties());
        }
        if (matchesAny(specialtyMatchers, specialtyTexts)) {
            return true;
        }

        if (matchesAny(serviceTypeMatchers, appointment.serviceTypes())) {
            return true;
        }

        List<String> practitionerTexts = new ArrayList<>();
        addIfPresent(practitionerTexts, appointment.practitionerDisplay());
        if (practitioner != null) {
            addIfPresent(practitionerTexts, practitioner.displayName());
        }
        return matchesAny(practitionerNameMatchers, practitionerTexts);
    }

    private static boolean matchesExactId(List<String> configuredIds, @Nullable String candidate) {
        if (configuredIds.isEmpty() || candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        for (String id : configuredIds) {
            if (id.equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAny(List<TermMatcher> matchers, List<String> candidates) {
        if (matchers.isEmpty() || candidates.isEmpty()) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            for (TermMatcher matcher : matchers) {
                if (matcher.matches(candidate)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<TermMatcher> compile(List<String> terms) {
        return terms.stream()
                .filter(t -> t != null && !t.isBlank())
                .map(String::trim)
                .map(TermMatcher::of)
                .toList();
    }

    private static void addIfPresent(List<String> target, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            target.add(value);
        }
    }

    private static final class TermMatcher {
        private final String lowerTerm;
        private final @Nullable Pattern boundaryPattern;

        private TermMatcher(String lowerTerm, @Nullable Pattern boundaryPattern) {
            this.lowerTerm = lowerTerm;
            this.boundaryPattern = boundaryPattern;
        }

        static TermMatcher of(String rawTerm) {
            if (rawTerm.length() <= 3) {
                Pattern pattern =
                        Pattern.compile("(?i)(?<![\\p{Alnum}])" + Pattern.quote(rawTerm) + "(?![\\p{Alnum}])");
                return new TermMatcher(rawTerm.toLowerCase(Locale.ROOT), pattern);
            }
            return new TermMatcher(rawTerm.toLowerCase(Locale.ROOT), null);
        }

        boolean matches(String candidate) {
            if (boundaryPattern != null) {
                return boundaryPattern.matcher(candidate).find();
            }
            return candidate.toLowerCase(Locale.ROOT).contains(lowerTerm);
        }
    }
}
