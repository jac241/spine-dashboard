package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirTermMatcher;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable OR-match inclusion keywords and higher-precedence exclusion rules across
 * FHIR R4 {@code Procedure} summaries to isolate spine pain interventions (epidural injections,
 * medial branch blocks, radiofrequency ablations, discograms, and related procedures).
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in
 * {@link PainManagementProperties#procedures()} against transient {@link FhirProcedureSummary} DTOs
 * returned by {@code FhirOutpatientGateway.fetchProcedures}. Stores no patient data and executes no
 * network or database calls.
 *
 * <p><strong>Matching Rules:</strong> Evaluates non-blank {@code codeText} and {@code codeLabels}.
 * Higher-precedence exclusions (such as {@code Colonoscopy}, {@code Appendectomy},
 * {@code Electrocardiogram}, {@code ECG}, {@code EKG}, {@code Physical Therapy}, {@code PT}, and
 * {@code Cataract}) always override inclusion keywords. Short tokens of length {@code <= 3} (such
 * as {@code ESI}, {@code RFA}, {@code ECG}, {@code EKG}, and {@code PT}) match on alphanumeric word
 * boundaries via {@link FhirTermMatcher}.
 */
@Component
public class PainProcedureClassifier {

    private final List<FhirTermMatcher> keywordMatchers;
    private final List<FhirTermMatcher> exclusionMatchers;

    public PainProcedureClassifier(PainManagementProperties painManagementProperties) {
        PainManagementProperties.Procedures rules = painManagementProperties.procedures();
        this.keywordMatchers = FhirTermMatcher.compile(rules.keywords());
        this.exclusionMatchers = FhirTermMatcher.compile(rules.exclusions());
    }

    /**
     * Returns whether a FHIR {@code Procedure} matches spine pain inclusion rules without
     * triggering any higher-precedence exclusion term.
     *
     * @param procedure transient FHIR {@code Procedure} summary
     * @return {@code true} if classified as a spine pain procedure
     */
    boolean isPainProcedure(FhirProcedureSummary procedure) {
        List<String> candidates = candidateTexts(procedure);
        if (candidates.isEmpty() || FhirTermMatcher.matchesAny(exclusionMatchers, candidates)) {
            return false;
        }
        return FhirTermMatcher.matchesAny(keywordMatchers, candidates);
    }

    /**
     * Returns whether a FHIR {@code Procedure} triggers any higher-precedence exclusion term.
     *
     * @param procedure transient FHIR {@code Procedure} summary
     * @return {@code true} if excluded
     */
    boolean isExcludedProcedure(FhirProcedureSummary procedure) {
        return FhirTermMatcher.matchesAny(exclusionMatchers, candidateTexts(procedure));
    }

    private static List<String> candidateTexts(FhirProcedureSummary procedure) {
        List<String> candidates = new ArrayList<>();
        String codeText = procedure.codeText();
        if (codeText != null && !codeText.isBlank()) {
            candidates.add(codeText);
        }
        for (String label : procedure.codeLabels()) {
            if (!label.isBlank()) {
                candidates.add(label);
            }
        }
        return candidates;
    }
}
