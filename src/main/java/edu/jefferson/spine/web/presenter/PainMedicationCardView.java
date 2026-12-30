package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single read-only active spine pain medication card rendered inside
 * {@code #pain-medications} on {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainMedication} records returned by {@code PainMedicationService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4
 * {@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}),
 * formatted via {@link ClinicalDisplayFormatter}. Contains zero PostgreSQL data, zero fabricated
 * relief ratings, and zero hold/stop instructions.
 *
 * @param fhirMedicationRequestId FHIR {@code MedicationRequest.id}
 * @param title preferred human-readable medication title (never raw numeric RxNorm codes)
 * @param dosageInstruction first non-blank {@code patientInstruction} or {@code text}, or
 *     {@code null} when absent
 * @param authoredDateFormatted {@code authoredOn} calendar date formatted in the configured clinic
 *     timezone (for example, {@code Dec 10, 2026}), or {@code null} when absent or partial
 * @param requesterDisplay inline prescriber display text from {@code requester.display}, or
 *     {@code null} when absent
 */
public record PainMedicationCardView(
        String fhirMedicationRequestId,
        String title,
        @Nullable String dosageInstruction,
        @Nullable String authoredDateFormatted,
        @Nullable String requesterDisplay) {}
