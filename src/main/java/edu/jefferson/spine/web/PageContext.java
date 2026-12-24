package edu.jefferson.spine.web;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import gg.jte.support.LocalizationSupport;
import org.jspecify.annotations.Nullable;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * Typed global context passed to every JTE view via {@link GlobalTemplateAttributes}.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request from local message bundles, Spring
 * Security's session CSRF token, Spring's {@code ResourceUrlProvider}, and the server-side
 * {@link SpineUserPrincipal} (when authenticated).
 *
 * @param i18n localized message resolver
 * @param csrf current session CSRF token, or {@code null} when disabled/unavailable
 * @param assets fingerprinted static asset URL resolver
 * @param currentUser authenticated user principal, or {@code null} for anonymous requests
 * @param devProfileActive whether the {@code dev} Spring profile is currently active
 */
public record PageContext(
        LocalizationSupport i18n,
        @Nullable CsrfToken csrf,
        AssetUrlHelper assets,
        @Nullable SpineUserPrincipal currentUser,
        boolean devProfileActive) {}
