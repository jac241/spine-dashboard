package edu.jefferson.spine.painmanagement;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain overview of a patient's upcoming Pain Management visits (merged Epic and outside
 * logs), past outside visits, conditional active referral, and clinic autocomplete suggestions.
 *
 * <p><strong>Data Provenance:</strong> Assembled transiently by {@link PainVisitService} by
 * combining live Epic FHIR R4 (or loopback demo HAPI FHIR R4) reads via
 * {@code FhirAppointmentLoader} ({@code GET /Appointment}, {@code GET /Practitioner/{id}},
 * {@code GET /PractitionerRole}, {@code GET /Location/{id}}, and conditional
 * {@code GET /ServiceRequest}) with local PostgreSQL rows from
 * {@code pain_management_manual_visits} and static defaults from
 * {@code spine.outpatient.pain.suggested-clinics}.
 *
 * @param status derived {@link PainVisitStatus} (transitions to
 *     {@link PainVisitStatus#VISIT_SCHEDULED} for either Epic or outside upcoming visits)
 * @param upcomingVisits immutable list of upcoming Epic and date-derived manual Pain Management
 *     visits ordered chronologically ascending (timeless manual visits sort first on their date)
 * @param pastManualVisits immutable list of date-derived past outside Pain Management visits
 *     ordered newest-first ({@code visit_date DESC, visit_time DESC NULLS LAST, created_at DESC})
 * @param activeReferral newest matching active referral when {@code upcomingVisits} is empty, or
 *     {@code null} otherwise
 * @param clinicSuggestions deduplicated embedded clinic autocomplete suggestions ordered
 *     {@code Epic} &gt; {@code Recent} &gt; {@code Suggested}
 * @param minVisitDate inclusive lower bound for manual outside visit logging ({@code today - 730d})
 * @param maxVisitDate inclusive upper bound for manual outside visit logging ({@code today + 365d})
 * @param defaultVisitDate default clinic-local date pre-filled in the create form ({@code today})
 */
public record PainVisitsOverview(
        PainVisitStatus status,
        List<PainVisit> upcomingVisits,
        List<PainVisit> pastManualVisits,
        @Nullable PainReferral activeReferral,
        List<PainClinicSuggestion> clinicSuggestions,
        LocalDate minVisitDate,
        LocalDate maxVisitDate,
        LocalDate defaultVisitDate) {

    public PainVisitsOverview {
        upcomingVisits = List.copyOf(upcomingVisits);
        pastManualVisits = List.copyOf(pastManualVisits);
        clinicSuggestions = List.copyOf(clinicSuggestions);
    }
}
