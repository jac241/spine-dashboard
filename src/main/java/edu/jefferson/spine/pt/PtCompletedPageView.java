package edu.jefferson.spine.pt;

import java.util.List;

/**
 * Immutable stateless slice of completed ({@code fulfilled}) Physical Therapy sessions returned on
 * initial load and on {@code GET /patient/physical-therapy/sessions?completed=true&page={n}}.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, and slice-scoped {@code Location} reads.
 *
 * @param sessions completed PT session cards for this page, sorted newest-first and numbered
 *     reverse-chronologically ({@code Visit #N} down to {@code Visit #1})
 * @param currentPage normalized 1-indexed page number returned
 * @param remainingCount number of older completed sessions remaining beyond this page
 * @param totalCompletedCount total completed PT sessions matched within the lookback window
 * @param hasMore {@code true} when at least one additional page remains
 * @param nextPage next 1-indexed page number to request when {@code hasMore} is {@code true}
 */
public record PtCompletedPageView(
        List<PtSessionCardView> sessions,
        int currentPage,
        int remainingCount,
        int totalCompletedCount,
        boolean hasMore,
        int nextPage) {

    /**
     * Compact constructor enforcing an immutable session list.
     */
    public PtCompletedPageView {
        sessions = List.copyOf(sessions);
    }
}
