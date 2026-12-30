package edu.jefferson.spine.painmanagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirProcedureSummary;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link PainMedicationService} verifying defensive {@code status=active} checks,
 * {@code doNotPerform=true} negation exclusion, {@code category} checks ({@code community}/
 * {@code discharge}/empty vs. {@code inpatient}/{@code outpatient}), intent filtering ({@code order}/
 * sub-intents/{@code plan}/absent vs. {@code proposal}/{@code option}), Schedule II opioid
 * inclusion, verbatim {@code dosageInstruction} preservation, 1:1 renewal preservation,
 * deterministic sorting, empty state, HTTP {@code 401} propagation, and non-{@code 401} outage
 * wrapping.
 */
class PainMedicationServiceTest {

    @Test
    void enforcesStatusCategoryIntentFiltersPreservesOneToOneRenewalsAndSortsNewestFirst() {
        StubGateway gateway = new StubGateway();
        gateway.medications = List.of(
                med(
                        "med-gaba-300",
                        "active",
                        "order",
                        List.of("community"),
                        "Gabapentin 300 mg oral capsule",
                        "Take 1 capsule three times daily.",
                        Instant.parse("2026-12-15T15:00:00Z"),
                        "Dr. Priya Nair, MD"),
                med(
                        "med-gaba-100",
                        "active",
                        "original-order",
                        List.of("discharge"),
                        "Gabapentin 100 mg oral capsule",
                        "Take 1 capsule at bedtime.",
                        Instant.parse("2026-12-01T15:00:00Z"),
                        "Dr. Priya Nair, MD"),
                med(
                        "med-plan-intent",
                        "active",
                        "plan",
                        List.of("community"),
                        "Meloxicam 15 mg oral tablet",
                        "Take 1 tablet daily.",
                        Instant.parse("2026-12-10T15:00:00Z"),
                        null),
                med(
                        "med-absent-cat-intent-b",
                        "active",
                        null,
                        List.of(),
                        "Naproxen 500 mg oral tablet",
                        "   ",
                        null,
                        "   "),
                med("med-absent-cat-intent-a", "active", "   ", List.of(), "Diclofenac 1% gel", null, null, null),
                // Non-active statuses rejected defensively
                med(
                        "med-completed",
                        "completed",
                        "order",
                        List.of("community"),
                        "Methylprednisolone Dosepak",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-stopped",
                        "stopped",
                        "order",
                        List.of("community"),
                        "Cyclobenzaprine 5 mg oral tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-on-hold",
                        "on-hold",
                        "order",
                        List.of("community"),
                        "Gabapentin 600 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-cancelled",
                        "cancelled",
                        "order",
                        List.of("community"),
                        "Baclofen 10 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-draft",
                        "draft",
                        "order",
                        List.of("community"),
                        "Tizanidine 2 mg tablet",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-entered-in-error",
                        "entered-in-error",
                        "order",
                        List.of("community"),
                        "Lidocaine 5% patch",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-unknown",
                        "unknown",
                        "order",
                        List.of("community"),
                        "Pregabalin 75 mg capsule",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                med(
                        "med-blank-status",
                        "",
                        "order",
                        List.of("community"),
                        "Duloxetine 30 mg capsule",
                        null,
                        Instant.parse("2026-12-20T15:00:00Z"),
                        null),
                // Inpatient-only and outpatient-only CAM orders rejected defensively
                med(
                        "med-inpatient",
                        "active",
                        "order",
                        List.of("inpatient"),
                        "Ketorolac 30 mg IV",
                        null,
                        Instant.parse("2026-12-22T15:00:00Z"),
                        null),
                med(
                        "med-outpatient-cam",
                        "active",
                        "order",
                        List.of("outpatient"),
                        "Lidocaine injection",
                        null,
                        Instant.parse("2026-12-22T15:00:00Z"),
                        null),
                // proposal and option intents rejected
                med(
                        "med-proposal",
                        "active",
                        "proposal",
                        List.of("community"),
                        "Celecoxib 200 mg capsule",
                        null,
                        Instant.parse("2026-12-23T15:00:00Z"),
                        null),
                med(
                        "med-option",
                        "active",
                        "option",
                        List.of("community"),
                        "Tramadol 50 mg tablet",
                        null,
                        Instant.parse("2026-12-23T15:00:00Z"),
                        null),
                // Excluded non-pain / aspirin combo
                med(
                        "med-apixaban",
                        "active",
                        "order",
                        List.of("community"),
                        "Apixaban (Eliquis) 5 mg oral tablet",
                        null,
                        Instant.parse("2026-12-24T15:00:00Z"),
                        null),
                med(
                        "med-aspirin-combo",
                        "active",
                        "order",
                        List.of("community"),
                        "Acetaminophen / Aspirin / Caffeine",
                        null,
                        Instant.parse("2026-12-24T15:00:00Z"),
                        null),
                // Negated doNotPerform=true medication excluded
                new FhirMedicationRequestSummary(
                        "med-negated-ibuprofen",
                        "active",
                        "order",
                        List.of("community"),
                        List.of("Ibuprofen 400 mg oral tablet"),
                        "Ibuprofen 400 mg oral tablet",
                        "Do not take",
                        Instant.parse("2026-12-25T15:00:00Z"),
                        "Dr. Priya Nair, MD",
                        true),
                // Included Schedule II opioid and combination product
                med(
                        "med-oxycodone",
                        "active",
                        "order",
                        List.of("community"),
                        "Oxycodone 5 mg oral tablet",
                        "Take 1 tablet every 6 hours as needed.",
                        Instant.parse("2026-12-16T15:00:00Z"),
                        "Dr. Priya Nair, MD"),
                med(
                        "med-oxy-apap",
                        "active",
                        "order",
                        List.of("community"),
                        "Oxycodone-Acetaminophen 5 mg-325 mg oral tablet",
                        "Take 1 tablet every 6 hours as needed.",
                        Instant.parse("2026-12-14T15:00:00Z"),
                        "Dr. Priya Nair, MD"));

        PainMedicationService service = newService(gateway);
        List<PainMedication> results = service.loadMedications("pat-elena", FhirCallContext.epic("tok"));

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
        StubGateway gateway = new StubGateway();
        gateway.medications = List.of(med(
                "med-meloxicam-hold",
                "active",
                "order",
                List.of("community"),
                "Meloxicam 15 mg oral tablet",
                "Hold before surgery.",
                Instant.parse("2026-12-10T15:00:00Z"),
                "Dr. Priya Nair, MD"));

        PainMedicationService service = newService(gateway);
        List<PainMedication> results = service.loadMedications("pat-hold", FhirCallContext.epic("tok"));
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().dosageInstruction()).isEqualTo("Hold before surgery.");
    }

    @Test
    void usesFallbackTitleWhenMedicationDisplayIsNullAndHandlesEmptyResults() {
        StubGateway gateway = new StubGateway();
        gateway.medications = List.of(new FhirMedicationRequestSummary(
                "med-label-only",
                "active",
                "order",
                List.of("community"),
                List.of("Gabapentin 300 mg oral capsule", "310431"),
                null,
                null,
                Instant.parse("2026-12-01T12:00:00Z"),
                null));

        PainMedicationService service = newService(gateway);
        List<PainMedication> results = service.loadMedications("pat-lbl", FhirCallContext.epic("tok"));
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().title()).isEqualTo("Spine Pain Medication");
        assertThat(results.getFirst().title()).doesNotContain("310431");

        gateway.medications = List.of();
        assertThat(service.loadMedications("pat-empty", FhirCallContext.epic("tok")))
                .isEmpty();
    }

    @Test
    void propagates401AndWrapsNon401Errors() {
        StubGateway gateway = new StubGateway();
        gateway.onFetchMedications = () -> {
            throw new FhirUnauthorizedException("Expired token");
        };
        PainMedicationService service = newService(gateway);
        assertThatThrownBy(() -> service.loadMedications("pat-401", FhirCallContext.epic("bad-tok")))
                .isInstanceOf(FhirUnauthorizedException.class);

        gateway.onFetchMedications = () -> {
            throw new RuntimeException("Upstream 500");
        };
        assertThatThrownBy(() -> service.loadMedications("pat-500", FhirCallContext.epic("tok")))
                .isInstanceOf(FhirDataUnavailableException.class);
    }

    private static PainMedicationService newService(StubGateway gateway) {
        FhirProperties fhirProps = new FhirProperties(
                "https://example.invalid/FHIR/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(5));
        return new PainMedicationService(
                gateway,
                new FhirCallScope(fhirProps),
                new PainMedicationClassifier(PainManagementProperties.defaults()));
    }

    private static FhirMedicationRequestSummary med(
            String id,
            String status,
            @Nullable String intent,
            List<String> categories,
            String display,
            @Nullable String dosage,
            @Nullable Instant authoredOn,
            @Nullable String requester) {
        return new FhirMedicationRequestSummary(
                id, status, intent, categories, List.of(display), display, dosage, authoredOn, requester);
    }

    private static final class StubGateway implements FhirOutpatientGateway {
        List<FhirMedicationRequestSummary> medications = List.of();

        @Nullable
        Runnable onFetchMedications;

        @Override
        public List<FhirAppointmentSummary> fetchAppointments(
                String fhirPatientId,
                FhirCallContext callContext,
                String serviceCategory,
                Collection<String> statuses,
                LocalDate fromDate) {
            return List.of();
        }

        @Override
        public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
            return Optional.empty();
        }

        @Override
        public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
                String practitionerId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
            return Optional.empty();
        }

        @Override
        public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext) {
            return List.of();
        }

        @Override
        public List<FhirMedicationRequestSummary> fetchMedicationRequests(
                String fhirPatientId, FhirCallContext callContext) {
            if (onFetchMedications != null) {
                onFetchMedications.run();
            }
            return medications;
        }
    }
}
