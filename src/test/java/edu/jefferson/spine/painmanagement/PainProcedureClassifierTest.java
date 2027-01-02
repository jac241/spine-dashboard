package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainProcedureClassifier} covering default inclusion keywords, word-boundary
 * matching for short tokens, higher-precedence non-spine exclusions, and {@code codeLabels}
 * fallback matching.
 */
class PainProcedureClassifierTest {

    private final PainProcedureClassifier classifier = new PainProcedureClassifier(PainManagementProperties.defaults());

    @Test
    void matchesAllConfiguredSpinePainProcedureKeywordsAndShortTokens() {
        for (String title : List.of(
                "Lumbar Epidural Steroid Injection",
                "L4-L5 ESI",
                "Right L5 TFESI",
                "Diagnostic L4\u2013L5 Medial Branch Block",
                "Lumbar Radiofrequency Ablation",
                "Cervical RFA",
                "Bilateral Facet Joint Injection",
                "Trigger Point Injection",
                "Diagnostic Lumbar Discogram",
                "Selective Nerve Block",
                "Image-Guided Spine Injection",
                "Caudal Steroid Injection",
                "Right Sacroiliac Injection",
                "SI Joint Injection",
                "Sacroiliac Joint Injection",
                "Minimally Invasive Lumbar Decompression",
                "MILD Procedure",
                "Intracept Basivertebral Nerve Ablation",
                "Basivertebral Nerve Ablation")) {
            assertThat(classifier.isPainProcedure(procedure("id-" + title, title)))
                    .as("Expected pain procedure match for: %s", title)
                    .isTrue();
        }
    }

    @Test
    void excludesNonSpineAndTherapyProceduresWithHigherPrecedenceThanInclusions() {
        for (String title : List.of(
                "Screening Colonoscopy",
                "Appendectomy",
                "Screening Electrocardiogram",
                "12-Lead ECG",
                "Resting EKG",
                "Physical Therapy Evaluation",
                "PT Evaluation",
                "Cataract Extraction",
                "Epidural with Colonoscopy Note",
                "Trigger Point PT Session")) {
            assertThat(classifier.isPainProcedure(procedure("ex-" + title, title)))
                    .as("Expected exclusion for: %s", title)
                    .isFalse();
            assertThat(classifier.isExcludedProcedure(procedure("ex-" + title, title)))
                    .as("Expected isExcludedProcedure=true for: %s", title)
                    .isTrue();
        }
    }

    @Test
    void appliesWordBoundariesToShortTokensAndMatchesCodeLabelsFallback() {
        // Substrings inside unrelated words must not falsely trigger ESI, RFA, ECG, EKG, or PT
        assertThat(classifier.isPainProcedure(procedure("sub-1", "General Anesthesia")))
                .isFalse();
        assertThat(classifier.isPainProcedure(procedure("sub-2", "Skin Lesion Excision")))
                .isFalse();
        assertThat(classifier.isPainProcedure(procedure("sub-3", "Surface Biopsy")))
                .isFalse();
        assertThat(classifier.isPainProcedure(procedure("sub-4", "Optometry Exam")))
                .isFalse();
        assertThat(classifier.isPainProcedure(procedure("sub-5", "Appendectomy")))
                .isFalse();

        // Bare "MILD" is intentionally excluded so unrelated sedation/discomfort notes do not match
        assertThat(classifier.isPainProcedure(procedure("sub-6", "Mild Sedation for Screening")))
                .isFalse();
        assertThat(classifier.isPainProcedure(procedure("sub-7", "Mild discomfort evaluation")))
                .isFalse();

        // Short positive token matches inside codeLabels when codeText is absent
        FhirProcedureSummary labelOnly = new FhirProcedureSummary(
                "lbl-1",
                "completed",
                null,
                List.of("Lumbar ESI procedure"),
                Instant.parse("2026-08-01T12:00:00Z"),
                null,
                null,
                null,
                null,
                List.of());
        assertThat(classifier.isPainProcedure(labelOnly)).isTrue();

        FhirProcedureSummary blankCode = new FhirProcedureSummary(
                "blank-1", "completed", "   ", List.of(), null, null, null, null, null, List.of());
        assertThat(classifier.isPainProcedure(blankCode)).isFalse();
    }

    private static FhirProcedureSummary procedure(String id, String codeText) {
        return new FhirProcedureSummary(
                id,
                "completed",
                codeText,
                List.of(codeText),
                Instant.parse("2026-10-01T12:00:00Z"),
                null,
                null,
                null,
                null,
                List.of());
    }
}
