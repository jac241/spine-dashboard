package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Procedure} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Procedure?patient={id}}) or from the loopback demo HAPI FHIR R4 server when
 * {@code spine.demo.enabled=true}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code Procedure.id}
 * @param status normalized lowercase FHIR {@code Procedure.status} (for example,
 *     {@code completed})
 * @param codeText primary procedure display text from {@code Procedure.code.text}, falling back to
 *     the first non-blank coding display/code when {@code code.text} is absent
 * @param codeLabels all extracted {@code Procedure.code} text, coding display, and fallback code
 *     labels
 * @param performedAt timestamp extracted from {@code performedDateTime} or
 *     {@code performedPeriod.start} (date-only values anchored at noon in the configured clinic
 *     timezone {@code spine.outpatient.clinic-timezone} so calendar dates never shift across
 *     timezones), or {@code null} when absent, partial ({@code YEAR} or {@code MONTH} precision
 *     without a known calendar day), or unparsed (such as {@code performedString})
 * @param performerPractitionerId local relative or same-server-base FHIR {@code Practitioner.id}
 *     from the first usable {@code Procedure.performer.actor} (having a local {@code Practitioner}
 *     reference or non-blank display), or {@code null} when that actor is display-only, external, or
 *     another resource type
 * @param performerDisplay inline display text from that same first usable
 *     {@code Procedure.performer.actor}, or {@code null}
 * @param locationId local relative or same-server-base FHIR {@code Location.id} from
 *     {@code Procedure.location}, or {@code null} when absent or referencing an external server
 * @param locationDisplay display text from {@code Procedure.location.display}, or {@code null}
 * @param bodySites one preferred human-readable display label per {@code Procedure.bodySite}
 *     concept ({@code text}, else first non-blank {@code coding.display}; raw codes omitted)
 */
public record FhirProcedureSummary(
        String fhirId,
        String status,
        @Nullable String codeText,
        List<String> codeLabels,
        @Nullable Instant performedAt,
        @Nullable String performerPractitionerId,
        @Nullable String performerDisplay,
        @Nullable String locationId,
        @Nullable String locationDisplay,
        List<String> bodySites) {

    public FhirProcedureSummary {
        codeLabels = List.copyOf(codeLabels);
        bodySites = List.copyOf(bodySites);
    }

    static Builder builder(String fhirId, String status) {
        return new Builder(fhirId, status);
    }

    static final class Builder {

        private final String fhirId;
        private final String status;
        private @Nullable String codeText;
        private List<String> codeLabels = List.of();
        private @Nullable Instant performedAt;
        private @Nullable String performerPractitionerId;
        private @Nullable String performerDisplay;
        private @Nullable String locationId;
        private @Nullable String locationDisplay;
        private List<String> bodySites = List.of();

        private Builder(String fhirId, String status) {
            this.fhirId = fhirId;
            this.status = status;
        }

        Builder codeText(@Nullable String codeText) {
            this.codeText = codeText;
            return this;
        }

        Builder codeLabels(List<String> codeLabels) {
            this.codeLabels = codeLabels;
            return this;
        }

        Builder performedAt(@Nullable Instant performedAt) {
            this.performedAt = performedAt;
            return this;
        }

        Builder performerPractitionerId(@Nullable String performerPractitionerId) {
            this.performerPractitionerId = performerPractitionerId;
            return this;
        }

        Builder performerDisplay(@Nullable String performerDisplay) {
            this.performerDisplay = performerDisplay;
            return this;
        }

        Builder locationId(@Nullable String locationId) {
            this.locationId = locationId;
            return this;
        }

        Builder locationDisplay(@Nullable String locationDisplay) {
            this.locationDisplay = locationDisplay;
            return this;
        }

        Builder bodySites(List<String> bodySites) {
            this.bodySites = bodySites;
            return this;
        }

        FhirProcedureSummary build() {
            return new FhirProcedureSummary(
                    fhirId,
                    status,
                    codeText,
                    codeLabels,
                    performedAt,
                    performerPractitionerId,
                    performerDisplay,
                    locationId,
                    locationDisplay,
                    bodySites);
        }
    }
}
