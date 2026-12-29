package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style singular controller serving the instant contextual Pain Management shell
 * ({@code GET /patient/pain-management}, {@code #show}).
 *
 * <p><strong>Data Provenance:</strong> Resolves and validates patient identity and Epic token
 * presence strictly from server-side session state via {@link PatientFhirCallContextResolver}
 * (never from client-supplied query or path parameters). Renders only the cached local display
 * name, an accessible {@code #pain-visits} HTMX loading skeleton, and muted {@code Coming Soon}
 * roadmap cards for Procedures &amp; Injections and Medications Tried — zero outbound FHIR calls
 * or PostgreSQL queries are executed here.
 */
@Controller
@RequestMapping("/patient/pain-management")
public class PatientPainManagementController {

    private final PatientFhirCallContextResolver contextResolver;

    public PatientPainManagementController(PatientFhirCallContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    /**
     * Validates the authenticated patient session and renders the contextual Pain Management
     * sub-page shell immediately without calling FHIR.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Epic-authenticated sessions must hold a valid, unexpired server-side OAuth2 access token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return JTE template name {@code patient/painManagement/shell}
     * @throws FhirUnauthorizedException when an Epic session lacks a valid, unexpired token or the
     *     principal lacks patient identifiers
     */
    @GetMapping
    public String show(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            HttpServletRequest request,
            Model model) {
        contextResolver.resolve(principal, authentication, request);
        model.addAttribute("displayName", principal.displayName());
        return "patient/painManagement/shell";
    }
}
