package edu.jefferson.spine.fhir;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code PractitionerRole} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /PractitionerRole?practitioner={id}}) or from the loopback demo HAPI FHIR R4 server
 * when {@code spine.demo.enabled=true}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code PractitionerRole.id}
 * @param practitionerId referenced FHIR {@code Practitioner.id}, if present
 * @param roles role code/display strings (e.g., {@code Attending Surgeon}, {@code Physician Assistant})
 * @param specialties specialty display/text strings (e.g., {@code Neurosurgery})
 * @param locationIds referenced FHIR {@code Location.id} values
 * @param locationDisplays referenced location display strings
 */
public record FhirPractitionerRoleDetails(
        String fhirId,
        @Nullable String practitionerId,
        List<String> roles,
        List<String> specialties,
        List<String> locationIds,
        List<String> locationDisplays) {

    public FhirPractitionerRoleDetails {
        roles = List.copyOf(roles);
        specialties = List.copyOf(specialties);
        locationIds = List.copyOf(locationIds);
        locationDisplays = List.copyOf(locationDisplays);
    }

    static Builder builder(String fhirId) {
        return new Builder(fhirId);
    }

    static final class Builder {

        private final String fhirId;
        private @Nullable String practitionerId;
        private List<String> roles = List.of();
        private List<String> specialties = List.of();
        private List<String> locationIds = List.of();
        private List<String> locationDisplays = List.of();

        private Builder(String fhirId) {
            this.fhirId = fhirId;
        }

        Builder practitionerId(@Nullable String practitionerId) {
            this.practitionerId = practitionerId;
            return this;
        }

        Builder roles(List<String> roles) {
            this.roles = roles;
            return this;
        }

        Builder specialties(List<String> specialties) {
            this.specialties = specialties;
            return this;
        }

        Builder locationIds(List<String> locationIds) {
            this.locationIds = locationIds;
            return this;
        }

        Builder locationDisplays(List<String> locationDisplays) {
            this.locationDisplays = locationDisplays;
            return this;
        }

        FhirPractitionerRoleDetails build() {
            return new FhirPractitionerRoleDetails(
                    fhirId, practitionerId, roles, specialties, locationIds, locationDisplays);
        }
    }
}
