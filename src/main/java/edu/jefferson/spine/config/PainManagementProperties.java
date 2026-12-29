package edu.jefferson.spine.config;

import edu.jefferson.spine.fhir.FhirVisitClassificationRules;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties governing read-only Pain Management scheduling fallback contact and
 * configurable Pain Management / PM&amp;R classification rules with higher-precedence exclusions.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration
 * ({@code spine.outpatient.pain.*}) and environment variables. Contains clinic configuration only
 * — no patient PHI is stored here.
 *
 * @param schedulingPhone human-readable scheduling phone label fallback (defaults to
 *     {@code 1-800-JEFF-NOW})
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 *     (defaults to {@code 18005333669})
 * @param classification OR-match inclusion lists, higher-precedence exclusions, and telehealth
 *     keywords used to classify FHIR Pain Management and PM&amp;R appointments and active referrals
 */
@ConfigurationProperties(prefix = "spine.outpatient.pain")
public record PainManagementProperties(
        @DefaultValue("1-800-JEFF-NOW") String schedulingPhone,
        @DefaultValue("18005333669") String schedulingPhoneHref,
        @DefaultValue Classification classification) {

    public static final String DEFAULT_SCHEDULING_PHONE = "1-800-JEFF-NOW";
    public static final String DEFAULT_SCHEDULING_PHONE_HREF = "18005333669";

    /**
     * Compact constructor normalizing blank strings and null nested records to defaults.
     *
     * <p><strong>Preconditions:</strong> Blank values for {@code schedulingPhone} or
     * {@code schedulingPhoneHref} fall back to {@value #DEFAULT_SCHEDULING_PHONE} and
     * {@value #DEFAULT_SCHEDULING_PHONE_HREF} respectively.
     */
    public PainManagementProperties {
        schedulingPhone = isBlank(schedulingPhone) ? DEFAULT_SCHEDULING_PHONE : schedulingPhone.trim();
        schedulingPhoneHref = isBlank(schedulingPhoneHref) ? DEFAULT_SCHEDULING_PHONE_HREF : schedulingPhoneHref.trim();
        classification = classification == null ? Classification.defaults() : classification;
    }

    public static PainManagementProperties defaults() {
        return new PainManagementProperties(
                DEFAULT_SCHEDULING_PHONE, DEFAULT_SCHEDULING_PHONE_HREF, Classification.defaults());
    }

    /**
     * Configurable OR-match inclusion lists, higher-precedence exclusion list, and telehealth
     * detection keywords for Pain Management and PM&amp;R visit and referral classification.
     *
     * <p><strong>Data Provenance:</strong> Bound from
     * {@code spine.outpatient.pain.classification.*}. Raw {@code "Anesthesiology"} is intentionally
     * omitted from default inclusions to prevent surgical anesthesia or Pre-Admission Testing false
     * positives; exclusions always take precedence over inclusions and exact ID overrides.
     *
     * @param departmentNames substring/boundary OR-match list against location/department display
     *     names and appointment descriptions
     * @param locationIds exact case-insensitive OR-match list against FHIR {@code Location.id}
     * @param specialties substring/boundary OR-match list against {@code PractitionerRole} and
     *     {@code Appointment.specialty}
     * @param serviceTypes substring/boundary OR-match list against {@code Appointment.serviceType}
     *     and {@code Appointment.appointmentType}
     * @param practitionerIds exact case-insensitive OR-match list against FHIR
     *     {@code Practitioner.id}
     * @param practitionerNames exact case-insensitive OR-match list against practitioner display
     *     names
     * @param referralKeywords substring/boundary OR-match list against {@code ServiceRequest} code,
     *     category, performer display text, and reason text
     * @param exclusions higher-precedence exclusion terms applied uniformly to Pain Management
     *     appointments and referrals (short tokens of length {@code <= 3} match on word
     *     boundaries)
     * @param telehealthKeywords keywords identifying video/telehealth visits on appointments or
     *     locations
     */
    public record Classification(
            @DefaultValue({
                "Pain Management",
                "Pain Center",
                "Pain Medicine",
                "Pain Clinic",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> departmentNames,

            @DefaultValue List<String> locationIds,

            @DefaultValue({
                "Pain Management",
                "Pain Medicine",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> specialties,

            @DefaultValue({
                "Pain Management",
                "Pain Medicine",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> serviceTypes,

            @DefaultValue List<String> practitionerIds,
            @DefaultValue List<String> practitionerNames,

            @DefaultValue({
                "Pain Management",
                "Pain Center",
                "Pain Medicine",
                "Pain Clinic",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> referralKeywords,

            @DefaultValue({
                "Physical Therapy",
                "PT",
                "Occupational Therapy",
                "OT",
                "Pre-Admission",
                "PAT",
                "Palliative",
                "Hospice",
                "Obstetric"
            })
            List<String> exclusions,

            @DefaultValue({"Telehealth", "Video", "Virtual", "Telemedicine"})
            List<String> telehealthKeywords) {

        /**
         * Compact constructor trimming each entry, discarding blanks, and producing immutable
         * lists safe for concurrent read access.
         */
        public Classification {
            departmentNames = normalize(departmentNames);
            locationIds = normalize(locationIds);
            specialties = normalize(specialties);
            serviceTypes = normalize(serviceTypes);
            practitionerIds = normalize(practitionerIds);
            practitionerNames = normalize(practitionerNames);
            referralKeywords = normalize(referralKeywords);
            exclusions = normalize(exclusions);
            telehealthKeywords = normalize(telehealthKeywords);
        }

        public FhirVisitClassificationRules toRules() {
            return FhirVisitClassificationRules.builder()
                    .departmentNames(departmentNames)
                    .locationIds(locationIds)
                    .specialties(specialties)
                    .serviceTypes(serviceTypes)
                    .practitionerIds(practitionerIds)
                    .practitionerNames(practitionerNames)
                    .referralKeywords(referralKeywords)
                    .exclusions(exclusions)
                    .telehealthKeywords(telehealthKeywords)
                    .build();
        }

        public static Classification defaults() {
            return new Classification(
                    List.of(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(),
                    List.of(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(),
                    List.of(),
                    List.of(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(
                            "Physical Therapy",
                            "PT",
                            "Occupational Therapy",
                            "OT",
                            "Pre-Admission",
                            "PAT",
                            "Palliative",
                            "Hospice",
                            "Obstetric"),
                    List.of("Telehealth", "Video", "Virtual", "Telemedicine"));
        }
    }

    private static List<String> normalize(@Nullable List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .toList();
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}
