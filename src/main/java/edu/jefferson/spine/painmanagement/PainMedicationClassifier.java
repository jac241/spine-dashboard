package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import edu.jefferson.spine.fhir.FhirTermMatcher;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable OR-match inclusion keywords and higher-precedence exclusion rules across
 * active {@code community}/{@code discharge} FHIR R4 {@code MedicationRequest} summaries to isolate
 * spine pain pharmacotherapy (including Schedule II opioids for chronic spine pain patients
 * alongside non-opioid agents).
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in
 * {@link PainManagementProperties#medications()} against transient
 * {@link FhirMedicationRequestSummary} DTOs returned by
 * {@code FhirOutpatientGateway.fetchMedicationRequests}. Stores no patient data and executes no
 * network or database calls.
 *
 * <p><strong>Clinical Safety &amp; Matching Rules:</strong> Evaluates non-blank
 * {@code medicationDisplay} and {@code medicationLabels}. Higher-precedence exclusions (such as
 * {@code Aspirin}, anticoagulants, antiplatelets, and unrelated maintenance medications) always
 * override inclusion keywords. Strictly informational — this classifier <strong>never</strong>
 * auto-computes or implies anticoagulant or pre-operative medication holds from
 * {@code MedicationRequest}.
 */
@Component
public class PainMedicationClassifier {

    private final List<FhirTermMatcher> keywordMatchers;
    private final List<FhirTermMatcher> exclusionMatchers;

    public PainMedicationClassifier(PainManagementProperties painManagementProperties) {
        PainManagementProperties.Medications rules = painManagementProperties.medications();
        this.keywordMatchers = FhirTermMatcher.compile(rules.keywords());
        this.exclusionMatchers = FhirTermMatcher.compile(rules.exclusions());
    }

    /**
     * Returns whether a FHIR {@code MedicationRequest} matches configured spine pain inclusion
     * rules without triggering any higher-precedence exclusion term.
     *
     * @param medication transient FHIR {@code MedicationRequest} summary
     * @return {@code true} if classified as an active spine pain medication for read-only display
     */
    boolean isPainMedication(FhirMedicationRequestSummary medication) {
        List<String> candidates = candidateTexts(medication);
        if (candidates.isEmpty() || FhirTermMatcher.matchesAny(exclusionMatchers, candidates)) {
            return false;
        }
        return FhirTermMatcher.matchesAny(keywordMatchers, candidates);
    }

    /**
     * Returns whether a FHIR {@code MedicationRequest} triggers any higher-precedence exclusion
     * term.
     *
     * @param medication transient FHIR {@code MedicationRequest} summary
     * @return {@code true} if excluded
     */
    boolean isExcludedMedication(FhirMedicationRequestSummary medication) {
        return FhirTermMatcher.matchesAny(exclusionMatchers, candidateTexts(medication));
    }

    private static List<String> candidateTexts(FhirMedicationRequestSummary medication) {
        List<String> candidates = new ArrayList<>();
        String display = medication.medicationDisplay();
        if (display != null && !display.isBlank()) {
            candidates.add(display);
        }
        for (String label : medication.medicationLabels()) {
            if (!label.isBlank()) {
                candidates.add(label);
            }
        }
        return candidates;
    }
}
