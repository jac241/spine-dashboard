package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.pt.PhysicalTherapyDataUnavailableException;
import edu.jefferson.spine.pt.PhysicalTherapyService;
import edu.jefferson.spine.pt.PtCompletedPage;
import edu.jefferson.spine.pt.PtSessions;
import edu.jefferson.spine.web.presenter.PhysicalTherapyPresenter;
import edu.jefferson.spine.web.presenter.PtCompletedPageView;
import edu.jefferson.spine.web.presenter.PtSessionsView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Rails-style collection controller for the patient's Physical Therapy sessions resource
 * ({@code GET /patient/physical-therapy/sessions}, {@code #index}) with instant-shell content
 * negotiation and stateless completed-session pagination.
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters) and reads live Epic FHIR R4 (or the seeded loopback
 * HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) via
 * {@link PhysicalTherapyService}. Direct non-HTMX requests execute zero outbound FHIR calls.
 */
@Controller
@RequestMapping("/patient/physical-therapy/sessions")
public class PatientPhysicalTherapySessionsController {

    private final PhysicalTherapyService physicalTherapyService;
    private final PhysicalTherapyPresenter physicalTherapyPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    /**
     * Creates the PT sessions controller.
     *
     * @param physicalTherapyService Physical Therapy domain orchestration service
     * @param physicalTherapyPresenter presenter formatting PT domain models into JTE view models
     * @param contextResolver shared server-side patient FHIR context resolver
     */
    public PatientPhysicalTherapySessionsController(
            PhysicalTherapyService physicalTherapyService,
            PhysicalTherapyPresenter physicalTherapyPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.physicalTherapyService = physicalTherapyService;
        this.physicalTherapyPresenter = physicalTherapyPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Serves the instant contextual mobile shell on direct browser navigation, the full PT HTMX
     * fragment on {@code HX-Request: true}, or the next stateless completed-session slice on
     * {@code HX-Request: true} with {@code completed=true&page={n}}.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Epic-authenticated sessions must hold a valid, unexpired server-side OAuth2 access token when
     * {@code htmxRequest} is {@code true}. Non-positive {@code page} values normalize to {@code 1}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param completed {@code true} to return only a completed-sessions pagination slice
     * @param page 1-indexed completed-sessions page number (defaults to {@code 1})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/physicalTherapy/shell} (non-HTMX),
     *     {@code patient/physicalTherapy/completedPage} (HTMX pagination), or
     *     {@code patient/physicalTherapy/fragment} (HTMX full content)
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @GetMapping
    public String index(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @RequestParam(name = "completed", defaultValue = "false") boolean completed,
            @RequestParam(name = "page", defaultValue = "1") int page,
            HttpServletRequest request,
            Model model) {
        model.addAttribute("displayName", principal.displayName());
        if (!htmxRequest) {
            return "patient/physicalTherapy/shell";
        }

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        if (completed) {
            int normalizedPage = Math.max(1, page);
            model.addAttribute("requestedPage", normalizedPage);
            try {
                PtCompletedPage completedPage = physicalTherapyService.loadCompletedPage(
                        resolved.fhirPatientId(), resolved.callContext(), normalizedPage);
                PtCompletedPageView view = physicalTherapyPresenter.presentCompletedPage(completedPage);
                model.addAttribute("completedPage", view);
                model.addAttribute("loadError", false);
            } catch (PhysicalTherapyDataUnavailableException ex) {
                model.addAttribute("loadError", true);
            }
            return "patient/physicalTherapy/completedPage";
        }

        try {
            PtSessions sessions = physicalTherapyService.loadSessions(resolved.fhirPatientId(), resolved.callContext());
            PtSessionsView view = physicalTherapyPresenter.presentSessions(sessions, principal.displayName());
            model.addAttribute("sessions", view);
            model.addAttribute("loadError", false);
        } catch (PhysicalTherapyDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/physicalTherapy/fragment";
    }
}
