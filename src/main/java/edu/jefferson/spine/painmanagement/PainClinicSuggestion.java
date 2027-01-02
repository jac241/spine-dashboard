package edu.jefferson.spine.painmanagement;

import org.jspecify.annotations.Nullable;

/**
 * Pure domain autocomplete suggestion for clinic / location inputs shared across the outside Pain
 * Management visit and procedure forms.
 *
 * <p><strong>Data Provenance:</strong> Computed per request by {@link PainVisitService} (via
 * {@code PainVisitAggregator}) or {@link PainProcedureService} (via
 * {@code PainProcedureAggregator}) by deduplicating on normalized clinic name with precedence
 * {@link Source#EPIC} &gt; {@link Source#RECENT} &gt; {@link Source#SUGGESTED}: live Epic FHIR R4
 * (or demo HAPI FHIR R4) Pain visits/referrals or procedures, local PostgreSQL
 * {@code pain_management_manual_visits} and/or {@code pain_management_manual_procedures}, and
 * static configuration {@code spine.outpatient.pain.suggested-clinics}. Performs zero external NPI
 * Registry network calls.
 *
 * @param clinicName display name of the pain clinic or location
 * @param streetAddress physical street/mailing address from FHIR {@code Location} when available,
 *     or {@code null} for telehealth, referral-only, recent, or suggested entries
 * @param lastSpecialistName most recent non-blank specialist name (never the Epic fallback team
 *     label), or {@code null} when unavailable
 * @param source winning provenance tier ({@link Source#EPIC}, {@link Source#RECENT}, or
 *     {@link Source#SUGGESTED})
 */
public record PainClinicSuggestion(
        String clinicName,
        @Nullable String streetAddress,
        @Nullable String lastSpecialistName,
        Source source) {

    /**
     * Provenance tier for a clinic suggestion, ordered from highest to lowest deduplication
     * precedence.
     */
    public enum Source {
        /**
         * Derived from the patient's Epic Pain visits, active referral, or completed Epic
         * {@code Procedure} records.
         */
        EPIC,
        /**
         * Derived from the patient's prior local {@code pain_management_manual_visits} and/or
         * {@code pain_management_manual_procedures} entries.
         */
        RECENT,
        /** Derived from static configured defaults ({@code spine.outpatient.pain.suggested-clinics}). */
        SUGGESTED
    }
}
