package edu.jefferson.spine.outpatient;

/**
 * Immutable view model for the patient-facing scheduling status banner.
 *
 * <p><strong>Data Provenance:</strong> Computed per request by {@link OutpatientCareService} from
 * live Epic FHIR R4 (or {@code dev,mock}) {@code Appointment} and {@code ServiceRequest} reads.
 * Contains pure scheduling status only — never {@code Condition} or diagnosis text, and never
 * mentions "surgery" unless {@code status == OutpatientStatus.SURGERY_SCHEDULED}.
 *
 * @param status scheduling status enum driving badge styling
 * @param pillLabel concise status pill label (e.g., {@code Visit Scheduled})
 * @param message calm, patient-friendly status sub-line
 */
public record StatusBannerView(OutpatientStatus status, String pillLabel, String message) {}
