package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirMedicationRequestSummary;
import edu.jefferson.spine.fhir.FhirOutpatientGateway;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates read-only retrieval, defensive filtering, classification, and reverse-chronological
 * ordering of active {@code community}/{@code discharge} spine pain medications via
 * {@link FhirOutpatientGateway}.
 *
 * <p><strong>Data Provenance:</strong> Executes a live FHIR R4 read routed by
 * {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the seeded
 * loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}):
 * {@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}. Performs
 * zero PostgreSQL reads or writes and zero follow-up {@code GET /Medication/{id}} or
 * {@code GET /Practitioner/{id}} calls. Presentation formatting lives in
 * {@code edu.jefferson.spine.web.presenter}.
 *
 * <p><strong>Clinical Safety:</strong> Strictly informational read-only active pain medications.
 * This service <strong>never</strong> auto-computes anticoagulant or pre-operative medication holds
 * from {@code MedicationRequest} records, suppresses {@code on-hold}, {@code inpatient}-only, and
 * clinic-administered {@code outpatient}-only orders, and preserves 1:1 {@code MedicationRequest}
 * rows without collapsing renewals by drug name.
 */
@Service
public class PainMedicationService {

    private static final Logger log = LoggerFactory.getLogger(PainMedicationService.class);
    private static final String DEFAULT_MEDICATION_TITLE = "Spine Pain Medication";

    private final FhirOutpatientGateway outpatientGateway;
    private final FhirCallScope callScope;
    private final PainMedicationClassifier classifier;

    public PainMedicationService(
            FhirOutpatientGateway outpatientGateway, FhirCallScope callScope, PainMedicationClassifier classifier) {
        this.outpatientGateway = outpatientGateway;
        this.callScope = callScope;
        this.classifier = classifier;
    }

    /**
     * Loads and classifies active {@code community}/{@code discharge} spine pain medications for
     * the authenticated patient, preserving 1:1 {@code MedicationRequest} rows ordered by
     * {@code authoredOn} descending (nulls last, deterministic FHIR ID tie-breaker).
     *
     * <p><strong>Data Provenance:</strong> Queries FHIR R4
     * {@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}.
     * Applies defensive filtering for {@code status=active}, excludes negated
     * {@code doNotPerform=true} orders, checks {@code category} in
     * {@code community}/{@code discharge} or empty/absent (including text/display-only category
     * labels), and excludes {@code proposal}/{@code option} intents while retaining {@code order},
     * order sub-intents, {@code plan}, and absent/blank intents. Preserves prescriber
     * {@code dosageInstruction} text verbatim without rewriting clinical wording.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never from client-supplied request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable list of active spine pain medications sorted newest-first
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if upstream FHIR fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    public List<PainMedication> loadMedications(String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        List<FhirMedicationRequestSummary> rawMedications = callScope.runSingle(
                "pain-medications", () -> outpatientGateway.fetchMedicationRequests(fhirPatientId, callContext));

        List<PainMedication> results = rawMedications.stream()
                .filter(med -> "active".equalsIgnoreCase(med.status()))
                .filter(med -> !med.doNotPerform())
                .filter(PainMedicationService::isAllowedCategory)
                .filter(PainMedicationService::isAllowedIntent)
                .filter(classifier::isPainMedication)
                .sorted(Comparator.comparing(
                                FhirMedicationRequestSummary::authoredOn,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(FhirMedicationRequestSummary::fhirId))
                .map(PainMedicationService::toPainMedication)
                .toList();

        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        log.debug(
                "Pain Management medications pipeline completed: dataSource={}, totalMs={}, fetched={}, matched={}",
                callContext.dataSource(),
                totalMs,
                rawMedications.size(),
                results.size());

        return results;
    }

    private static boolean isAllowedCategory(FhirMedicationRequestSummary med) {
        List<String> categories = med.categories();
        if (categories.isEmpty()) {
            return true;
        }
        return categories.stream()
                .anyMatch(category -> "community".equalsIgnoreCase(category) || "discharge".equalsIgnoreCase(category));
    }

    private static boolean isAllowedIntent(FhirMedicationRequestSummary med) {
        String intent = med.intent();
        if (intent == null || intent.isBlank()) {
            return true;
        }
        String trimmed = intent.trim();
        return !"proposal".equalsIgnoreCase(trimmed) && !"option".equalsIgnoreCase(trimmed);
    }

    private static PainMedication toPainMedication(FhirMedicationRequestSummary med) {
        String title = resolveTitle(med.medicationDisplay());
        String dosageInstruction = cleanOptionalText(med.dosageInstruction());
        String requesterDisplay = cleanOptionalText(med.requesterDisplay());
        return new PainMedication(med.fhirId(), title, dosageInstruction, med.authoredOn(), requesterDisplay);
    }

    private static String resolveTitle(@Nullable String medicationDisplay) {
        if (medicationDisplay != null && !medicationDisplay.isBlank()) {
            return medicationDisplay.trim();
        }
        return DEFAULT_MEDICATION_TITLE;
    }

    private static @Nullable String cleanOptionalText(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
