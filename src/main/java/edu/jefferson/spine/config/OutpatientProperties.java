package edu.jefferson.spine.config;

import edu.jefferson.spine.fhir.FhirVisitClassificationRules;
import java.time.ZoneId;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties governing outpatient clinic timezone, scheduling fallback contact, and
 * configurable spine visit classification rules with higher-precedence exclusions.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration
 * ({@code spine.outpatient.*}) and environment variables. Contains clinic configuration only — no
 * patient PHI is stored here.
 *
 * @param clinicTimezone timezone used for {@code Appointment} {@code date=ge{today}} queries and
 *     display formatting (defaults to {@code America/New_York})
 * @param schedulingPhone human-readable clinic scheduling phone label fallback (defaults to
 *     {@code 1-800-JEFF-NOW})
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 *     (defaults to {@code 18005333669})
 * @param classification OR-match inclusion lists, higher-precedence exclusions, and telehealth
 *     keywords used to classify FHIR appointments, surgeries, and referrals
 */
@ConfigurationProperties(prefix = "spine.outpatient")
public record OutpatientProperties(
        @DefaultValue("America/New_York") ZoneId clinicTimezone,
        @DefaultValue("1-800-JEFF-NOW") String schedulingPhone,
        @DefaultValue("18005333669") String schedulingPhoneHref,
        @DefaultValue Classification classification) {

    public static final ZoneId DEFAULT_CLINIC_TIMEZONE = ZoneId.of("America/New_York");
    public static final String DEFAULT_SCHEDULING_PHONE = "1-800-JEFF-NOW";
    public static final String DEFAULT_SCHEDULING_PHONE_HREF = "18005333669";

    /**
     * Compact constructor normalizing defaults for programmatic construction.
     *
     * <p><strong>Preconditions:</strong> {@code clinicTimezone} must be a valid IANA zone ID.
     */
    public OutpatientProperties {
        clinicTimezone = clinicTimezone == null ? DEFAULT_CLINIC_TIMEZONE : clinicTimezone;
        schedulingPhone = isBlank(schedulingPhone) ? DEFAULT_SCHEDULING_PHONE : schedulingPhone.trim();
        schedulingPhoneHref = isBlank(schedulingPhoneHref) ? DEFAULT_SCHEDULING_PHONE_HREF : schedulingPhoneHref.trim();
        classification = classification == null ? Classification.defaults() : classification;
    }

    public static OutpatientProperties defaults() {
        return new OutpatientProperties(
                DEFAULT_CLINIC_TIMEZONE,
                DEFAULT_SCHEDULING_PHONE,
                DEFAULT_SCHEDULING_PHONE_HREF,
                Classification.defaults());
    }

    /**
     * Configurable OR-match inclusion lists, higher-precedence exclusion list, and telehealth
     * detection keywords.
     *
     * <p><strong>Data Provenance:</strong> Bound from {@code spine.outpatient.classification.*}.
     * No blind match-all switch is provided; sandbox overrides must name explicit IDs or terms.
     *
     * @param departmentNames substring OR-match list against location/department display names
     * @param locationIds exact case-insensitive OR-match list against FHIR {@code Location.id}
     * @param specialties substring OR-match list against {@code PractitionerRole} and
     *     {@code Appointment.specialty}
     * @param serviceTypes substring OR-match list against {@code Appointment.serviceType}
     * @param practitionerIds exact case-insensitive OR-match list against FHIR
     *     {@code Practitioner.id}
     * @param practitionerNames substring OR-match list against practitioner display names
     * @param referralKeywords substring OR-match list against {@code ServiceRequest} code,
     *     category, and performer display text
     * @param exclusions higher-precedence exclusion terms applied uniformly to clinic visits,
     *     scheduled surgeries, and referrals (short tokens of length {@code <= 3} match on word
     *     boundaries)
     * @param telehealthKeywords keywords identifying video/telehealth visits on appointments or
     *     locations
     */
    public record Classification(
            @DefaultValue({"Spine", "Neurosurgery", "Orthopedic Spine"})
            List<String> departmentNames,

            @DefaultValue List<String> locationIds,

            @DefaultValue({"Spine", "Neurosurgery", "Spinal"})
            List<String> specialties,

            @DefaultValue({"Spine"}) List<String> serviceTypes,
            @DefaultValue List<String> practitionerIds,
            @DefaultValue List<String> practitionerNames,

            @DefaultValue({"Spine", "Neurosurgery", "Lumbar", "Cervical", "Thoracic", "Radiculopathy"})
            List<String> referralKeywords,

            @DefaultValue({
                "Physical Therapy",
                "PT",
                "Occupational Therapy",
                "Pain Management",
                "Pain Center",
                "Anesthesiology",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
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
                    List.of("Spine", "Neurosurgery", "Orthopedic Spine"),
                    List.of(),
                    List.of("Spine", "Neurosurgery", "Spinal"),
                    List.of("Spine"),
                    List.of(),
                    List.of(),
                    List.of("Spine", "Neurosurgery", "Lumbar", "Cervical", "Thoracic", "Radiculopathy"),
                    List.of(
                            "Physical Therapy",
                            "PT",
                            "Occupational Therapy",
                            "Pain Management",
                            "Pain Center",
                            "Anesthesiology",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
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
