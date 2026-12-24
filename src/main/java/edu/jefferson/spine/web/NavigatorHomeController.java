package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Minimal nurse navigator triage landing view verifying {@code ROLE_NAVIGATOR} RBAC isolation.
 */
@Controller
@RequestMapping("/navigator")
public class NavigatorHomeController {

    /**
     * Renders the authenticated navigator's landing page.
     *
     * <p><strong>Preconditions:</strong> Requires authenticated {@code ROLE_NAVIGATOR} principal.
     *
     * @param principal server-side authenticated navigator principal
     * @param model view model
     * @return JTE template name {@code navigator/index}
     */
    @GetMapping
    public String index(@AuthenticationPrincipal SpineUserPrincipal principal, Model model) {
        model.addAttribute("displayName", principal.displayName());
        return "navigator/index";
    }
}
