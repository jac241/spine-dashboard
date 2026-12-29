package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyAuditActor;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyRatingUpdateResult;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionNotFoundException;
import edu.jefferson.spine.web.presenter.PhysicalTherapyPresenter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style singular nested resource controller for per-session Physical Therapy symptom relief
 * ratings: {@code PUT /patient/physical-therapy/sessions/{sessionId}/rating}
 * ({@code sessions/rating#update}) and
 * {@code PUT /patient/physical-therapy/epic-sessions/{fhirAppointmentId}/rating}
 * ({@code epic_sessions/rating#update}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver}. Persists
 * ratings locally in PostgreSQL tables {@code physical_therapy_manual_sessions} or
 * {@code physical_therapy_epic_session_ratings} via {@link PhysicalTherapyService} (with live FHIR R4 ownership
 * verification on Epic appointment IDs) and returns the single updated card plus an
 * {@code hx-swap-oob} overview relief fragment.
 */
@Controller
@RequestMapping("/patient/physical-therapy")
public class PatientPhysicalTherapySessionRatingsController {

    private final PhysicalTherapyService physicalTherapyService;
    private final PhysicalTherapyPresenter physicalTherapyPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    /**
     * Creates the PT session ratings controller.
     *
     * @param physicalTherapyService Physical Therapy domain orchestration service
     * @param physicalTherapyPresenter presenter formatting session cards and relief summaries
     * @param contextResolver shared server-side patient FHIR context resolver
     */
    public PatientPhysicalTherapySessionRatingsController(
            PhysicalTherapyService physicalTherapyService,
            PhysicalTherapyPresenter physicalTherapyPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.physicalTherapyService = physicalTherapyService;
        this.physicalTherapyPresenter = physicalTherapyPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Updates the symptom relief rating on an owned manual PT session ({@code sessions/rating#update})
     * and returns the refreshed card plus an {@code hx-swap-oob} {@code #pt-overview-relief} update.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token. Ownership is verified before validating input.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param sessionId UUID of the manual PT session
     * @param form submitted rating fields
     * @param bindingResult Spring MVC binding result receiving inline errors
     * @param request current HTTP request
     * @param response current HTTP response
     * @param model view model
     * @return {@code patient/physicalTherapy/cardWithReliefOob} on success,
     *     {@code patient/physicalTherapy/ratingError} on HTTP {@code 422}, or
     *     {@code patient/physicalTherapy/fragment} retry banner on upstream FHIR failure
     * @throws PhysicalTherapySessionNotFoundException mapped to HTTP {@code 404} when absent or owned by another
     *     patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PutMapping("/sessions/{sessionId}/rating")
    public String updateManualRating(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("sessionId") UUID sessionId,
            @ModelAttribute("ratingForm") PhysicalTherapyReliefRatingForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        // Verify ownership first so unowned IDs return 404 instead of 422.
        physicalTherapyService.loadManualSessionForEdit(resolved.patientUuid(), sessionId);

        PhysicalTherapyReliefRating rating = form.validateAndConvert(bindingResult);
        if (rating == null) {
            return renderRatingError("pt-card-manual-" + sessionId, bindingResult, response, model);
        }

        try {
            PhysicalTherapyRatingUpdateResult result = physicalTherapyService.rateManualSession(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    sessionId,
                    rating,
                    actorFrom(principal, request));
            populateCardWithReliefOob(result, model);
            model.addAttribute("toastMessageKey", "patient.pt.toast.relief_saved");
            return "patient/physicalTherapy/cardWithReliefOob";
        } catch (FhirDataUnavailableException ex) {
            return renderFullFragmentError(response, model);
        }
    }

    /**
     * Verifies via live FHIR R4 that {@code fhirAppointmentId} belongs to the authenticated
     * patient's matched {@code fulfilled} PT appointments within the lookback window, upserts the
     * relief-only rating in {@code physical_therapy_epic_session_ratings} ({@code epic_sessions/rating#update}),
     * and returns the refreshed card plus an {@code hx-swap-oob} {@code #pt-overview-relief} update.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param fhirAppointmentId candidate Epic FHIR {@code Appointment.id}
     * @param form submitted rating fields
     * @param bindingResult Spring MVC binding result receiving inline errors
     * @param request current HTTP request
     * @param response current HTTP response
     * @param model view model
     * @return {@code patient/physicalTherapy/cardWithReliefOob} on success,
     *     {@code patient/physicalTherapy/ratingError} on HTTP {@code 422}, or
     *     {@code patient/physicalTherapy/fragment} retry banner on upstream FHIR failure
     * @throws PhysicalTherapySessionNotFoundException mapped to HTTP {@code 404} when invalid, unowned,
     *     non-{@code fulfilled}, or excluded from PT
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PutMapping("/epic-sessions/{fhirAppointmentId}/rating")
    public String updateEpicRating(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("fhirAppointmentId") String fhirAppointmentId,
            @ModelAttribute("ratingForm") PhysicalTherapyReliefRatingForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        if (!PhysicalTherapyService.isValidFhirAppointmentId(fhirAppointmentId)) {
            throw new PhysicalTherapySessionNotFoundException("Invalid FHIR appointment identifier");
        }
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);

        PhysicalTherapyReliefRating rating = form.validateAndConvert(bindingResult);
        if (rating == null) {
            return renderRatingError("pt-card-epic-" + fhirAppointmentId, bindingResult, response, model);
        }

        try {
            PhysicalTherapyRatingUpdateResult result = physicalTherapyService.rateEpicSession(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    fhirAppointmentId,
                    rating,
                    actorFrom(principal, request));
            populateCardWithReliefOob(result, model);
            model.addAttribute("toastMessageKey", "patient.pt.toast.relief_saved");
            return "patient/physicalTherapy/cardWithReliefOob";
        } catch (FhirDataUnavailableException ex) {
            return renderFullFragmentError(response, model);
        }
    }

    /**
     * Maps missing, invalid, or unowned PT session/appointment targets cleanly to HTTP {@code 404}.
     *
     * @param ex not-found exception
     * @return empty HTTP {@code 404} response
     */
    @ExceptionHandler(PhysicalTherapySessionNotFoundException.class)
    public ResponseEntity<Void> handleNotFound(PhysicalTherapySessionNotFoundException ex) {
        return ResponseEntity.notFound().build();
    }

    private void populateCardWithReliefOob(PhysicalTherapyRatingUpdateResult result, Model model) {
        model.addAttribute("session", physicalTherapyPresenter.presentSessionCard(result.updatedSession()));
        model.addAttribute("latestRelief", physicalTherapyPresenter.presentReliefSummary(result.latestReliefRating()));
    }

    private static String renderRatingError(
            String domId, BindingResult bindingResult, HttpServletResponse response, Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#" + domId + "-rating-error");
        response.setHeader("HX-Reswap", "innerHTML");
        model.addAttribute("validation", new ValidationHelper(bindingResult));
        return "patient/physicalTherapy/ratingError";
    }

    private static String renderFullFragmentError(HttpServletResponse response, Model model) {
        response.setHeader("HX-Retarget", "#pt-sessions");
        response.setHeader("HX-Reswap", "innerHTML");
        model.addAttribute("loadError", true);
        return "patient/physicalTherapy/fragment";
    }

    private static PhysicalTherapyAuditActor actorFrom(SpineUserPrincipal principal, HttpServletRequest request) {
        return new PhysicalTherapyAuditActor(
                principal.actorIssuer(),
                principal.actorSubject(),
                principal.actorFhirUser(),
                principal.role(),
                request.getRemoteAddr());
    }
}
