package edu.jefferson.spine.web.presenter;

import java.util.List;

/**
 * Immutable view model powering the read-only {@code #pain-procedures} HTMX fragment on
 * {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainProcedure} records returned by {@code PainProcedureService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4 {@code GET /Procedure?patient={id}}, plus optional
 * deduplicated {@code GET /Practitioner/{id}} and {@code GET /Location/{id}} enrichment reads when
 * FHIR references exist without display text). Contains zero PostgreSQL data and zero fabricated
 * relief metrics or write actions.
 *
 * @param procedureCount total number of matched completed spine pain procedures
 * @param procedures immutable list of formatted procedure cards ordered newest-first
 */
public record PainProceduresView(int procedureCount, List<PainProcedureCardView> procedures) {

    public PainProceduresView {
        procedures = List.copyOf(procedures);
    }

    public boolean isEmpty() {
        return procedures.isEmpty();
    }
}
