package edu.jefferson.spine.web.presenter;

import java.util.List;

/**
 * Immutable stateless slice of completed ({@code fulfilled}) Physical Therapy session cards.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PhysicalTherapyCompletedPage} records returned by {@code PhysicalTherapyService} (live Epic
 * FHIR R4 or loopback demo HAPI FHIR R4).
 *
 * @param sessions completed PT session cards for this page, sorted newest-first and numbered
 *     reverse-chronologically ({@code Visit #N} down to {@code Visit #1})
 * @param currentPage normalized 1-indexed page number returned
 * @param remainingCount number of older completed sessions remaining beyond this page
 * @param totalCompletedCount total completed PT sessions matched within the lookback window
 * @param hasMore {@code true} when at least one additional page remains
 * @param nextPage next 1-indexed page number to request when {@code hasMore} is {@code true}
 */
public record PhysicalTherapyCompletedPageView(
        List<PhysicalTherapySessionCardView> sessions,
        int currentPage,
        int remainingCount,
        int totalCompletedCount,
        boolean hasMore,
        int nextPage) {

    /**
     * Compact constructor enforcing an immutable session list.
     */
    public PhysicalTherapyCompletedPageView {
        sessions = List.copyOf(sessions);
    }
}
