package edu.jefferson.spine.physicaltherapy;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Validated domain command carrying patient-entered fields for creating or updating a local manual
 * Physical Therapy session.
 *
 * <p><strong>Data Provenance:</strong> Supplied from validated web form input and persisted solely
 * to local PostgreSQL table {@code physical_therapy_manual_sessions}. Never transmitted to Epic FHIR R4.
 *
 * @param visitDate clinic-local visit date within the configured lookback window and not in the
 *     future
 * @param modality closed 8-value {@link PhysicalTherapyModality} selection
 * @param clinicName trimmed, non-blank clinic or location name ({@code <= 255} chars)
 * @param therapistName trimmed optional therapist or provider name ({@code <= 255} chars), or
 *     {@code null} when omitted
 * @param reliefRating validated symptom relief outcome and percentage pair
 */
public record PhysicalTherapyManualSessionInput(
        LocalDate visitDate,
        PhysicalTherapyModality modality,
        String clinicName,
        @Nullable String therapistName,
        PhysicalTherapyReliefRating reliefRating) {

    /** Maximum permitted trimmed length for {@code clinicName} matching {@code physical_therapy_manual_sessions.clinic_name}. */
    public static final int MAX_CLINIC_LENGTH = 255;

    /** Maximum permitted trimmed length for {@code therapistName} matching {@code physical_therapy_manual_sessions.therapist_name}. */
    public static final int MAX_THERAPIST_LENGTH = 255;
}
