package edu.jefferson.spine.painmanagement;

import java.time.LocalDate;
import java.time.LocalTime;
import org.jspecify.annotations.Nullable;

/**
 * Validated domain command carrying patient-entered fields for creating or updating a local outside
 * Pain Management visit.
 *
 * <p><strong>Data Provenance:</strong> Supplied from validated web form input and persisted solely
 * to local PostgreSQL table {@code pain_management_manual_visits}. Never transmitted to Epic FHIR
 * R4.
 *
 * @param visitDate clinic-local visit date within {@code [today - 730 days, today + 365 days]}
 * @param visitTime optional clinic-local visit time, or {@code null} when unknown or omitted
 * @param clinicName trimmed, non-blank pain clinic or location name ({@code <= 255} chars)
 * @param specialistName optional trimmed specialist or provider name ({@code <= 255} chars), or
 *     {@code null} when omitted
 * @param notes optional trimmed visit focus or notes ({@code <= 500} chars), or {@code null} when
 *     omitted
 */
public record PainManagementManualVisitInput(
        LocalDate visitDate,
        @Nullable LocalTime visitTime,
        String clinicName,
        @Nullable String specialistName,
        @Nullable String notes) {

    /** Maximum permitted days in the past relative to clinic-local today. */
    public static final int MAX_PAST_DAYS = 730;

    /** Maximum permitted days in the future relative to clinic-local today. */
    public static final int MAX_FUTURE_DAYS = 365;

    /**
     * Maximum permitted trimmed length for {@code clinicName} matching
     * {@code pain_management_manual_visits.clinic_name}.
     */
    public static final int MAX_CLINIC_LENGTH = 255;

    /**
     * Maximum permitted trimmed length for {@code specialistName} matching
     * {@code pain_management_manual_visits.specialist_name}.
     */
    public static final int MAX_SPECIALIST_LENGTH = 255;

    /**
     * Maximum permitted trimmed length for {@code notes} matching
     * {@code pain_management_manual_visits.notes}.
     */
    public static final int MAX_NOTES_LENGTH = 500;
}
