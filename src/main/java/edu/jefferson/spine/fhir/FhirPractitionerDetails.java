package edu.jefferson.spine.fhir;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Practitioner} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Practitioner/{id}}) in {@code !mock} profiles, or from synthetic local fixtures
 * under {@code dev,mock}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code Practitioner.id}
 * @param displayName formatted practitioner display name, or {@code null} if omitted
 * @param qualifications credential/qualification labels (e.g., {@code MD}, {@code PA-C})
 */
public record FhirPractitionerDetails(
        String fhirId, @Nullable String displayName, List<String> qualifications) {

    /**
     * Defensive copy constructor ensuring {@code qualifications} is immutable.
     */
    public FhirPractitionerDetails {
        qualifications = List.copyOf(qualifications);
    }
}
