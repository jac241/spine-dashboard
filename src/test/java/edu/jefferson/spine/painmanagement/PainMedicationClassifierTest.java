package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainMedicationClassifier} covering all 49 generic/brand inclusions
 * (including Schedule II opioids and combination products for chronic spine pain patients), all 22
 * higher-precedence exclusions (including {@code Aspirin} combinations, anticoagulants,
 * antiplatelets, and maintenance meds), and {@code medicationLabels} fallback matching.
 */
class PainMedicationClassifierTest {

    private final PainMedicationClassifier classifier =
            new PainMedicationClassifier(PainManagementProperties.defaults());

    @Test
    void matchesAllDefaultNonOpioidSpinePainKeywordsAndBrands() {
        for (String name : List.of(
                "Gabapentin 300 mg oral capsule",
                "Neurontin 100 mg capsule",
                "Pregabalin 75 mg oral capsule",
                "Lyrica 75 mg capsule",
                "Duloxetine 30 mg delayed release capsule",
                "Cymbalta 60 mg capsule",
                "Meloxicam 15 mg oral tablet",
                "Mobic 15 mg tablet",
                "Ibuprofen 400 mg oral tablet",
                "Advil 200 mg tablet",
                "Motrin 600 mg tablet",
                "Naproxen 500 mg oral tablet",
                "Aleve 220 mg caplet",
                "Celecoxib 200 mg capsule",
                "Celebrex 200 mg capsule",
                "Diclofenac 1% topical gel",
                "Voltaren gel",
                "Ketorolac 10 mg oral tablet",
                "Toradol 10 mg tablet",
                "Methylprednisolone Dosepak",
                "Medrol Dosepak",
                "Prednisone 10 mg tablet",
                "Dexamethasone 4 mg tablet",
                "Cyclobenzaprine 5 mg oral tablet",
                "Flexeril 5 mg tablet",
                "Tizanidine 2 mg tablet",
                "Zanaflex 4 mg capsule",
                "Methocarbamol 500 mg tablet",
                "Robaxin 750 mg tablet",
                "Baclofen 10 mg oral tablet",
                "Acetaminophen 500 mg tablet",
                "Tylenol 500 mg caplet",
                "Tramadol 50 mg tablet",
                "Lidocaine 5% topical patch")) {
            assertThat(classifier.isPainMedication(medication("id-" + name, name)))
                    .as("Expected pain medication match for: %s", name)
                    .isTrue();
        }
    }

    @Test
    void matchesScheduleTwoOpioidsAndCombinationsByDefault() {
        for (String opioid : List.of(
                "Oxycodone 5 mg oral tablet",
                "OxyContin 10 mg ER tablet",
                "Percocet 5 mg-325 mg oral tablet",
                "Hydrocodone 5 mg oral tablet",
                "Norco 5 mg-325 mg oral tablet",
                "Vicodin 5 mg-300 mg oral tablet",
                "Hydromorphone 2 mg tablet",
                "Dilaudid 2 mg tablet",
                "Morphine 15 mg ER tablet",
                "MS Contin 15 mg ER tablet",
                "Fentanyl 25 mcg/hr patch",
                "Methadone 5 mg oral tablet",
                "Tapentadol 50 mg oral tablet",
                "Nucynta 50 mg oral tablet",
                "Oxymorphone 5 mg oral tablet",
                "Oxycodone-Acetaminophen 5 mg-325 mg oral tablet",
                "Hydrocodone-Acetaminophen 5 mg-325 mg oral tablet")) {
            assertThat(classifier.isPainMedication(medication("opioid-" + opioid, opioid)))
                    .as("Expected Schedule II opioid match by default: %s", opioid)
                    .isTrue();
        }
    }

    @Test
    void excludesAllAnticoagulantsAspirinCombosAndMaintenanceMedsWithHigherPrecedence() {
        for (String excluded : List.of(
                "Apixaban (Eliquis) 5 mg oral tablet",
                "Eliquis 2.5 mg tablet",
                "Warfarin 5 mg tablet",
                "Coumadin 5 mg tablet",
                "Rivaroxaban 20 mg tablet",
                "Xarelto 10 mg tablet",
                "Dabigatran 150 mg capsule",
                "Pradaxa 150 mg capsule",
                "Enoxaparin 40 mg syringe",
                "Lovenox 40 mg injection",
                "Clopidogrel 75 mg oral tablet",
                "Plavix 75 mg tablet",
                "Ticagrelor 90 mg tablet",
                "Brilinta 90 mg tablet",
                "Prasugrel 10 mg tablet",
                "Effient 10 mg tablet",
                "Heparin 5000 units vial",
                "Aspirin 81 mg oral tablet",
                "Acetaminophen / Aspirin / Caffeine",
                "Atorvastatin 20 mg oral tablet",
                "Lisinopril 10 mg oral tablet",
                "Metformin 500 mg oral tablet",
                "Cetirizine 10 mg oral tablet",
                "Vitamin D3 1000 IU oral capsule")) {
            assertThat(classifier.isPainMedication(medication("ex-" + excluded, excluded)))
                    .as("Expected exclusion for: %s", excluded)
                    .isFalse();
        }

        assertThat(classifier.isExcludedMedication(medication("ex-combo", "Acetaminophen / Aspirin / Caffeine")))
                .isTrue();
    }

    @Test
    void matchesMedicationLabelsFallbackAndRejectsBlankEntries() {
        FhirMedicationRequestSummary labelOnly = new FhirMedicationRequestSummary(
                "lbl-1",
                "active",
                "order",
                List.of("community"),
                List.of("Gabapentin 300 mg oral capsule"),
                null,
                null,
                Instant.parse("2026-12-01T12:00:00Z"),
                null);
        assertThat(classifier.isPainMedication(labelOnly)).isTrue();

        FhirMedicationRequestSummary blank = new FhirMedicationRequestSummary(
                "blank-1", "active", "order", List.of("community"), List.of(), "   ", null, null, null);
        assertThat(classifier.isPainMedication(blank)).isFalse();
    }

    private static FhirMedicationRequestSummary medication(String id, String display) {
        return new FhirMedicationRequestSummary(
                id,
                "active",
                "order",
                List.of("community"),
                List.of(display),
                display,
                null,
                Instant.parse("2026-12-01T12:00:00Z"),
                null);
    }
}
