package edu.jefferson.spine.web;

import edu.jefferson.spine.config.UiProperties;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.outpatient.OutpatientDataUnavailableException;
import edu.jefferson.spine.outpatient.OutpatientSchedule;
import edu.jefferson.spine.web.presenter.OutpatientDashboardPresenter;
import edu.jefferson.spine.web.presenter.OutpatientDashboardView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * RESTful collection controller for the authenticated patient's upcoming Spine Visits resource
 * ({@code GET /patient/spine-visits}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@link FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters) and reads live Epic FHIR R4 (or the seeded loopback
 * HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) via
 * {@link OutpatientCareService}. Returns the HTMX fragment (with an out-of-band
 * {@code #patient-status-banner} swap) when {@code HX-Request: true} is present, or a full
 * progressively enhanced page inside {@code layout/patient.jte} for direct browser and
 * {@code <noscript>} navigation.
 */
@Controller
@RequestMapping("/patient/spine-visits")
public class PatientSpineVisitsController {

    private final OutpatientCareService outpatientCareService;
    private final OutpatientDashboardPresenter outpatientDashboardPresenter;
    private final UiProperties uiProperties;
    private final PatientFhirCallContextResolver contextResolver;

    /**
     * Creates the patient Spine Visits controller.
     *
     * @param outpatientCareService outpatient domain orchestration service
     * @param outpatientDashboardPresenter presenter formatting domain schedules into JTE view models
     * @param uiProperties UI feature flags (e.g., demo care-phase switcher visibility)
     * @param contextResolver shared server-side patient FHIR context resolver
     */
    public PatientSpineVisitsController(
            OutpatientCareService outpatientCareService,
            OutpatientDashboardPresenter outpatientDashboardPresenter,
            UiProperties uiProperties,
            PatientFhirCallContextResolver contextResolver) {
        this.outpatientCareService = outpatientCareService;
        this.outpatientDashboardPresenter = outpatientDashboardPresenter;
        this.uiProperties = uiProperties;
        this.contextResolver = contextResolver;
    }

    /**
     * Loads and renders the authenticated patient's Spine Visits collection and derived scheduling
     * status banner.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * For Epic-authenticated sessions, a valid, unexpired server-side {@link OAuth2AuthorizedClient}
     * access token must exist in {@link OAuth2AuthorizedClientRepository}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/spineVisits/fragment} for HTMX requests, or
     *     {@code patient/spineVisits/index} for full-page requests
     * @throws FhirUnauthorizedException when an Epic session has a missing or expired access token,
     *     or when any upstream Epic FHIR call returns HTTP {@code 401}
     */
    @GetMapping
    public String index(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            HttpServletRequest request,
            Model model) {
        model.addAttribute("displayName", principal.displayName());
        model.addAttribute("demoPhaseSwitcherEnabled", uiProperties.demoPhaseSwitcherEnabled());

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            OutpatientSchedule schedule =
                    outpatientCareService.loadSchedule(resolved.fhirPatientId(), resolved.callContext());
            OutpatientDashboardView dashboard = outpatientDashboardPresenter.present(schedule, principal.displayName());
            model.addAttribute("dashboard", dashboard);
            model.addAttribute("loadError", false);
        } catch (OutpatientDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }

        return htmxRequest ? "patient/spineVisits/fragment" : "patient/spineVisits/index";
    }
}
