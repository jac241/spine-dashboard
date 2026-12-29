package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single read-only completed spine pain procedure card rendered inside
 * {@code #pain-procedures} on {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainProcedure} records returned by {@code PainProcedureService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4 {@code GET /Procedure?patient={id}}, plus optional
 * deduplicated {@code GET /Practitioner/{id}} and {@code GET /Location/{id}} enrichment reads when
 * FHIR references exist without display text), formatted via {@link ClinicalDisplayFormatter}.
 * Contains zero PostgreSQL data and zero fabricated relief percentages, durations, or pain deltas.
 *
 * @param fhirProcedureId FHIR {@code Procedure.id}
 * @param title procedure display title from {@code Procedure.code}
 * @param performedDateFormatted performed calendar date formatted in the configured clinic timezone
 *     (for example, {@code Nov 15, 2026}), or {@code null} when absent/unparsed
 * @param performerName resolved performer display name, or {@code null} when absent
 * @param locationName resolved clinic or facility name, or {@code null} when absent
 * @param bodySite comma-joined non-blank body site labels, or {@code null} when absent
 */
public record PainProcedureCardView(
        String fhirProcedureId,
        String title,
        @Nullable String performedDateFormatted,
        @Nullable String performerName,
        @Nullable String locationName,
        @Nullable String bodySite) {}
