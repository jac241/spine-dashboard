package edu.jefferson.spine.security;

import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * Invalidates the local session and removes server-side Epic tokens whenever an upstream Epic FHIR
 * R4 request fails with HTTP {@code 401}.
 */
@ControllerAdvice
public class FhirUnauthorizedExceptionHandler {

    private final EpicLogoutHandler epicLogoutHandler;

    public FhirUnauthorizedExceptionHandler(EpicLogoutHandler epicLogoutHandler) {
        this.epicLogoutHandler = epicLogoutHandler;
    }

    /**
     * Handles upstream {@link FhirUnauthorizedException} by purging OAuth tokens, invalidating the
     * session, and redirecting the browser (or emitting {@code HX-Redirect} for HTMX calls).
     *
     * @param ex upstream FHIR 401 exception
     * @param request current HTTP request
     * @param response current HTTP response
     * @throws IOException if writing the redirect fails
     */
    @ExceptionHandler(FhirUnauthorizedException.class)
    public void handleFhirUnauthorized(
            FhirUnauthorizedException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        epicLogoutHandler.logout(request, response, auth);
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        if ("true".equals(request.getHeader("HX-Request"))) {
            response.setHeader("HX-Redirect", "/login?error=session_expired");
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        } else {
            response.sendRedirect("/login?error=session_expired");
        }
    }
}
