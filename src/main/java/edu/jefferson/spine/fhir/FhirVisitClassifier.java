package edu.jefferson.spine.fhir;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Shared configurable OR-match inclusion and higher-precedence exclusion classifier for FHIR
 * appointments, scheduled surgeries, and active referrals.
 *
 * <p><strong>Data Provenance:</strong> Pure in-memory evaluator operating on immutable
 * {@link FhirVisitClassificationRules} and transient FHIR DTOs returned by
 * {@link FhirOutpatientGateway}. Performs zero network or database access and stores no patient
 * data.
 *
 * <p><strong>Matching Rules:</strong> Exclusions always take precedence over inclusions and exact
 * ID overrides across appointments and referrals. Short tokens of length {@code <= 3} and
 * {@code &} abbreviations (such as {@code "PT"}, {@code "OT"}, and {@code "PM&R"}) match on
 * word boundaries via {@link FhirTermMatcher}.
 */
public final class FhirVisitClassifier {

    private static final Pattern CREDENTIAL_SEPARATOR_PATTERN = Pattern.compile("[,;\\s]+");
    private static final Pattern CREDENTIAL_TOKEN_PATTERN = Pattern.compile("[A-Z]{2,}(?:[/-][A-Z]+)*");
    private static final Set<String> PHYSICAL_THERAPY_CREDENTIALS = Set.of("DPT", "MPT", "PTA");
    private static final Set<String> OCCUPATIONAL_THERAPY_CREDENTIALS = Set.of("OTD", "OTR", "OTR/L", "COTA");

    private final FhirVisitClassificationRules rules;
    private final MatchOptions matchOptions;
    private final List<FhirTermMatcher> departmentMatchers;
    private final List<FhirTermMatcher> specialtyMatchers;
    private final List<FhirTermMatcher> serviceTypeMatchers;
    private final List<FhirTermMatcher> explicitReasonMatchers;
    private final List<FhirTermMatcher> practitionerNameMatchers;
    private final List<FhirTermMatcher> referralKeywordMatchers;
    private final List<FhirTermMatcher> exclusionMatchers;
    private final List<FhirTermMatcher> telehealthMatchers;
    private final boolean excludePhysicalTherapyCredentials;
    private final boolean excludeOccupationalTherapyCredentials;

    /**
     * Domain-specific field-inclusion and override matching toggles preserving exact matching
     * semantics across specialty classifiers.
     *
     * <p><strong>Data Provenance:</strong> Pure in-memory configuration flags; stores no PHI.
     *
     * @param includeRoleTitlesInSpecialty when {@code true}, {@code PractitionerRole.code} role
     *     titles are also evaluated against {@code specialtyMatchers}
     * @param includeAppointmentTypeInServiceType when {@code true},
     *     {@code Appointment.appointmentType} is also evaluated against {@code serviceTypeMatchers}
     * @param includeExplicitReasonKeywords when {@code true}, {@code Appointment.reasonCode} values
     *     are evaluated against configured department/specialty/service-type terms excluding bare
     *     {@code "Pain"} so symptom-only reasons do not misclassify non-pain visits
     * @param exactPractitionerNameMatch when {@code true}, {@code rules.practitionerNames()}
     *     requires an exact case-insensitive match rather than substring matching
     */
    public record MatchOptions(
            boolean includeRoleTitlesInSpecialty,
            boolean includeAppointmentTypeInServiceType,
            boolean includeExplicitReasonKeywords,
            boolean exactPractitionerNameMatch) {

        /**
         * Creates options with explicit reason-keyword matching and exact practitioner-name
         * matching disabled.
         *
         * @param includeRoleTitlesInSpecialty when {@code true}, checks role titles as specialties
         * @param includeAppointmentTypeInServiceType when {@code true}, checks appointment type as
         *     service type
         */
        public MatchOptions(boolean includeRoleTitlesInSpecialty, boolean includeAppointmentTypeInServiceType) {
            this(includeRoleTitlesInSpecialty, includeAppointmentTypeInServiceType, false, false);
        }
    }

    public FhirVisitClassifier(FhirVisitClassificationRules rules, MatchOptions matchOptions) {
        this.rules = rules;
        this.matchOptions = matchOptions;
        this.departmentMatchers = FhirTermMatcher.compile(rules.departmentNames());
        this.specialtyMatchers = FhirTermMatcher.compile(rules.specialties());
        this.serviceTypeMatchers = FhirTermMatcher.compile(rules.serviceTypes());
        this.explicitReasonMatchers = matchOptions.includeExplicitReasonKeywords()
                ? FhirTermMatcher.compile(Stream.of(rules.departmentNames(), rules.specialties(), rules.serviceTypes())
                        .flatMap(List::stream)
                        .filter(term -> !term.trim().equalsIgnoreCase("pain"))
                        .distinct()
                        .toList())
                : List.of();
        this.practitionerNameMatchers = FhirTermMatcher.compile(rules.practitionerNames());
        this.referralKeywordMatchers = FhirTermMatcher.compile(rules.referralKeywords());
        this.exclusionMatchers = FhirTermMatcher.compile(rules.exclusions());
        this.telehealthMatchers = FhirTermMatcher.compile(rules.telehealthKeywords());
        this.excludePhysicalTherapyCredentials =
                FhirTermMatcher.matchesAny(this.exclusionMatchers, List.of("PT", "Physical Therapy"));
        this.excludeOccupationalTherapyCredentials =
                FhirTermMatcher.matchesAny(this.exclusionMatchers, List.of("OT", "Occupational Therapy"));
    }

    /**
     * Returns whether an appointment matches inclusion rules without hitting any higher-precedence
     * exclusion rule.
     *
     * @param appointment appointment summary to evaluate
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries for the appointment's practitioner
     * @param location optional enriched {@code Location} details
     * @return {@code true} if the appointment matches and is not excluded
     */
    public boolean matchesAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        if (isExcludedAppointment(appointment, practitioner, roles, location)) {
            return false;
        }
        return matchesAppointmentInclusion(appointment, practitioner, roles, location);
    }

    /**
     * Returns whether an appointment matches any higher-precedence exclusion term (used both
     * before location reads and again after fetching {@code Location.name}).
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
        return isExcludedAppointment(appointment, null, roles, location);
    }

    /**
     * Returns whether an appointment matches any higher-precedence exclusion term across
     * appointment fields, enriched {@code Practitioner} qualifications/credentials,
     * {@code PractitionerRole} details, and enriched {@code Location.name}.
     *
     * <p><strong>Matching Rules:</strong> Ordinary practitioner names are never scanned for
     * exclusions; only structured {@code Practitioner.qualifications} and ALL-CAPS credential
     * tokens following a comma in display names are evaluated, expanding unambiguous therapy
     * credentials ({@code DPT}/{@code MPT}/{@code PTA} and
     * {@code OTD}/{@code OTR}/{@code OTR/L}/{@code COTA}) when matching exclusions are configured.
     *
     * @param appointment appointment summary to check
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries
     * @param location optional enriched {@code Location} details
     * @return {@code true} if excluded by any configured exclusion term
     */
    public boolean isExcludedAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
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
        addCredentialTokens(textToCheck, appointment.practitionerDisplay());
        if (practitioner != null) {
            addCredentialTokens(textToCheck, practitioner.displayName());
            for (String qualification : practitioner.qualifications()) {
                addCredentialOrSynonym(textToCheck, qualification);
            }
        }
        for (FhirPractitionerRoleDetails role : roles) {
            textToCheck.addAll(role.roles());
            textToCheck.addAll(role.specialties());
            textToCheck.addAll(role.locationDisplays());
        }
        if (location != null) {
            addIfPresent(textToCheck, location.name());
        }
        return FhirTermMatcher.matchesAny(exclusionMatchers, textToCheck);
    }

    /**
     * Returns whether an active {@code ServiceRequest} referral matches referral keywords without
     * hitting any higher-precedence exclusion rule.
     *
     * @param referral active referral summary
     * @return {@code true} if classified as a matching referral
     */
    public boolean matchesReferral(FhirReferralSummary referral) {
        List<String> textToCheck = new ArrayList<>();
        textToCheck.addAll(referral.categories());
        textToCheck.addAll(referral.codes());
        textToCheck.addAll(referral.performerDisplays());
        addIfPresent(textToCheck, referral.reasonText());

        if (FhirTermMatcher.matchesAny(exclusionMatchers, textToCheck)) {
            return false;
        }
        return FhirTermMatcher.matchesAny(referralKeywordMatchers, textToCheck);
    }

    /**
     * Returns whether a single specialty or role string matches the configured specialty or
     * department keywords (used to select the most relevant role label for display).
     *
     * @param text specialty or role label, or {@code null}
     * @return {@code true} if the label matches configured specialties or department names
     */
    public boolean matchesSpecialtyLabel(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        List<String> single = List.of(text);
        return FhirTermMatcher.matchesAny(specialtyMatchers, single)
                || FhirTermMatcher.matchesAny(departmentMatchers, single);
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
        return FhirTermMatcher.matchesAny(telehealthMatchers, textToCheck);
    }

    private boolean matchesAppointmentInclusion(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        if (FhirTermMatcher.matchesExactId(rules.locationIds(), appointment.locationId())) {
            return true;
        }
        if (location != null && FhirTermMatcher.matchesExactId(rules.locationIds(), location.fhirId())) {
            return true;
        }
        if (FhirTermMatcher.matchesExactId(rules.practitionerIds(), appointment.practitionerId())) {
            return true;
        }
        if (practitioner != null && FhirTermMatcher.matchesExactId(rules.practitionerIds(), practitioner.fhirId())) {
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
            if (role.locationIds().stream().anyMatch(id -> FhirTermMatcher.matchesExactId(rules.locationIds(), id))) {
                return true;
            }
        }
        if (FhirTermMatcher.matchesAny(departmentMatchers, departmentTexts)) {
            return true;
        }

        List<String> specialtyTexts = new ArrayList<>(appointment.specialties());
        for (FhirPractitionerRoleDetails role : roles) {
            specialtyTexts.addAll(role.specialties());
            if (matchOptions.includeRoleTitlesInSpecialty()) {
                specialtyTexts.addAll(role.roles());
            }
        }
        if (FhirTermMatcher.matchesAny(specialtyMatchers, specialtyTexts)) {
            return true;
        }

        List<String> serviceTypeTexts = new ArrayList<>(appointment.serviceTypes());
        if (matchOptions.includeAppointmentTypeInServiceType()) {
            addIfPresent(serviceTypeTexts, appointment.appointmentType());
        }
        if (FhirTermMatcher.matchesAny(serviceTypeMatchers, serviceTypeTexts)) {
            return true;
        }

        if (matchOptions.includeExplicitReasonKeywords()
                && FhirTermMatcher.matchesAny(explicitReasonMatchers, appointment.reasons())) {
            return true;
        }

        if (matchOptions.exactPractitionerNameMatch()) {
            if (FhirTermMatcher.matchesExactId(rules.practitionerNames(), appointment.practitionerDisplay())) {
                return true;
            }
            return practitioner != null
                    && FhirTermMatcher.matchesExactId(rules.practitionerNames(), practitioner.displayName());
        }

        List<String> practitionerTexts = new ArrayList<>();
        addIfPresent(practitionerTexts, appointment.practitionerDisplay());
        if (practitioner != null) {
            addIfPresent(practitionerTexts, practitioner.displayName());
        }
        return FhirTermMatcher.matchesAny(practitionerNameMatchers, practitionerTexts);
    }

    private void addCredentialTokens(List<String> target, @Nullable String displayName) {
        if (displayName == null) {
            return;
        }
        int commaIndex = displayName.indexOf(',');
        if (commaIndex < 0 || commaIndex + 1 >= displayName.length()) {
            return;
        }
        String suffix = displayName.substring(commaIndex + 1);
        for (String token : CREDENTIAL_SEPARATOR_PATTERN.split(suffix, -1)) {
            if (CREDENTIAL_TOKEN_PATTERN.matcher(token).matches()) {
                addCredentialOrSynonym(target, token);
            }
        }
    }

    private void addCredentialOrSynonym(List<String> target, @Nullable String rawCredential) {
        if (rawCredential == null || rawCredential.isBlank()) {
            return;
        }
        String trimmed = rawCredential.trim();
        target.add(trimmed);
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (excludePhysicalTherapyCredentials && PHYSICAL_THERAPY_CREDENTIALS.contains(upper)) {
            target.add("PT");
            target.add("Physical Therapy");
        }
        if (excludeOccupationalTherapyCredentials && OCCUPATIONAL_THERAPY_CREDENTIALS.contains(upper)) {
            target.add("OT");
            target.add("Occupational Therapy");
        }
    }

    private static void addIfPresent(List<String> target, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            target.add(value);
        }
    }
}
