package edu.jefferson.spine.physicaltherapy;

import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Closed set of patient-reported Physical Therapy modalities supported for locally logged manual
 * sessions.
 *
 * <p><strong>Data Provenance:</strong> Application-owned controlled vocabulary stored as
 * {@code VARCHAR(64)} in local PostgreSQL table {@code physical_therapy_manual_sessions.modality} (no rigid
 * database {@code CHECK} constraint so future modalities can be added without a Flyway migration).
 * Never applied to or copied from Epic FHIR {@code Appointment} records.
 */
public enum PhysicalTherapyModality {
    /** McKenzie extension and core strengthening therapy. */
    MCKENZIE_EXTENSION_CORE("McKenzie Extension & Core", "patient.pt.modality.mckenzie_extension_core"),

    /** Lumbar stabilization exercises. */
    LUMBAR_STABILIZATION("Lumbar Stabilization", "patient.pt.modality.lumbar_stabilization"),

    /** Hands-on manual therapy and traction techniques. */
    MANUAL_THERAPY_TRACTION("Manual Therapy & Traction", "patient.pt.modality.manual_therapy_traction"),

    /** Sciatic and neural gliding mobility work. */
    NERVE_GLIDING_SCIATIC("Nerve Gliding / Sciatic Mobility", "patient.pt.modality.nerve_gliding_sciatic"),

    /** Water-based aquatic physical therapy. */
    AQUATIC_THERAPY("Aquatic Therapy", "patient.pt.modality.aquatic_therapy"),

    /** Dry needling and soft tissue mobilization. */
    DRY_NEEDLING_SOFT_TISSUE("Dry Needling / Soft Tissue", "patient.pt.modality.dry_needling_soft_tissue"),

    /** Other therapy modalities or guided home exercise program. */
    OTHER_HOME_PROGRAM("Other / Home Program", "patient.pt.modality.other_home_program"),

    /** Patient is unsure of the specific modality performed. */
    UNSURE("Unsure", "patient.pt.modality.unsure");

    private final String displayLabel;
    private final String messageKey;

    PhysicalTherapyModality(String displayLabel, String messageKey) {
        this.displayLabel = displayLabel;
        this.messageKey = messageKey;
    }

    /**
     * Returns the default English display label matching the UI catalog.
     *
     * @return non-blank modality label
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
     * Parses a raw enum name strictly against this closed vocabulary (trimmed, case-sensitive
     * uppercase normalization).
     *
     * @param raw candidate modality name, or {@code null}
     * @return matching {@link PhysicalTherapyModality}, or {@link Optional#empty()} when blank or unrecognized
     */
    public static Optional<PhysicalTherapyModality> fromName(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (PhysicalTherapyModality value : values()) {
            if (value.name().equals(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
