package edu.jefferson.spine.config;

import edu.jefferson.spine.fhir.FhirVisitClassificationRules;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties governing read-only Physical Therapy lookback window, pagination,
 * scheduling fallback contact, and configurable outpatient PT classification rules with
 * higher-precedence exclusions.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration
 * ({@code spine.outpatient.pt.*}) and environment variables. Contains clinic configuration only —
 * no patient PHI is stored here.
 *
 * @param lookbackDays number of days before today (in the clinic timezone) queried for upcoming
 *     and completed PT appointments (defaults to {@code 180}; non-positive values normalize to
 *     {@code 180})
 * @param completedPageSize number of completed PT sessions returned per stateless page (defaults to
 *     {@code 5}; non-positive values normalize to {@code 5})
 * @param schedulingPhone human-readable scheduling phone label fallback (defaults to
 *     {@code 1-800-JEFF-NOW})
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 *     (defaults to {@code 18005333669})
 * @param classification OR-match inclusion lists, higher-precedence exclusions, and telehealth
 *     keywords used to classify FHIR PT appointments and active PT referrals
 */
@ConfigurationProperties(prefix = "spine.outpatient.pt")
public record PhysicalTherapyProperties(
        @DefaultValue("180") int lookbackDays,
        @DefaultValue("5") int completedPageSize,
        @DefaultValue("1-800-JEFF-NOW") String schedulingPhone,
        @DefaultValue("18005333669") String schedulingPhoneHref,
        @DefaultValue Classification classification) {

    public static final int DEFAULT_LOOKBACK_DAYS = 180;
    public static final int DEFAULT_COMPLETED_PAGE_SIZE = 5;
    public static final String DEFAULT_SCHEDULING_PHONE = "1-800-JEFF-NOW";
    public static final String DEFAULT_SCHEDULING_PHONE_HREF = "18005333669";

    /**
     * Compact constructor normalizing numeric bounds, blank strings, and null nested records.
     *
     * <p><strong>Preconditions:</strong> Values {@code <= 0} for {@code lookbackDays} or
     * {@code completedPageSize} fall back to {@value #DEFAULT_LOOKBACK_DAYS} and
     * {@value #DEFAULT_COMPLETED_PAGE_SIZE} respectively.
     */
    public PhysicalTherapyProperties {
        lookbackDays = lookbackDays <= 0 ? DEFAULT_LOOKBACK_DAYS : lookbackDays;
        completedPageSize = completedPageSize <= 0 ? DEFAULT_COMPLETED_PAGE_SIZE : completedPageSize;
        schedulingPhone = isBlank(schedulingPhone) ? DEFAULT_SCHEDULING_PHONE : schedulingPhone.trim();
        schedulingPhoneHref = isBlank(schedulingPhoneHref) ? DEFAULT_SCHEDULING_PHONE_HREF : schedulingPhoneHref.trim();
        classification = classification == null ? Classification.defaults() : classification;
    }

    public static PhysicalTherapyProperties defaults() {
        return new PhysicalTherapyProperties(
                DEFAULT_LOOKBACK_DAYS,
                DEFAULT_COMPLETED_PAGE_SIZE,
                DEFAULT_SCHEDULING_PHONE,
                DEFAULT_SCHEDULING_PHONE_HREF,
                Classification.defaults());
    }

    /**
     * Configurable OR-match inclusion lists, higher-precedence exclusion list, and telehealth
     * detection keywords for outpatient Physical Therapy classification.
     *
     * <p><strong>Data Provenance:</strong> Bound from {@code spine.outpatient.pt.classification.*}.
     * Matches all outpatient PT without requiring {@code "Spine"}; exclusions reject Occupational
     * Therapy, OT, Physical Medicine, PM&amp;R, PMR, and Physiatry with higher precedence than
     * inclusions.
     *
     * @param departmentNames substring/boundary OR-match list against location/department display
     *     names
     * @param locationIds exact case-insensitive OR-match list against FHIR {@code Location.id}
     * @param specialties substring/boundary OR-match list against {@code PractitionerRole} and
     *     {@code Appointment.specialty}
     * @param serviceTypes substring/boundary OR-match list against {@code Appointment.serviceType}
     *     and {@code Appointment.appointmentType}
     * @param practitionerIds exact case-insensitive OR-match list against FHIR
     *     {@code Practitioner.id}
     * @param practitionerNames substring/boundary OR-match list against practitioner display names
     * @param referralKeywords substring/boundary OR-match list against {@code ServiceRequest} code,
     *     category, performer display text, and reason text
     * @param exclusions higher-precedence exclusion terms applied uniformly to PT appointments and
     *     referrals (short tokens of length {@code <= 3} match on word boundaries)
     * @param telehealthKeywords keywords identifying video/telehealth visits on appointments or
     *     locations
     */
    public record Classification(
            @DefaultValue({"Physical Therapy", "PT", "Moss-Magee"})
            List<String> departmentNames,

            @DefaultValue List<String> locationIds,
            @DefaultValue({"Physical Therapy", "PT"}) List<String> specialties,
            @DefaultValue({"Physical Therapy", "PT"}) List<String> serviceTypes,
            @DefaultValue List<String> practitionerIds,
            @DefaultValue List<String> practitionerNames,

            @DefaultValue({"Physical Therapy", "PT", "Moss-Magee", "Physiotherapy"})
            List<String> referralKeywords,

            @DefaultValue({"Occupational Therapy", "OT", "Physical Medicine", "PM&R", "PMR", "Physiatry"})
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
                    List.of("Physical Therapy", "PT", "Moss-Magee"),
                    List.of(),
                    List.of("Physical Therapy", "PT"),
                    List.of("Physical Therapy", "PT"),
                    List.of(),
                    List.of(),
                    List.of("Physical Therapy", "PT", "Moss-Magee", "Physiotherapy"),
                    List.of("Occupational Therapy", "OT", "Physical Medicine", "PM&R", "PMR", "Physiatry"),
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
