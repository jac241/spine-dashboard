package edu.jefferson.spine.physicaltherapy;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirTermMatcher;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable OR-match inclusion lists and higher-precedence exclusion rules across
 * FHIR outpatient Physical Therapy appointments and active referrals.
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in
 * {@link PhysicalTherapyProperties} against transient DTOs returned by
 * {@code FhirOutpatientGateway}. Stores no patient data and executes no network or database calls.
 *
 * <p><strong>Matching Rules:</strong> Matches all outpatient Physical Therapy without requiring
 * {@code "Spine"}. Exclusions ({@code Occupational Therapy}, {@code OT}, {@code Physical Medicine},
 * {@code PM&R}) always take precedence over inclusions and exact ID overrides. Short tokens of
 * length {@code <= 3} (such as {@code "PT"} and {@code "OT"}) and abbreviations like
 * {@code "PM&R"} match on word boundaries via {@link FhirTermMatcher}.
 */
@Component
public class PhysicalTherapyVisitClassifier {

    private final PhysicalTherapyProperties.Classification rules;
    private final List<FhirTermMatcher> departmentMatchers;
    private final List<FhirTermMatcher> specialtyMatchers;
    private final List<FhirTermMatcher> serviceTypeMatchers;
    private final List<FhirTermMatcher> practitionerNameMatchers;
    private final List<FhirTermMatcher> referralKeywordMatchers;
    private final List<FhirTermMatcher> exclusionMatchers;
    private final List<FhirTermMatcher> telehealthMatchers;

    /**
     * Creates the PT classifier from configured Physical Therapy classification properties.
     *
     * @param physicalTherapyProperties Physical Therapy configuration containing classification lists
     */
    public PhysicalTherapyVisitClassifier(PhysicalTherapyProperties physicalTherapyProperties) {
        this.rules = physicalTherapyProperties.classification();
        this.departmentMatchers = FhirTermMatcher.compile(rules.departmentNames());
        this.specialtyMatchers = FhirTermMatcher.compile(rules.specialties());
        this.serviceTypeMatchers = FhirTermMatcher.compile(rules.serviceTypes());
        this.practitionerNameMatchers = FhirTermMatcher.compile(rules.practitionerNames());
        this.referralKeywordMatchers = FhirTermMatcher.compile(rules.referralKeywords());
        this.exclusionMatchers = FhirTermMatcher.compile(rules.exclusions());
        this.telehealthMatchers = FhirTermMatcher.compile(rules.telehealthKeywords());
    }

    /**
     * Returns whether an appointment matches outpatient Physical Therapy inclusion rules without
     * hitting any higher-precedence exclusion rule.
     *
     * @param appointment appointment summary to evaluate
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries for the appointment's practitioner
     * @param location optional enriched {@code Location} details
     * @return {@code true} if classified as Physical Therapy and not excluded
     */
    public boolean isPhysicalTherapyAppointment(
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
     * Returns whether an appointment matches any higher-precedence PT exclusion term (used both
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
        return FhirTermMatcher.matchesAny(exclusionMatchers, textToCheck);
    }

    /**
     * Returns whether an active {@code ServiceRequest} referral matches outpatient PT referral
     * rules and does not hit any higher-precedence exclusion rule.
     *
     * @param referral active referral summary
     * @return {@code true} if classified as an active PT referral
     */
    public boolean isPhysicalTherapyReferral(FhirReferralSummary referral) {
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
     * Returns whether a single specialty or role string matches the configured PT specialty or
     * department keywords (used to select the most relevant role label for display).
     *
     * @param text specialty or role label
     * @return {@code true} if the label matches configured PT specialties or department names
     */
    public boolean matchesPhysicalTherapySpecialtyLabel(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        List<String> single = List.of(text);
        return FhirTermMatcher.matchesAny(specialtyMatchers, single)
                || FhirTermMatcher.matchesAny(departmentMatchers, single);
    }

    /**
     * Returns whether structured FHIR flags or configured telehealth keywords indicate a
     * video/telehealth PT visit.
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
            specialtyTexts.addAll(role.roles());
        }
        if (FhirTermMatcher.matchesAny(specialtyMatchers, specialtyTexts)) {
            return true;
        }

        List<String> serviceTypeTexts = new ArrayList<>(appointment.serviceTypes());
        addIfPresent(serviceTypeTexts, appointment.appointmentType());
        if (FhirTermMatcher.matchesAny(serviceTypeMatchers, serviceTypeTexts)) {
            return true;
        }

        List<String> practitionerTexts = new ArrayList<>();
        addIfPresent(practitionerTexts, appointment.practitionerDisplay());
        if (practitioner != null) {
            addIfPresent(practitionerTexts, practitioner.displayName());
        }
        return FhirTermMatcher.matchesAny(practitionerNameMatchers, practitionerTexts);
    }

    private static void addIfPresent(List<String> target, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            target.add(value);
        }
    }
}
