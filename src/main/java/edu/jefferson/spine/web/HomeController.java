package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Handles root role-aware redirection ({@code GET /}) and the shared sign-in page
 * ({@code GET /login}).
 */
@Controller
public class HomeController {

    private static final Set<String> SAFE_ERROR_CODES =
            Set.of("access_denied", "missing_patient_context", "fhir_unavailable", "session_expired", "auth_failed");

    /**
     * Redirects unauthenticated visitors to {@code /login} and authenticated users to their role
     * home ({@code /patient}, {@code /surgeon}, or {@code /navigator}).
     *
     * @param authentication current authentication, or {@code null} when anonymous
     * @return redirect view name
     */
    @GetMapping("/")
    public String root(@Nullable Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof SpineUserPrincipal principal) {
            return switch (principal.role()) {
                case SpineUserPrincipal.ROLE_PATIENT -> "redirect:/patient";
                case SpineUserPrincipal.ROLE_SURGEON -> "redirect:/surgeon";
                case SpineUserPrincipal.ROLE_NAVIGATOR -> "redirect:/navigator";
                default -> "redirect:/login";
            };
        }
        return "redirect:/login";
    }

    /**
     * Renders the public sign-in page with optional allowlisted error or logout banners.
     *
     * @param error optional safe error code from {@code /login?error=<code>}
     * @param loggedOut optional marker present after {@code POST /logout}
     * @param request current HTTP request used to detect valueless {@code ?loggedOut} query flags
     * @param model view model
     * @return JTE template name {@code login}
     */
    @GetMapping("/login")
    public String login(
            @RequestParam(name = "error", required = false) @Nullable String error,
            @RequestParam(name = "loggedOut", required = false) @Nullable String loggedOut,
            HttpServletRequest request,
            Model model) {
        String safeErrorKey = null;
        if (error != null) {
            safeErrorKey = SAFE_ERROR_CODES.contains(error) ? "login.error." + error : "login.error.auth_failed";
        }
        String queryString = request.getQueryString();
        boolean showLoggedOut = loggedOut != null
                || request.getParameterMap().containsKey("loggedOut")
                || (queryString != null
                        && Arrays.stream(queryString.split("&"))
                                .anyMatch(part -> part.equals("loggedOut") || part.startsWith("loggedOut=")));
        model.addAttribute("errorKey", safeErrorKey);
        model.addAttribute("loggedOut", showLoggedOut);
        return "login";
    }
}
