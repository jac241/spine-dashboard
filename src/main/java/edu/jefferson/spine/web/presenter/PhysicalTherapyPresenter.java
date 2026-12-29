package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyCompletedPage;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyLocationSuggestion;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReferral;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySession;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionSource;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessions;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyStatus;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySummary;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Web-layer presenter translating pure domain Physical Therapy models ({@link PhysicalTherapySummary},
 * {@link PhysicalTherapySessions}, {@link PhysicalTherapyCompletedPage}, {@link PhysicalTherapySession}, {@link PhysicalTherapyReliefRating}) into
 * immutable JTE-ready view models.
 *
 * <p><strong>Data Provenance:</strong> Formats domain data assembled by
 * {@code PhysicalTherapyService} (live Epic FHIR R4 or loopback demo HAPI FHIR R4 reads merged with
 * local PostgreSQL {@code physical_therapy_manual_sessions} and {@code physical_therapy_epic_session_ratings}) using
 * {@link ClinicalDisplayFormatter} and {@link PhysicalTherapyProperties}. Stores no state and
 * performs zero network or database calls.
 */
@Component
public class PhysicalTherapyPresenter {

    private static final List<PhysicalTherapyModality> ALL_MODALITIES = List.of(PhysicalTherapyModality.values());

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
     * Formats a pure domain {@link PhysicalTherapySummary} for the {@code #pt-summary} HTMX card.
     *
     * @param summary pure domain PT summary
     * @return immutable {@link PhysicalTherapySummaryView}
     */
    public PhysicalTherapySummaryView presentSummary(PhysicalTherapySummary summary) {
        String badgeLabel = badgeLabelFor(summary.status());
        String nextVisitFormatted =
                summary.nextVisitAt() != null ? formatter.formatVisitDateTime(summary.nextVisitAt()) : null;
        String latestCompletedFormatted =
                summary.latestCompletedAt() != null ? formatter.formatDate(summary.latestCompletedAt()) : null;
        PhysicalTherapyReliefSummaryView latestRelief = presentReliefSummary(summary.latestReliefRating());
        PhysicalTherapyReferralView referralView = summary.activeReferral() != null && summary.upcomingCount() == 0
                ? presentReferral(summary.activeReferral())
                : null;
        return new PhysicalTherapySummaryView(
                summary.status(),
                badgeLabel,
                nextVisitFormatted,
                summary.primaryClinicName(),
                summary.upcomingCount(),
                summary.completedCount(),
                latestCompletedFormatted,
                latestRelief,
                referralView,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    /**
     * Formats a pure domain {@link PhysicalTherapySessions} aggregate for the hydrated
     * {@code /patient/physical-therapy/sessions} HTMX fragment.
     *
     * <p><strong>Preconditions:</strong> {@code patientDisplayName} must come from the
     * server-side authenticated {@code SpineUserPrincipal}.
     *
     * @param sessions pure domain PT sessions aggregate
     * @param patientDisplayName authenticated patient display name
     * @return immutable {@link PhysicalTherapySessionsView}
     */
    public PhysicalTherapySessionsView presentSessions(PhysicalTherapySessions sessions, String patientDisplayName) {
        List<PhysicalTherapySessionCardView> upcomingCards =
                sessions.upcomingVisits().stream().map(this::presentSessionCard).toList();
        PhysicalTherapyCompletedPageView firstPage = presentCompletedPage(sessions.firstCompletedPage());
        PhysicalTherapyReferralView referralView = sessions.activeReferral() != null && upcomingCards.isEmpty()
                ? presentReferral(sessions.activeReferral())
                : null;
        PhysicalTherapyReliefSummaryView latestRelief = presentReliefSummary(sessions.latestReliefRating());
        List<PhysicalTherapyLocationSuggestionView> suggestionViews = sessions.locationSuggestions().stream()
                .map(PhysicalTherapyPresenter::presentLocationSuggestion)
                .toList();
        return new PhysicalTherapySessionsView(
                patientDisplayName,
                sessions.status(),
                upcomingCards,
                firstPage,
                referralView,
                latestRelief,
                suggestionViews,
                sessions.minVisitDate().toString(),
                sessions.maxVisitDate().toString(),
                ALL_MODALITIES,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    /**
     * Formats a stateless merged completed-sessions page slice for initial load and pagination
     * swaps.
     *
     * @param page pure domain completed-sessions page
     * @return immutable {@link PhysicalTherapyCompletedPageView}
     */
    public PhysicalTherapyCompletedPageView presentCompletedPage(PhysicalTherapyCompletedPage page) {
        List<PhysicalTherapySessionCardView> cards =
                page.sessions().stream().map(this::presentSessionCard).toList();
        return new PhysicalTherapyCompletedPageView(
                cards,
                page.currentPage(),
                page.remainingCount(),
                page.totalCompletedCount(),
                page.hasMore(),
                page.nextPage());
    }

    /**
     * Formats a single upcoming or completed (Epic or manual) PT session into an immutable card
     * view model.
     *
     * @param session pure domain PT session
     * @return immutable {@link PhysicalTherapySessionCardView}
     */
    public PhysicalTherapySessionCardView presentSessionCard(PhysicalTherapySession session) {
        String displayAddress = formatter.resolveDisplayAddress(
                session.streetAddress(), session.formattedAddress(), session.telehealth());
        String mapsUrl = formatter.buildMapsUrl(displayAddress);
        String phoneHref = formatter.sanitizePhoneHref(session.clinicPhone());
        boolean showPreCheckIn = !session.completed() && "booked".equalsIgnoreCase(session.status());
        String preCheckInUrl = formatter.resolvePreCheckInUrl(showPreCheckIn);
        String formattedDate = session.completed()
                ? formatter.formatDate(session.visitDate())
                : formatter.formatVisitDateTime(session.start());

        PhysicalTherapyReliefSummaryView reliefView = presentReliefSummary(session.reliefRating());
        String domId;
        String ratingActionUrl = null;
        String editUrl = null;
        String deleteUrl = null;

        if (session.source() == PhysicalTherapySessionSource.MANUAL && session.manualSessionId() != null) {
            String idStr = session.manualSessionId().toString();
            domId = "pt-card-manual-" + idStr;
            if (session.completed()) {
                ratingActionUrl = "/patient/physical-therapy/sessions/" + idStr + "/rating";
                editUrl = "/patient/physical-therapy/sessions/" + idStr + "/edit";
                deleteUrl = "/patient/physical-therapy/sessions/" + idStr;
            }
        } else {
            String apptId = session.fhirAppointmentId() != null ? session.fhirAppointmentId() : "unknown";
            domId = "pt-card-epic-" + apptId;
            if (session.completed()) {
                ratingActionUrl = "/patient/physical-therapy/epic-sessions/" + apptId + "/rating";
            }
        }

        return new PhysicalTherapySessionCardView(
                session.source(),
                domId,
                session.manualSessionId(),
                session.fhirAppointmentId(),
                session.status(),
                session.visitNumber(),
                session.completed(),
                session.visitDate(),
                formattedDate,
                session.modality(),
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
                preCheckInUrl,
                reliefView != null ? reliefView.outcome() : null,
                reliefView != null ? reliefView.percent() : null,
                reliefView != null ? reliefView.detailText() : null,
                ratingActionUrl,
                editUrl,
                deleteUrl);
    }

    /**
     * Formats a patient-reported {@link PhysicalTherapyReliefRating} into display-ready headline/detail text, or
     * returns {@code null} when unrated.
     *
     * @param rating relief rating, or {@code null}
     * @return immutable {@link PhysicalTherapyReliefSummaryView}, or {@code null}
     */
    public @Nullable PhysicalTherapyReliefSummaryView presentReliefSummary(
            @Nullable PhysicalTherapyReliefRating rating) {
        if (rating == null) {
            return null;
        }
        return switch (rating.outcome()) {
            case IMPROVED ->
                new PhysicalTherapyReliefSummaryView(
                        rating.outcome(),
                        rating.percent(),
                        "+" + rating.percent() + "%",
                        rating.percent() + "% better",
                        "positive");
            case NO_CHANGE -> new PhysicalTherapyReliefSummaryView(rating.outcome(), 0, "0%", "0% change", "neutral");
            case WORSE -> new PhysicalTherapyReliefSummaryView(rating.outcome(), 0, "Worse", "Worse", "negative");
        };
    }

    private static PhysicalTherapyLocationSuggestionView presentLocationSuggestion(
            PhysicalTherapyLocationSuggestion suggestion) {
        return new PhysicalTherapyLocationSuggestionView(
                suggestion.clinicName(),
                suggestion.streetAddress(),
                suggestion.lastTherapistName(),
                suggestion.source() == PhysicalTherapySessionSource.EPIC);
    }

    private PhysicalTherapyReferralView presentReferral(PhysicalTherapyReferral referral) {
        String authoredFormatted = referral.authoredOn() != null ? formatter.formatDate(referral.authoredOn()) : null;
        return new PhysicalTherapyReferralView(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                authoredFormatted,
                ptProperties.schedulingPhone(),
                ptProperties.schedulingPhoneHref());
    }

    private static String badgeLabelFor(PhysicalTherapyStatus status) {
        return switch (status) {
            case UPCOMING_AND_COMPLETED, UPCOMING_ONLY -> "Scheduled";
            case REFERRAL_ACTIVE -> "Ready to Schedule";
            case COMPLETED_ONLY, NO_RECORDS -> "Not Scheduled";
        };
    }
}
