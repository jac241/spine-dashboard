package edu.jefferson.spine.fhir;

import org.jspecify.annotations.Nullable;

/**
 * Lightweight projection of an Epic FHIR R4 {@code Patient} resource used during identity linking.
 *
 * <p><strong>Data Provenance:</strong> Sourced live from the Epic FHIR R4 API
 * ({@code GET /Patient/{id}}) or from the loopback demo HAPI FHIR R4 server when
 * {@code spine.demo.enabled=true}. Persisted locally in PostgreSQL table {@code patients} to cache
 * display names and link MRNs across visits.
 *
 * @param fhirId Epic FHIR {@code Patient.id}
 * @param mrnSystem MRN OID system URI, or {@code null} when absent in the FHIR resource
 * @param mrnValue MRN string value, or {@code null} when absent in the FHIR resource
 * @param displayName formatted patient name, or {@code null} if unavailable
 */
public record FhirPatientProfile(
        String fhirId,
        @Nullable String mrnSystem,
        @Nullable String mrnValue,
        @Nullable String displayName) {}
