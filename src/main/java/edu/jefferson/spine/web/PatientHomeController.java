package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Minimal patient portal landing view proving RBAC, JTE rendering, and server-side patient
 * identity resolution.
 *
 * <p><strong>Data Provenance:</strong> Resolves the active patient strictly from the server-side
 * {@link SpineUserPrincipal} (never from URL parameters). Displays only the cached local display
 * name and internal link confirmation.
 */
@Controller
@RequestMapping("/patient")
public class PatientHomeController {

    /**
     * Renders the authenticated patient's landing page.
     *
     * <p><strong>Preconditions:</strong> Requires authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param model view model
     * @return JTE template name {@code patient/index}
     */
    @GetMapping
    public String index(@AuthenticationPrincipal SpineUserPrincipal principal, Model model) {
        model.addAttribute("displayName", principal.displayName());
        return "patient/index";
    }
}
