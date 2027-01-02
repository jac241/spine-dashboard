package edu.jefferson.spine.painmanagement;

import java.time.LocalDate;
import java.util.List;

/**
 * Pure domain overview of a patient's merged Epic and manual outside spine pain procedures,
 * decoupled clinic autocomplete suggestions, and clinic-local date bounds for the procedure form.
 *
 * <p><strong>Data Provenance:</strong> Assembled transiently by {@link PainProcedureService} by
 * combining live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Procedure} reads (plus
 * optional deduplicated {@code Practitioner}/{@code Location} enrichment) with local PostgreSQL
 * rows from {@code pain_management_manual_procedures} and {@code pain_management_manual_visits}
 * (for {@code Recent} clinic suggestions only) plus static defaults from
 * {@code spine.outpatient.pain.suggested-clinics}.
 *
 * @param procedures immutable merged list of Epic and manual spine pain procedures ordered
 *     newest-first by clinic-local calendar date descending (null Epic dates last; tie-breakers:
 *     {@code EPIC} before {@code MANUAL}, timestamp descending, ID ascending)
 * @param clinicSuggestions decoupled deduplicated clinic autocomplete suggestions ordered
 *     {@code Epic} &gt; {@code Recent} &gt; {@code Suggested}
 * @param minProcedureDate inclusive lower bound for manual outside procedure logging
 *     ({@code 1990-01-01})
 * @param maxProcedureDate inclusive upper bound for manual outside procedure logging
 *     (clinic-local {@code today})
 * @param defaultProcedureDate default clinic-local date pre-filled in the create form
 *     ({@code today})
 */
public record PainProceduresOverview(
        List<PainProcedure> procedures,
        List<PainClinicSuggestion> clinicSuggestions,
        LocalDate minProcedureDate,
        LocalDate maxProcedureDate,
        LocalDate defaultProcedureDate) {

    public PainProceduresOverview {
        procedures = List.copyOf(procedures);
        clinicSuggestions = List.copyOf(clinicSuggestions);
    }
}
