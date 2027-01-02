package edu.jefferson.spine.web;

import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;

/**
 * Shared HTMX and progressive-enhancement HTTP response helpers reused across patient manual
 * logging controllers ({@code visits}, {@code procedures}, and {@code physical-therapy/sessions}).
 *
 * <p><strong>Data Provenance:</strong> Manipulates HTTP response status/headers and Spring MVC
 * view model flags ({@code loadError}, {@code toastMessageKey}) only; stores no patient state and
 * emits zero PHI.
 */
final class HtmxFragmentResponses {

    private HtmxFragmentResponses() {}

    /**
     * Marks the response HTTP {@code 422 Unprocessable Content} and retargets HTMX to replace only
     * the offending inline form via {@code outerHTML}.
     *
     * @param targetSelector CSS selector of the inline form (e.g., {@code #new-pain-visit-form})
     * @param viewName JTE partial template path to render
     * @param response current HTTP servlet response
     * @return {@code viewName}
     */
    static String unprocessableRetarget(String targetSelector, String viewName, HttpServletResponse response) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", targetSelector);
        response.setHeader("HX-Reswap", "outerHTML");
        return viewName;
    }

    /**
     * Returns {@code viewName} for HTMX requests, or issues HTTP {@code 303 See Other} redirecting
     * non-HTMX progressive-enhancement {@code POST} requests to {@code redirectLocation}.
     *
     * @param htmxRequest {@code true} when {@code HX-Request: true}
     * @param redirectLocation destination path for non-HTMX {@code 303 See Other}
     * @param viewName JTE fragment template path for HTMX requests
     * @param response current HTTP servlet response
     * @return {@code viewName} for HTMX requests, or {@code null} when issuing a {@code 303}
     */
    static @Nullable String seeOtherOrFragment(
            boolean htmxRequest, String redirectLocation, String viewName, HttpServletResponse response) {
        if (!htmxRequest) {
            response.setStatus(HttpServletResponse.SC_SEE_OTHER);
            response.setHeader("Location", redirectLocation);
            return null;
        }
        return viewName;
    }

    /**
     * Configures a fail-closed retry fragment alongside the localized non-PHI confirmation toast
     * after a local PostgreSQL mutation committed but the post-commit FHIR refresh failed.
     *
     * @param toastMessageKey localized non-PHI toast key emitted via {@code toastOob}
     * @param viewName JTE fragment template path
     * @param model Spring MVC view model
     * @return {@code viewName}
     */
    static String htmxPostCommitOutage(String toastMessageKey, String viewName, Model model) {
        model.addAttribute("loadError", true);
        model.addAttribute("toastMessageKey", toastMessageKey);
        return viewName;
    }

    /**
     * Handles post-commit {@code FhirDataUnavailableException} uniformly for both HTMX requests
     * (fail-closed retry fragment + confirmation toast) and non-HTMX {@code POST} requests
     * ({@code 303 See Other}).
     *
     * @param htmxRequest {@code true} when {@code HX-Request: true}
     * @param redirectLocation destination path for non-HTMX {@code 303 See Other}
     * @param toastMessageKey localized non-PHI toast key for HTMX requests
     * @param viewName JTE fragment template path for HTMX requests
     * @param response current HTTP servlet response
     * @param model Spring MVC view model
     * @return {@code viewName} for HTMX requests, or {@code null} when issuing a {@code 303}
     */
    static @Nullable String postCommitOutage(
            boolean htmxRequest,
            String redirectLocation,
            String toastMessageKey,
            String viewName,
            HttpServletResponse response,
            Model model) {
        if (!htmxRequest) {
            response.setStatus(HttpServletResponse.SC_SEE_OTHER);
            response.setHeader("Location", redirectLocation);
            return null;
        }
        return htmxPostCommitOutage(toastMessageKey, viewName, model);
    }
}
