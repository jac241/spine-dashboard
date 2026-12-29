package edu.jefferson.spine.fhir;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable, domain-neutral classification rules used by {@link FhirVisitClassifier} to evaluate
 * FHIR appointments, scheduled surgeries, and active referrals.
 *
 * <p><strong>Data Provenance:</strong> Pure in-memory configuration value object converted from
 * application properties (such as {@code spine.outpatient.classification.*} or
 * {@code spine.outpatient.pt.classification.*}). Stores no patient PHI and performs no network or
 * database I/O.
 *
 * <p><strong>Preconditions:</strong> Null or blank entries in any input list are discarded and
 * remaining values are trimmed into immutable lists safe for concurrent reads. Short tokens of
 * length {@code <= 3} and {@code &} abbreviations match on word boundaries via
 * {@link FhirTermMatcher}.
 *
 * @param departmentNames substring or boundary OR-match list against location/department display
 *     names and appointment descriptions
 * @param locationIds exact case-insensitive OR-match list against FHIR {@code Location.id}
 * @param specialties substring or boundary OR-match list against {@code Appointment.specialty}
 *     and {@code PractitionerRole} specialties (and optionally role titles)
 * @param serviceTypes substring or boundary OR-match list against {@code Appointment.serviceType}
 *     (and optionally {@code Appointment.appointmentType})
 * @param practitionerIds exact case-insensitive OR-match list against FHIR
 *     {@code Practitioner.id}
 * @param practitionerNames substring or boundary OR-match list against practitioner display names
 * @param referralKeywords substring or boundary OR-match list against {@code ServiceRequest}
 *     categories, codes, performer display text, and reason text
 * @param exclusions higher-precedence exclusion terms applied uniformly across appointments and
 *     referrals
 * @param telehealthKeywords keywords identifying video/telehealth visits on appointments or
 *     locations
 */
public record FhirVisitClassificationRules(
        List<String> departmentNames,
        List<String> locationIds,
        List<String> specialties,
        List<String> serviceTypes,
        List<String> practitionerIds,
        List<String> practitionerNames,
        List<String> referralKeywords,
        List<String> exclusions,
        List<String> telehealthKeywords) {

    /**
     * Compact constructor trimming each entry, discarding {@code null} or blank values, and
     * producing immutable lists.
     */
    public FhirVisitClassificationRules {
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

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private List<String> departmentNames = List.of();
        private List<String> locationIds = List.of();
        private List<String> specialties = List.of();
        private List<String> serviceTypes = List.of();
        private List<String> practitionerIds = List.of();
        private List<String> practitionerNames = List.of();
        private List<String> referralKeywords = List.of();
        private List<String> exclusions = List.of();
        private List<String> telehealthKeywords = List.of();

        private Builder() {}

        public Builder departmentNames(List<String> departmentNames) {
            this.departmentNames = departmentNames;
            return this;
        }

        public Builder locationIds(List<String> locationIds) {
            this.locationIds = locationIds;
            return this;
        }

        public Builder specialties(List<String> specialties) {
            this.specialties = specialties;
            return this;
        }

        public Builder serviceTypes(List<String> serviceTypes) {
            this.serviceTypes = serviceTypes;
            return this;
        }

        public Builder practitionerIds(List<String> practitionerIds) {
            this.practitionerIds = practitionerIds;
            return this;
        }

        public Builder practitionerNames(List<String> practitionerNames) {
            this.practitionerNames = practitionerNames;
            return this;
        }

        public Builder referralKeywords(List<String> referralKeywords) {
            this.referralKeywords = referralKeywords;
            return this;
        }

        public Builder exclusions(List<String> exclusions) {
            this.exclusions = exclusions;
            return this;
        }

        public Builder telehealthKeywords(List<String> telehealthKeywords) {
            this.telehealthKeywords = telehealthKeywords;
            return this;
        }

        public FhirVisitClassificationRules build() {
            return new FhirVisitClassificationRules(
                    departmentNames,
                    locationIds,
                    specialties,
                    serviceTypes,
                    practitionerIds,
                    practitionerNames,
                    referralKeywords,
                    exclusions,
                    telehealthKeywords);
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
}
