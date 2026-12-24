package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Minimal surgeon command landing view verifying {@code ROLE_SURGEON} RBAC isolation.
 */
@Controller
@RequestMapping("/surgeon")
public class SurgeonHomeController {

    /**
     * Renders the authenticated surgeon's landing page.
     *
     * <p><strong>Preconditions:</strong> Requires authenticated {@code ROLE_SURGEON} principal.
     *
     * @param principal server-side authenticated surgeon principal
     * @param model view model
     * @return JTE template name {@code surgeon/index}
     */
    @GetMapping
    public String index(@AuthenticationPrincipal SpineUserPrincipal principal, Model model) {
        model.addAttribute("displayName", principal.displayName());
        return "surgeon/index";
    }
}
