package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirAppointments;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Closed set of patient-reported interventional spine pain procedure types supported for locally
 * logged outside procedures.
 *
 * <p><strong>Data Provenance:</strong> Application-owned controlled vocabulary stored as
 * {@code VARCHAR(64)} in local PostgreSQL table
 * {@code pain_management_manual_procedures.procedure_type} (no rigid database {@code CHECK}
 * constraint so future procedure types can be added without a Flyway migration). Never written to
 * or copied from Epic FHIR R4 {@code Procedure} resources.
 */
public enum PainProcedureType {
    /** Lumbar, cervical, or thoracic epidural steroid injection (including transforaminal). */
    EPIDURAL_STEROID_INJECTION(
            "Epidural Steroid Injection (ESI / TFESI)", "patient.pain.procedures.type.epidural_steroid_injection"),

    /** Diagnostic or therapeutic medial branch nerve block. */
    MEDIAL_BRANCH_BLOCK("Medial Branch Block", "patient.pain.procedures.type.medial_branch_block"),

    /** Radiofrequency ablation (rhizotomy) of facet or sacroiliac nerves. */
    RADIOFREQUENCY_ABLATION("Radiofrequency Ablation (RFA)", "patient.pain.procedures.type.radiofrequency_ablation"),

    /** Intra-articular facet joint injection. */
    FACET_JOINT_INJECTION("Facet Joint Injection", "patient.pain.procedures.type.facet_joint_injection"),

    /** Sacroiliac (SI) joint steroid or anesthetic injection. */
    SACROILIAC_JOINT_INJECTION(
            "Sacroiliac (SI) Joint Injection", "patient.pain.procedures.type.sacroiliac_joint_injection"),

    /** Minimally Invasive Lumbar Decompression (MILD) procedure. */
    MILD_PROCEDURE("Minimally Invasive Lumbar Decompression (MILD)", "patient.pain.procedures.type.mild_procedure"),

    /** Basivertebral nerve ablation (Intracept) procedure. */
    INTRACEPT_PROCEDURE("Basivertebral Nerve Ablation (Intracept)", "patient.pain.procedures.type.intracept_procedure"),

    /** Trigger point injection or other interventional spine injection. */
    TRIGGER_POINT_OR_OTHER("Trigger Point / Other Injection", "patient.pain.procedures.type.trigger_point_or_other"),

    /** Patient is unsure of the exact spine procedure performed. */
    UNSURE("Unsure / Other Spine Procedure", "patient.pain.procedures.type.unsure");

    private final String displayLabel;
    private final String messageKey;

    PainProcedureType(String displayLabel, String messageKey) {
        this.displayLabel = displayLabel;
        this.messageKey = messageKey;
    }

    /**
     * Returns the default English display label for this procedure type.
     *
     * @return non-blank procedure type label
     */
    public String displayLabel() {
        return displayLabel;
    }

    /**
     * Returns the {@code messages.properties} key for localized rendering.
     *
     * @return message bundle key
     */
    public String messageKey() {
        return messageKey;
    }

    /**
     * Parses a raw enum name strictly against this closed vocabulary (Unicode-trimmed,
     * case-insensitive {@link Locale#ROOT} matching).
     *
     * @param raw candidate procedure type name, or {@code null}
     * @return matching {@link PainProcedureType}, or {@link Optional#empty()} when blank or unknown
     */
    public static Optional<PainProcedureType> fromName(@Nullable String raw) {
        String stripped = FhirAppointments.stripToNull(raw);
        if (stripped == null) {
            return Optional.empty();
        }
        String normalized = stripped.toUpperCase(Locale.ROOT);
        for (PainProcedureType value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
