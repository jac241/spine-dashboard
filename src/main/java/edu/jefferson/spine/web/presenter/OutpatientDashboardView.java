package edu.jefferson.spine.web.presenter;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Top-level immutable view model rendered inside {@code patient/spineVisits/fragment.jte} and
 * {@code patient/spineVisits/index.jte}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link OutpatientDashboardPresenter}
 * combining {@code patientDisplayName} from the server-side {@code SpineUserPrincipal} (cached from
 * FHIR {@code Patient}) with the {@code OutpatientSchedule} domain result returned by
 * {@code OutpatientCareService} (live Epic FHIR R4 or loopback demo HAPI FHIR R4).
 *
 * @param patientDisplayName authenticated patient's display name
 * @param statusBanner pure scheduling status banner
 * @param spineVisits chronological upcoming matched Spine Visits (empty if none)
 * @param activeReferral most recently authored active spine referral when {@code spineVisits} is
 *     empty, or {@code null}
 * @param schedulingPhone configured fallback plain-text scheduling phone label
 * @param schedulingPhoneHref configured fallback {@code tel:} digits
 */
public record OutpatientDashboardView(
        String patientDisplayName,
        StatusBannerView statusBanner,
        List<SpineVisitCardView> spineVisits,
        @Nullable UnscheduledReferralView activeReferral,
        String schedulingPhone,
        String schedulingPhoneHref) {

    /**
     * Defensive copy constructor ensuring {@code spineVisits} is immutable.
     */
    public OutpatientDashboardView {
        spineVisits = List.copyOf(spineVisits);
    }
}
