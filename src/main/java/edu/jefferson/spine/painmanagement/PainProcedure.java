package edu.jefferson.spine.painmanagement;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain record representing a single read-only completed spine pain procedure synced from
 * FHIR R4.
 *
 * <p><strong>Data Provenance:</strong> Sourced live from Epic FHIR R4
 * ({@code GET /Procedure?patient={id}}, plus optional deduplicated {@code GET /Practitioner/{id}}
 * and {@code GET /Location/{id}} enrichment reads when FHIR references exist without display text)
 * or from the loopback demo HAPI FHIR R4 server when {@code spine.demo.enabled=true}. Contains zero
 * local PostgreSQL data and zero fabricated relief percentages, durations, or pain deltas.
 *
 * @param fhirProcedureId FHIR {@code Procedure.id}
 * @param title procedure display title from {@code Procedure.code}
 * @param performedAt timestamp from {@code performedDateTime} or {@code performedPeriod.start}, or
 *     {@code null} when absent or unparsed
 * @param performerName resolved performer display name from {@code Procedure.performer} or
 *     enriched {@code Practitioner}, or {@code null} when absent
 * @param locationName resolved clinic or facility name from {@code Procedure.location} or enriched
 *     {@code Location}, or {@code null} when absent
 * @param bodySite comma-joined non-blank {@code Procedure.bodySite} labels, or {@code null} when
 *     absent
 */
public record PainProcedure(
        String fhirProcedureId,
        String title,
        @Nullable Instant performedAt,
        @Nullable String performerName,
        @Nullable String locationName,
        @Nullable String bodySite) {}
