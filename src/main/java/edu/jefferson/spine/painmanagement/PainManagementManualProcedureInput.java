package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Validated domain command carrying patient-entered fields for creating or updating a local outside
 * spine pain procedure.
 *
 * <p><strong>Data Provenance:</strong> Supplied from validated web form input and persisted solely
 * to local PostgreSQL table {@code pain_management_manual_procedures}. Never transmitted to Epic
 * FHIR R4.
 *
 * @param procedureType closed {@link PainProcedureType} selection
 * @param spinalLevel optional trimmed spinal level text ({@code <= 64} chars, trailing commas
 *     trimmed), or {@code null} when omitted
 * @param laterality optional {@link SpinalLaterality}, or {@code null} when unspecified
 * @param procedureDate clinic-local procedure date within {@code [1990-01-01, today]}
 * @param reliefLevel closed {@link PainReliefLevel} outcome
 * @param reliefStillActive {@code true} only when relief is positive and still active today
 * @param reliefDurationValue positive duration count when relief wore off after an exact period, or
 *     {@code null} for {@code NO_RELIEF}, still-active relief, or {@code Not sure}
 * @param reliefDurationUnit unit paired with {@code reliefDurationValue}, or {@code null} when
 *     {@code reliefDurationValue} is {@code null}
 * @param clinicName optional trimmed clinic or facility name ({@code <= 255} chars), or
 *     {@code null} when omitted
 * @param performerName optional trimmed clinician or performer name ({@code <= 255} chars), or
 *     {@code null} when omitted
 */
public record PainManagementManualProcedureInput(
        PainProcedureType procedureType,
        @Nullable String spinalLevel,
        @Nullable SpinalLaterality laterality,
        LocalDate procedureDate,
        PainReliefLevel reliefLevel,
        boolean reliefStillActive,
        @Nullable Integer reliefDurationValue,
        @Nullable PainReliefDurationUnit reliefDurationUnit,
        @Nullable String clinicName,
        @Nullable String performerName) {

    /** Inclusive historical lower-bound date for outside spine procedure entries. */
    public static final LocalDate MIN_PROCEDURE_DATE = LocalDate.of(1990, 1, 1);

    /**
     * Maximum permitted trimmed length for {@code spinalLevel} matching
     * {@code pain_management_manual_procedures.spinal_level}.
     */
    public static final int MAX_SPINAL_LEVEL_LENGTH = 64;

    /**
     * Maximum permitted trimmed length for {@code clinicName} matching
     * {@code pain_management_manual_procedures.clinic_name}.
     */
    public static final int MAX_CLINIC_LENGTH = 255;

    /**
     * Maximum permitted trimmed length for {@code performerName} matching
     * {@code pain_management_manual_procedures.performer_name}.
     */
    public static final int MAX_PERFORMER_LENGTH = 255;

    /**
     * Normalizes optional spinal-level text by stripping Unicode whitespace via
     * {@link FhirAppointments#stripToNull(String)} and trimming any trailing commas and spaces left
     * behind by comma-tokenized autocomplete entries (for example, {@code "L4–L5, "} becomes
     * {@code "L4–L5"}).
     *
     * @param raw raw spinal-level text, or {@code null}
     * @return normalized non-empty spinal-level string, or {@code null} when blank or comma-only
     */
    public static @Nullable String normalizeSpinalLevel(@Nullable String raw) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return null;
        }
        int end = stripped.length();
        while (end > 0) {
            int cp = stripped.codePointBefore(end);
            if (cp == ',' || Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                end -= Character.charCount(cp);
            } else {
                break;
            }
        }
        return end == 0 ? null : FhirAppointments.stripToNull(stripped.substring(0, end));
    }
}
