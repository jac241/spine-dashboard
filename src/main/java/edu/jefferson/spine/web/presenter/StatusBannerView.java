package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.outpatient.OutpatientStatus;

/**
 * Immutable view model for the patient-facing scheduling status banner.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link OutpatientDashboardPresenter}
 * from pure domain output produced by {@code OutpatientCareService} (live Epic FHIR R4 or loopback
 * demo HAPI FHIR R4 {@code Appointment} and {@code ServiceRequest} reads). Contains pure scheduling
 * status only — never {@code Condition} or diagnosis text, and never mentions "surgery" unless
 * {@code status == OutpatientStatus.SURGERY_SCHEDULED}.
 *
 * @param status scheduling status enum driving badge styling
 * @param pillLabel concise status pill label (e.g., {@code Visit Scheduled})
 * @param message calm, patient-friendly status sub-line
 */
public record StatusBannerView(OutpatientStatus status, String pillLabel, String message) {}
