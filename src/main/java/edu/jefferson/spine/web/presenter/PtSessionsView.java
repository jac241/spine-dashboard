package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.pt.PtStatus;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model powering the hydrated {@code /patient/physical-therapy/sessions} HTMX
 * fragment.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter}
 * combining {@code patientDisplayName} from the server-side {@code SpineUserPrincipal} with pure
 * domain {@code PtSessions} records returned by {@code PhysicalTherapyService} (live Epic FHIR R4
 * or loopback demo HAPI FHIR R4). Stores no local data and includes zero fabricated clinical
 * percentages.
 *
 * @param patientDisplayName authenticated patient display name from {@code SpineUserPrincipal}
 * @param status derived {@link PtStatus} across all four supported PT states
 * @param upcomingVisits upcoming matched PT visits sorted chronologically ascending
 * @param firstCompletedPage first stateless page of completed PT sessions sorted newest-first
 * @param activeReferral newest active matching PT referral when zero upcoming PT visits exist
 * @param schedulingPhone plain-text scheduling phone number fallback
 * @param schedulingPhoneHref dialable digits for the {@code tel:} link
 */
public record PtSessionsView(
        String patientDisplayName,
        PtStatus status,
        List<PtSessionCardView> upcomingVisits,
        PtCompletedPageView firstCompletedPage,
        @Nullable PtReferralView activeReferral,
        String schedulingPhone,
        String schedulingPhoneHref) {

    /**
     * Compact constructor enforcing an immutable upcoming visits list.
     */
    public PtSessionsView {
        upcomingVisits = List.copyOf(upcomingVisits);
    }
}
