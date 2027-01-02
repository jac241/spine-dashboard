package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model representing one embedded {@code Previous PT Locations} autocomplete option
 * rendered inside the PT sessions fragment.
 *
 * <p><strong>Data Provenance:</strong> Formatted by {@link PhysicalTherapyPresenter} from pure
 * domain {@code PhysicalTherapyLocationSuggestion} records derived from live Epic FHIR R4 PT visits and local
 * PostgreSQL {@code physical_therapy_manual_sessions} rows within the lookback window.
 *
 * @param clinicName clinic display label filled into {@code PT Clinic / Location}
 * @param streetAddress street address subtitle for physical Epic clinics, or {@code null} for
 *     telehealth or manual-only clinics
 * @param lastTherapistName most recent therapist/provider name for auto-fill, or {@code null}
 * @param epicSource {@code true} when backed by Epic ({@code Epic} badge); {@code false} for
 *     manual-only clinics ({@code Recent} badge + {@code Entered by you} subtitle)
 */
public record PhysicalTherapyLocationSuggestionView(
        String clinicName,
        @Nullable String streetAddress,
        @Nullable String lastTherapistName,
        boolean epicSource) {}
