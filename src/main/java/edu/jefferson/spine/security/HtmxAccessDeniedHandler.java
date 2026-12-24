package edu.jefferson.spine.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Handles HTTP {@code 403 Forbidden} responses (wrong role or stale CSRF token) by retargeting
 * HTMX requests into {@code #global-alert} instead of corrupting the active partial target.
 */
@Component
public class HtmxAccessDeniedHandler implements AccessDeniedHandler {

    private final MessageSource messageSource;

    public HtmxAccessDeniedHandler(MessageSource messageSource) {
        this.messageSource = messageSource;
    }

    @Override
    public void handle(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException)
            throws IOException {
        if ("true".equals(request.getHeader("HX-Request"))) {
            Locale locale = request.getLocale();
            String message = messageSource.getMessage(
                    "error.forbidden",
                    null,
                    "You do not have permission for this action.",
                    locale != null ? locale : Locale.getDefault());
            String safeMessage = message != null ? message : "You do not have permission for this action.";
            response.setHeader("HX-Retarget", "#global-alert");
            response.setHeader("HX-Reswap", "innerHTML");
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter()
                    .write(
                            "<div role=\"alert\" class=\"rounded-md border border-light-error/30 bg-light-error-container px-4 py-3 text-body-md text-light-on-error-container\">"
                                    + HtmlUtils.htmlEscape(safeMessage)
                                    + "</div>");
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }
}
