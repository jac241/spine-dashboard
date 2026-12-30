package edu.jefferson.spine.web.presenter;

import java.util.List;

/**
 * Immutable view model powering the read-only {@code #pain-medications} HTMX fragment on
 * {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainMedication} records returned by {@code PainMedicationService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4
 * {@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}). Contains
 * zero PostgreSQL data, zero fabricated relief ratings, and zero hold/stop instructions.
 *
 * @param medicationCount total number of matched active spine pain medications
 * @param medications immutable list of formatted medication cards ordered newest-first
 */
public record PainMedicationsView(int medicationCount, List<PainMedicationCardView> medications) {

    public PainMedicationsView {
        medications = List.copyOf(medications);
    }

    public boolean isEmpty() {
        return medications.isEmpty();
    }
}
