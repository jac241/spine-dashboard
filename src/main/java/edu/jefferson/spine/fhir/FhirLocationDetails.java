package edu.jefferson.spine.fhir;

import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Location} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Location/{id}}) in {@code !mock} profiles, or from synthetic local fixtures under
 * {@code dev,mock}. Not persisted in PostgreSQL.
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
        boolean virtualLocation) {}
