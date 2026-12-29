package edu.jefferson.spine.fhir;

import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Location} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Location/{id}}) or from the loopback demo HAPI FHIR R4 server when
 * {@code spine.demo.enabled=true}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code Location.id}
 * @param name clinic/department name, or {@code null} if omitted
 * @param streetAddress street line(s) only when a physical street address exists, or {@code null}
 * @param formattedAddress full printable address (street, city, state, postal code), or
 *     {@code null} if absent
 * @param phone clinic telephone number from {@code Location.telecom}, or {@code null} if absent
 * @param virtualLocation {@code true} when {@code Location.physicalType} or {@code mode} denotes
 *     a virtual/telehealth location
 */
public record FhirLocationDetails(
        String fhirId,
        @Nullable String name,
        @Nullable String streetAddress,
        @Nullable String formattedAddress,
        @Nullable String phone,
        boolean virtualLocation) {

    static Builder builder(String fhirId) {
        return new Builder(fhirId);
    }

    static final class Builder {

        private final String fhirId;
        private @Nullable String name;
        private @Nullable String streetAddress;
        private @Nullable String formattedAddress;
        private @Nullable String phone;
        private boolean virtualLocation;

        private Builder(String fhirId) {
            this.fhirId = fhirId;
        }

        Builder name(@Nullable String name) {
            this.name = name;
            return this;
        }

        Builder streetAddress(@Nullable String streetAddress) {
            this.streetAddress = streetAddress;
            return this;
        }

        Builder formattedAddress(@Nullable String formattedAddress) {
            this.formattedAddress = formattedAddress;
            return this;
        }

        Builder phone(@Nullable String phone) {
            this.phone = phone;
            return this;
        }

        Builder virtualLocation(boolean virtualLocation) {
            this.virtualLocation = virtualLocation;
            return this;
        }

        FhirLocationDetails build() {
            return new FhirLocationDetails(fhirId, name, streetAddress, formattedAddress, phone, virtualLocation);
        }
    }
}
