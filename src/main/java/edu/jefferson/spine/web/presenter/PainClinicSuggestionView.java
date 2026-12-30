package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.painmanagement.PainClinicSuggestion;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single embedded clinic autocomplete suggestion in the outside Pain
 * Management visit form.
 *
 * <p><strong>Data Provenance:</strong> Translated per request by {@link PainManagementPresenter}
 * from pure domain {@link PainClinicSuggestion} records (deduplicated across Epic Pain
 * visits/referrals, local PostgreSQL {@code pain_management_manual_visits}, and static
 * {@code spine.outpatient.pain.suggested-clinics}). Carries zero external NPI metadata or
 * fabricated distances.
 *
 * @param clinicName clinic or department display name
 * @param streetAddress physical street/mailing address for physical Epic locations, or {@code null}
 * @param lastSpecialistName most recent non-blank specialist name (never the Epic fallback team
 *     label), or {@code null} when unavailable
 * @param source winning provenance tier ({@code EPIC}, {@code RECENT}, or {@code SUGGESTED})
 */
public record PainClinicSuggestionView(
        String clinicName,
        @Nullable String streetAddress,
        @Nullable String lastSpecialistName,
        PainClinicSuggestion.Source source) {

    public boolean epicSource() {
        return source == PainClinicSuggestion.Source.EPIC;
    }

    public boolean recentSource() {
        return source == PainClinicSuggestion.Source.RECENT;
    }

    public boolean suggestedSource() {
        return source == PainClinicSuggestion.Source.SUGGESTED;
    }
}
