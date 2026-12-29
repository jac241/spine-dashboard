package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySummary;
import edu.jefferson.spine.web.presenter.PhysicalTherapyPresenter;
import edu.jefferson.spine.web.presenter.PhysicalTherapySummaryView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style singular resource controller for the patient's Physical Therapy summary card
 * ({@code GET /patient/physical-therapy/summary}, {@code #show}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters) and reads live Epic FHIR R4 (or the seeded loopback
 * HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) via
 * {@link PhysicalTherapyService}. Returns the {@code #pt-summary} HTMX card fragment for
 * {@code HX-Request: true}, or redirects direct browser visits to {@code /patient}.
 */
@Controller
@RequestMapping("/patient/physical-therapy/summary")
public class PatientPhysicalTherapySummaryController {

    private final PhysicalTherapyService physicalTherapyService;
    private final PhysicalTherapyPresenter physicalTherapyPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    /**
     * Creates the PT summary controller.
     *
     * @param physicalTherapyService Physical Therapy domain orchestration service
     * @param physicalTherapyPresenter presenter formatting PT domain models into JTE view models
     * @param contextResolver shared server-side patient FHIR context resolver
     */
    public PatientPhysicalTherapySummaryController(
            PhysicalTherapyService physicalTherapyService,
            PhysicalTherapyPresenter physicalTherapyPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.physicalTherapyService = physicalTherapyService;
        this.physicalTherapyPresenter = physicalTherapyPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Renders the compact Physical Therapy summary HTMX card or redirects direct non-HTMX browser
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
     * @return {@code patient/physicalTherapy/summary} for HTMX requests, or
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
            PhysicalTherapySummary summary = physicalTherapyService.loadSummary(
                    resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext());
            PhysicalTherapySummaryView view = physicalTherapyPresenter.presentSummary(summary);
            model.addAttribute("summary", view);
            model.addAttribute("loadError", false);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/physicalTherapy/summary";
    }
}
