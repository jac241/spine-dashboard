package edu.jefferson.spine.painmanagement;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain record representing a single read-only active {@code community}/{@code discharge}
 * spine pain medication synced from FHIR R4.
 *
 * <p><strong>Data Provenance:</strong> Sourced live from Epic FHIR R4
 * ({@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}) or from
 * the loopback demo HAPI FHIR R4 server when {@code spine.demo.enabled=true}. Contains zero local
 * PostgreSQL data, zero fabricated relief ratings, and zero hold/stop guidance — anticoagulant and
 * pre-operative medication holds are never auto-computed from {@code MedicationRequest}.
 *
 * @param fhirMedicationRequestId FHIR {@code MedicationRequest.id}
 * @param title preferred human-readable medication title (never raw numeric RxNorm codes)
 * @param dosageInstruction first non-blank {@code dosageInstruction.patientInstruction}, falling
 *     back to {@code dosageInstruction.text}, or {@code null} when absent
 * @param authoredOn timestamp from {@code MedicationRequest.authoredOn} (date-only values anchored
 *     at noon in the clinic timezone), or {@code null} when absent or partial ({@code YEAR}/
 *     {@code MONTH} precision)
 * @param requesterDisplay inline display text from {@code MedicationRequest.requester.display}, or
 *     {@code null} when absent
 */
public record PainMedication(
        String fhirMedicationRequestId,
        String title,
        @Nullable String dosageInstruction,
        @Nullable Instant authoredOn,
        @Nullable String requesterDisplay) {}
