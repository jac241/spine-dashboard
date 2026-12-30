package edu.jefferson.spine.painmanagement;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static edu.jefferson.spine.support.FhirWireMockStubs.EPIC_BASE;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirOk;
import static edu.jefferson.spine.support.FhirWireMockStubs.fhirStatus;
import static edu.jefferson.spine.support.FhirWireMockStubs.medicationRequest;
import static edu.jefferson.spine.support.FhirWireMockStubs.rawBundleJson;
import static edu.jefferson.spine.support.FhirWireMockStubs.stubMedications;
import static edu.jefferson.spine.support.FhirWireMockStubs.toJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spring integration tests for {@link PainMedicationService} verifying defensive
 * {@code status=active} checks, {@code doNotPerform=true} negation exclusion, {@code category}
 * filtering ({@code community}/{@code discharge}/empty vs. {@code inpatient}/{@code outpatient}),
 * intent filtering ({@code order}/sub-intents/{@code plan}/absent vs. {@code proposal}/
 * {@code option}), Schedule II opioid inclusion, verbatim {@code dosageInstruction} preservation,
 * 1:1 renewal preservation, fallback title on numeric-only display, HTTP {@code 401} propagation,
 * and non-{@code 401} outage wrapping over WireMock FHIR R4.
 */
class PainMedicationServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PainMedicationService painMedicationService;

    @Test
    void enforcesStatusCategoryIntentFiltersPreservesOneToOneRenewalsAndSortsNewestFirst() {
        String bundle = rawBundleJson(
                toJson(medicationRequest(
                        "med-gaba-300",
                        "active",
                        "order",
                        List.of("community"),
                        "Gabapentin 300 mg oral capsule",
                        "Take 1 capsule three times daily.",
                        Instant.parse("2026-12-15T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        false)),
                toJson(medicationRequest(
                        "med-gaba-100",
                        "active",
                        "original-order",
                        List.of("discharge"),
                        "Gabapentin 100 mg oral capsule",
                        "Take 1 capsule at bedtime.",
                        Instant.parse("2026-12-01T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        false)),
                toJson(medicationRequest(
                        "med-plan-intent",
                        "active",
                        "plan",
                        List.of("community"),
                        "Meloxicam 15 mg oral tablet",
                        "Take 1 tablet daily.",
                        Instant.parse("2026-12-10T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-absent-cat-intent-b",
                        "active",
                        null,
                        List.of(),
                        "Naproxen 500 mg oral tablet",
                        "   ",
                        null,
                        "   ",
                        false)),
                toJson(medicationRequest(
                        "med-absent-cat-intent-a",
                        "active",
                        null,
                        List.of(),
                        "Diclofenac 1% gel",
                        null,
                        null,
                        null,
                        false)),
                // Non-active statuses rejected defensively
                toJson(medicationRequest(
                        "med-completed",
                        "completed",
                        "order",
                        List.of("community"),
                        "Methylprednisolone Dosepak",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-stopped",
                        "stopped",
                        "order",
                        List.of("community"),
                        "Cyclobenzaprine 5 mg oral tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-on-hold",
                        "on-hold",
                        "order",
                        List.of("community"),
                        "Gabapentin 600 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-cancelled",
                        "cancelled",
                        "order",
                        List.of("community"),
                        "Baclofen 10 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-draft",
                        "draft",
                        "order",
                        List.of("community"),
                        "Tizanidine 2 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-entered-in-error",
                        "entered-in-error",
                        "order",
                        List.of("community"),
                        "Lidocaine 5% patch",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-unknown",
                        "unknown",
                        "order",
                        List.of("community"),
                        "Pregabalin 75 mg capsule",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null,
                        false)),
                // Missing status rejected defensively
                """
                {"resourceType":"MedicationRequest","id":"med-missing-status","intent":"order",\
                "category":[{"coding":[{"code":"community"}]}],\
                "medicationCodeableConcept":{"text":"Duloxetine 30 mg capsule"}}
                """,
                // Inpatient-only (including text-only) and outpatient-only orders rejected defensively
                """
                {"resourceType":"MedicationRequest","id":"med-inpatient-text","status":"active","intent":"order",\
                "category":[{"text":"Inpatient"}],\
                "medicationCodeableConcept":{"text":"Ketorolac 30 mg IV"}}
                """,
                toJson(medicationRequest(
                        "med-outpatient-cam",
                        "active",
                        "order",
                        List.of("outpatient"),
                        "Lidocaine injection",
                        null,
                        Instant.parse("2026-12-22T15:00:00Z"),
                        null,
                        false)),
                // proposal and option intents rejected
                toJson(medicationRequest(
                        "med-proposal",
                        "active",
                        "proposal",
                        List.of("community"),
                        "Celecoxib 200 mg capsule",
                        null,
                        Instant.parse("2026-12-23T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-option",
                        "active",
                        "option",
                        List.of("community"),
                        "Tramadol 50 mg tablet",
                        null,
                        Instant.parse("2026-12-23T15:00:00Z"),
                        null,
                        false)),
                // Excluded blood thinners / aspirin combo
                toJson(medicationRequest(
                        "med-apixaban",
                        "active",
                        "order",
                        List.of("community"),
                        "Apixaban (Eliquis) 5 mg oral tablet",
                        null,
                        Instant.parse("2026-12-24T15:00:00Z"),
                        null,
                        false)),
                toJson(medicationRequest(
                        "med-aspirin-combo",
                        "active",
                        "order",
                        List.of("community"),
                        "Acetaminophen / Aspirin / Caffeine",
                        null,
                        Instant.parse("2026-12-24T15:00:00Z"),
                        null,
                        false)),
                // Negated doNotPerform=true medication excluded
                toJson(medicationRequest(
                        "med-negated-ibuprofen",
                        "active",
                        "order",
                        List.of("community"),
                        "Ibuprofen 400 mg oral tablet",
                        "Do not take",
                        Instant.parse("2026-12-25T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        true)),
                // Included Schedule II opioid and combination product
                toJson(medicationRequest(
                        "med-oxycodone",
                        "active",
                        "order",
                        List.of("community"),
                        "Oxycodone 5 mg oral tablet",
                        "Take 1 tablet every 6 hours as needed.",
                        Instant.parse("2026-12-16T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        false)),
                toJson(medicationRequest(
                        "med-oxy-apap",
                        "active",
                        "order",
                        List.of("community"),
                        "Oxycodone-Acetaminophen 5 mg-325 mg oral tablet",
                        "Take 1 tablet every 6 hours as needed.",
                        Instant.parse("2026-12-14T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        false)));

        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-elena"))
                .willReturn(fhirOk(bundle)));

        List<PainMedication> results = painMedicationService.loadMedications("pat-elena", FhirCallContext.epic("tok"));

        assertThat(results)
                .extracting(PainMedication::fhirMedicationRequestId)
                .containsExactly(
                        "med-oxycodone",
                        "med-gaba-300",
                        "med-oxy-apap",
                        "med-plan-intent",
                        "med-gaba-100",
                        "med-absent-cat-intent-a",
                        "med-absent-cat-intent-b");
        assertThat(results.get(1).dosageInstruction()).isEqualTo("Take 1 capsule three times daily.");
        assertThat(results.get(1).requesterDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(results.get(6).dosageInstruction()).isNull();
        assertThat(results.get(6).requesterDisplay()).isNull();
    }

    @Test
    void preservesVerbatimDosageInstructionsIncludingHoldWording() {
        stubMedications(
                WIRE_MOCK,
                EPIC_BASE,
                "pat-hold",
                List.of(medicationRequest(
                        "med-meloxicam-hold",
                        "active",
                        "order",
                        List.of("community"),
                        "Meloxicam 15 mg oral tablet",
                        "Hold before surgery.",
                        Instant.parse("2026-12-10T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        false)));

        List<PainMedication> results = painMedicationService.loadMedications("pat-hold", FhirCallContext.epic("tok"));
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().dosageInstruction()).isEqualTo("Hold before surgery.");
    }

    @Test
    void usesFallbackTitleWhenMedicationDisplayIsNumericOnlyAndHandlesEmptyResults() {
        // Numeric-only text ("310431") is skipped for patient display while coding.code ("gabapentin") still classifies
        String numericDisplayBundle = rawBundleJson("""
                {"resourceType":"MedicationRequest","id":"med-label-only","status":"active","intent":"order",\
                "category":[{"coding":[{"code":"community"}]}],\
                "medicationCodeableConcept":{"text":"310431","coding":[{"code":"310431"},{"code":"gabapentin"}]},\
                "authoredOn":"2026-12-01T12:00:00Z"}
                """);
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-lbl"))
                .willReturn(fhirOk(numericDisplayBundle)));

        List<PainMedication> results = painMedicationService.loadMedications("pat-lbl", FhirCallContext.epic("tok"));
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().title()).isEqualTo("Spine Pain Medication");
        assertThat(results.getFirst().title()).doesNotContain("310431");

        stubMedications(WIRE_MOCK, EPIC_BASE, "pat-empty", List.of());
        assertThat(painMedicationService.loadMedications("pat-empty", FhirCallContext.epic("tok")))
                .isEmpty();
    }

    @Test
    void propagates401AndWrapsNon401Errors() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-401"))
                .willReturn(fhirStatus(401)));
        assertThatThrownBy(() -> painMedicationService.loadMedications("pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        WIRE_MOCK.stubFor(get(urlPathEqualTo(EPIC_BASE + "/MedicationRequest"))
                .withQueryParam("patient", equalTo("pat-500"))
                .willReturn(fhirStatus(500)));
        assertThatThrownBy(() -> painMedicationService.loadMedications("pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }
}
