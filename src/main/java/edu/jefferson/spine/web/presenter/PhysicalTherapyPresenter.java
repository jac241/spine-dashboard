package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.pt.PtCompletedPage;
import edu.jefferson.spine.pt.PtReferral;
import edu.jefferson.spine.pt.PtSession;
import edu.jefferson.spine.pt.PtSessions;
import edu.jefferson.spine.pt.PtStatus;
import edu.jefferson.spine.pt.PtSummary;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Web-layer presenter translating pure domain Physical Therapy models ({@link PtSummary},
 * {@link PtSessions}, {@link PtCompletedPage}) into immutable JTE-ready view models.
 *
 * <p><strong>Data Provenance:</strong> Formats domain data assembled by
 * {@code PhysicalTherapyService} (live Epic FHIR R4 or loopback demo HAPI FHIR R4) using
 * {@link ClinicalDisplayFormatter} and {@link PhysicalTherapyProperties} scheduling phone
 * fallbacks. Stores no state, performs no network or database calls, and emits zero fabricated
 * clinical percentages.
 */
@Component
public class PhysicalTherapyPresenter {

    private final ClinicalDisplayFormatter formatter;
    private final PhysicalTherapyProperties ptProperties;

    /**
     * Creates the Physical Therapy presenter.
     *
     * @param formatter shared clinic-timezone date, address, Maps, phone, and PreCheck-In formatter
     * @param ptProperties PT config providing fallback scheduling phone values
     */
    public PhysicalTherapyPresenter(ClinicalDisplayFormatter formatter, PhysicalTherapyProperties ptProperties) {
        this.formatter = formatter;
        this.ptProperties = ptProperties;
    }

    /**
     * Formats a pure domain {@link PtSummary} for the {@code #pt-summary} HTMX card.
     *
     * @param summary pure domain PT summary
     * @return immutable {@link PtSummaryView}
     */
    public PtSummaryView presentSummary(PtSummary summary) {
        String badgeLabel = badgeLabelFor(summary.status());
        String nextVisitFormatted =
                summary.nextVisitAt() != null ? formatter.formatVisitDateTime(summary.nextVisitAt()) : null;
        String latestCompletedFormatted =
                summary.latestCompletedAt() != null ? formatter.formatDate(summary.latestCompletedAt()) : null;
        PtReferralView referralView = summary.activeReferral() != null && summary.upcomingCount() == 0
                ? presentReferral(summary.activeReferral())
                : null;
        return new PtSummaryView(
                summary.status(),
                badgeLabel,
                nextVisitFormatted,
                summary.primaryClinicName(),
                summary.upcomingCount(),
                summary.completedCount(),
                latestCompletedFormatted,
                referralView,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    /**
     * Formats a pure domain {@link PtSessions} aggregate for the hydrated
     * {@code /patient/physical-therapy/sessions} HTMX fragment.
     *
     * <p><strong>Preconditions:</strong> {@code patientDisplayName} must come from the
     * server-side authenticated {@code SpineUserPrincipal}.
     *
     * @param sessions pure domain PT sessions aggregate
     * @param patientDisplayName authenticated patient display name
     * @return immutable {@link PtSessionsView}
     */
    public PtSessionsView presentSessions(PtSessions sessions, String patientDisplayName) {
        List<PtSessionCardView> upcomingCards =
                sessions.upcomingVisits().stream().map(this::presentSessionCard).toList();
        PtCompletedPageView firstPage = presentCompletedPage(sessions.firstCompletedPage());
        PtReferralView referralView = sessions.activeReferral() != null && upcomingCards.isEmpty()
                ? presentReferral(sessions.activeReferral())
                : null;
        return new PtSessionsView(
                patientDisplayName,
                sessions.status(),
                upcomingCards,
                firstPage,
                referralView,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    /**
     * Formats a stateless completed-sessions page slice for initial load and pagination swaps.
     *
     * @param page pure domain completed-sessions page
     * @return immutable {@link PtCompletedPageView}
     */
    public PtCompletedPageView presentCompletedPage(PtCompletedPage page) {
        List<PtSessionCardView> cards =
                page.sessions().stream().map(this::presentSessionCard).toList();
        return new PtCompletedPageView(
                cards,
                page.currentPage(),
                page.remainingCount(),
                page.totalCompletedCount(),
                page.hasMore(),
                page.nextPage());
    }

    private PtSessionCardView presentSessionCard(PtSession session) {
        String displayAddress = formatter.resolveDisplayAddress(
                session.streetAddress(), session.formattedAddress(), session.telehealth());
        String mapsUrl = formatter.buildMapsUrl(displayAddress);
        String phoneHref = formatter.sanitizePhoneHref(session.clinicPhone());
        boolean showPreCheckIn = !session.completed() && "booked".equalsIgnoreCase(session.status());
        String preCheckInUrl = formatter.resolvePreCheckInUrl(showPreCheckIn);
        String formattedDate = session.completed()
                ? formatter.formatDate(session.start())
                : formatter.formatVisitDateTime(session.start());

        return new PtSessionCardView(
                session.fhirAppointmentId(),
                session.status(),
                session.visitNumber(),
                session.completed(),
                formattedDate,
                session.clinicianName(),
                session.clinicianRoleOrSpecialty(),
                session.clinicName(),
                displayAddress,
                session.clinicPhone(),
                phoneHref,
                session.visitSummary(),
                session.telehealth(),
                mapsUrl,
                showPreCheckIn,
                preCheckInUrl);
    }

    private PtReferralView presentReferral(PtReferral referral) {
        String authoredFormatted = referral.authoredOn() != null ? formatter.formatDate(referral.authoredOn()) : null;
        return new PtReferralView(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                authoredFormatted,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    private static String badgeLabelFor(PtStatus status) {
        return switch (status) {
            case UPCOMING_AND_COMPLETED, UPCOMING_ONLY -> "Scheduled";
            case REFERRAL_ACTIVE -> "Ready to Schedule";
            case NO_RECORDS -> "Not Scheduled";
        };
    }
}
