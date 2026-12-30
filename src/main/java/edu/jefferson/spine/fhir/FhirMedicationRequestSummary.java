package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code MedicationRequest} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}) or from
 * the loopback demo HAPI FHIR R4 server when {@code spine.demo.enabled=true}. Not persisted in
 * PostgreSQL. Never used to auto-compute anticoagulant or pre-operative medication holds.
 *
 * @param fhirId FHIR {@code MedicationRequest.id}
 * @param status normalized lowercase FHIR {@code MedicationRequest.status}, or empty string when
 *     absent or extension-only
 * @param intent normalized lowercase FHIR {@code MedicationRequest.intent}, or {@code null} when
 *     absent or extension-only
 * @param categories normalized lowercase {@code MedicationRequest.category} coding codes
 * @param medicationLabels classification labels extracted from {@code medicationCodeableConcept}
 *     ({@code text}, coding displays, and coding codes), {@code medicationReference.display}, and
 *     in-memory {@code #contained} {@code Medication.code} labels
 * @param medicationDisplay single preferred human-readable medication name
 *     ({@code medicationCodeableConcept.text}, else first non-blank {@code coding.display}, else
 *     {@code medicationReference.display}, else in-memory {@code #contained}
 *     {@code Medication.code} display; raw numeric RxNorm codes omitted), or {@code null} when no
 *     human-readable label exists
 * @param dosageInstruction first non-blank {@code dosageInstruction.patientInstruction}, falling
 *     back to the first non-blank {@code dosageInstruction.text}, or {@code null} when absent
 * @param authoredOn timestamp from {@code MedicationRequest.authoredOn} (date-only values anchored
 *     at noon in the configured clinic timezone {@code spine.outpatient.clinic-timezone} so
 *     calendar dates never shift across timezones), or {@code null} when absent or partial
 *     ({@code YEAR} or {@code MONTH} precision)
 * @param requesterDisplay inline display text from {@code MedicationRequest.requester.display}, or
 *     {@code null} when absent or extension-only
 * @param doNotPerform {@code true} when {@code MedicationRequest.doNotPerform} explicitly carries
 *     the boolean value {@code true} (extension-only elements without a value evaluate to
 *     {@code false}), indicating the prescriber prohibited the medication
 */
public record FhirMedicationRequestSummary(
        String fhirId,
        String status,
        @Nullable String intent,
        List<String> categories,
        List<String> medicationLabels,
        @Nullable String medicationDisplay,
        @Nullable String dosageInstruction,
        @Nullable Instant authoredOn,
        @Nullable String requesterDisplay,
        boolean doNotPerform) {

    public FhirMedicationRequestSummary {
        categories = List.copyOf(categories);
        medicationLabels = List.copyOf(medicationLabels);
    }

    /**
     * Convenience constructor defaulting {@code doNotPerform} to {@code false}.
     *
     * @param fhirId FHIR {@code MedicationRequest.id}
     * @param status normalized lowercase FHIR {@code MedicationRequest.status}
     * @param intent normalized lowercase FHIR {@code MedicationRequest.intent}, or {@code null}
     * @param categories normalized lowercase category codes or fallback labels
     * @param medicationLabels classification labels for keyword/exclusion matching
     * @param medicationDisplay single preferred human-readable medication name, or {@code null}
     * @param dosageInstruction first non-blank {@code patientInstruction} or {@code text}, or
     *     {@code null}
     * @param authoredOn timestamp from {@code authoredOn}, or {@code null}
     * @param requesterDisplay inline requester display text, or {@code null}
     */
    public FhirMedicationRequestSummary(
            String fhirId,
            String status,
            @Nullable String intent,
            List<String> categories,
            List<String> medicationLabels,
            @Nullable String medicationDisplay,
            @Nullable String dosageInstruction,
            @Nullable Instant authoredOn,
            @Nullable String requesterDisplay) {
        this(
                fhirId,
                status,
                intent,
                categories,
                medicationLabels,
                medicationDisplay,
                dosageInstruction,
                authoredOn,
                requesterDisplay,
                false);
    }

    static Builder builder(String fhirId, String status) {
        return new Builder(fhirId, status);
    }

    static final class Builder {

        private final String fhirId;
        private final String status;
        private @Nullable String intent;
        private List<String> categories = List.of();
        private List<String> medicationLabels = List.of();
        private @Nullable String medicationDisplay;
        private @Nullable String dosageInstruction;
        private @Nullable Instant authoredOn;
        private @Nullable String requesterDisplay;
        private boolean doNotPerform;

        private Builder(String fhirId, String status) {
            this.fhirId = fhirId;
            this.status = status;
        }

        Builder intent(@Nullable String intent) {
            this.intent = intent;
            return this;
        }

        Builder categories(List<String> categories) {
            this.categories = categories;
            return this;
        }

        Builder medicationLabels(List<String> medicationLabels) {
            this.medicationLabels = medicationLabels;
            return this;
        }

        Builder medicationDisplay(@Nullable String medicationDisplay) {
            this.medicationDisplay = medicationDisplay;
            return this;
        }

        Builder dosageInstruction(@Nullable String dosageInstruction) {
            this.dosageInstruction = dosageInstruction;
            return this;
        }

        Builder authoredOn(@Nullable Instant authoredOn) {
            this.authoredOn = authoredOn;
            return this;
        }

        Builder requesterDisplay(@Nullable String requesterDisplay) {
            this.requesterDisplay = requesterDisplay;
            return this;
        }

        Builder doNotPerform(boolean doNotPerform) {
            this.doNotPerform = doNotPerform;
            return this;
        }

        FhirMedicationRequestSummary build() {
            return new FhirMedicationRequestSummary(
                    fhirId,
                    status,
                    intent,
                    categories,
                    medicationLabels,
                    medicationDisplay,
                    dosageInstruction,
                    authoredOn,
                    requesterDisplay,
                    doNotPerform);
        }
    }
}
