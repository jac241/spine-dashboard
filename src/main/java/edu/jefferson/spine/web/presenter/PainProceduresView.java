package edu.jefferson.spine.web.presenter;

import java.util.List;

/**
 * Immutable view model powering the merged {@code #pain-procedures} HTMX fragment on
 * {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainProceduresOverview} returned by {@code PainProcedureService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4 {@code GET /Procedure?patient={id}} merged with local
 * PostgreSQL {@code pain_management_manual_procedures} plus decoupled clinic suggestions from
 * Epic procedures, manual procedures, manual pain visits, and static defaults).
 *
 * @param procedureCount total number of merged completed Epic and manual spine pain procedures
 * @param procedures immutable list of formatted procedure cards ordered newest-first
 * @param clinicSuggestions decoupled clinic autocomplete suggestions ordered {@code Epic} &gt;
 *     {@code Recent} &gt; {@code Suggested}
 * @param minProcedureDateIso inclusive lower bound date string ({@code 1990-01-01})
 * @param maxProcedureDateIso inclusive upper bound date string (clinic-local {@code today})
 * @param defaultProcedureDateIso default clinic-local create-form date string ({@code today})
 */
public record PainProceduresView(
        int procedureCount,
        List<PainProcedureCardView> procedures,
        List<PainClinicSuggestionView> clinicSuggestions,
        String minProcedureDateIso,
        String maxProcedureDateIso,
        String defaultProcedureDateIso) {

    public PainProceduresView {
        procedures = List.copyOf(procedures);
        clinicSuggestions = List.copyOf(clinicSuggestions);
    }

    public boolean isEmpty() {
        return procedures.isEmpty();
    }
}
