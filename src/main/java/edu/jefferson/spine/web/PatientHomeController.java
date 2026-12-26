package edu.jefferson.spine.web;

import edu.jefferson.spine.config.UiProperties;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Serves the mobile-first patient outpatient shell ({@code GET /patient}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity strictly from the server-side
 * {@link SpineUserPrincipal} (never from client-supplied query or path parameters). Renders only
 * the cached local display name, shell configuration, static roadmap cards, and an accessible
 * loading skeleton that triggers {@code GET /patient/spine-visits} via HTMX — zero outbound FHIR
 * calls are executed here.
 */
@Controller
@RequestMapping("/patient")
public class PatientHomeController {

    private final UiProperties uiProperties;

    /**
     * Creates the patient home shell controller.
     *
     * @param uiProperties UI feature flags (e.g., demo care-phase switcher visibility)
     */
    public PatientHomeController(UiProperties uiProperties) {
        this.uiProperties = uiProperties;
    }

    /**
     * Renders the mobile-first patient shell immediately with a loading status banner, an
     * accessible Spine Visits skeleton wired to {@code GET /patient/spine-visits}, and static
     * Coming Soon roadmap cards. Performs zero outbound FHIR calls.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param model view model
     * @return JTE template name {@code patient/index}
     */
    @GetMapping
    public String index(@AuthenticationPrincipal SpineUserPrincipal principal, Model model) {
        model.addAttribute("displayName", principal.displayName());
        model.addAttribute("demoPhaseSwitcherEnabled", uiProperties.demoPhaseSwitcherEnabled());
        return "patient/index";
    }
}
