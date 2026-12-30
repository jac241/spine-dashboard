package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.painmanagement.PainVisitService;
import edu.jefferson.spine.painmanagement.PainVisitsSummary;
import edu.jefferson.spine.web.presenter.PainManagementPresenter;
import edu.jefferson.spine.web.presenter.PainManagementSummaryView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style singular resource controller for the patient's Pain Management summary card
 * ({@code GET /patient/pain-management/summary}, {@code #show}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters) and reads live Epic FHIR R4 (or the seeded loopback
 * HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) via {@link PainVisitService}.
 * Returns the {@code #pain-management-summary} HTMX card fragment for {@code HX-Request: true}, or
 * redirects direct browser visits to {@code /patient}.
 */
@Controller
@RequestMapping("/patient/pain-management/summary")
public class PatientPainManagementSummaryController {

    private final PainVisitService painVisitService;
    private final PainManagementPresenter painManagementPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    public PatientPainManagementSummaryController(
            PainVisitService painVisitService,
            PainManagementPresenter painManagementPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.painVisitService = painVisitService;
        this.painManagementPresenter = painManagementPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Renders the compact Pain Management summary HTMX card or redirects direct non-HTMX browser
     * requests to {@code /patient}.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Epic-authenticated sessions must hold a valid, unexpired server-side OAuth2 access token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/painManagement/summary} for HTMX requests, or
     *     {@code redirect:/patient} for direct non-HTMX visits
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @GetMapping
    public String show(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            HttpServletRequest request,
            Model model) {
        if (!htmxRequest) {
            return "redirect:/patient";
        }

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            PainVisitsSummary summary = painVisitService.loadSummary(
                    resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext());
            PainManagementSummaryView view = painManagementPresenter.presentSummary(summary);
            model.addAttribute("summary", view);
            model.addAttribute("loadError", false);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/painManagement/summary";
    }
}
