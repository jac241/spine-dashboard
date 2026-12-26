package edu.jefferson.spine.fhir;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code PractitionerRole} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /PractitionerRole?practitioner={id}}) in {@code !mock} profiles, or from synthetic
 * local fixtures under {@code dev,mock}. Not persisted in PostgreSQL.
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

    /**
     * Defensive copy constructor ensuring all collection components are immutable.
     */
    public FhirPractitionerRoleDetails {
        roles = List.copyOf(roles);
        specialties = List.copyOf(specialties);
        locationIds = List.copyOf(locationIds);
        locationDisplays = List.copyOf(locationDisplays);
    }
}
