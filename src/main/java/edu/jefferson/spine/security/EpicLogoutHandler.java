package edu.jefferson.spine.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Removes server-side OAuth2 authorized client tokens from the {@code HttpSession} when a user logs
 * out or an upstream FHIR {@code 401} invalidates the session.
 *
 * <p><strong>Data Provenance:</strong> Purges tokens managed by
 * {@link OAuth2AuthorizedClientRepository} (backed by PostgreSQL via Spring Session JDBC); audit
 * logging of {@code LOGOUT} is handled separately by {@code SecurityAuditListener}.
 */
@Component
public class EpicLogoutHandler implements LogoutHandler {

    private final @Nullable OAuth2AuthorizedClientRepository authorizedClientRepository;

    /**
     * Creates the logout handler.
     *
     * @param authorizedClientRepository optional session-backed OAuth2 token repository (absent in
     *     {@code mock}-only contexts)
     */
    public EpicLogoutHandler(@Nullable OAuth2AuthorizedClientRepository authorizedClientRepository) {
        this.authorizedClientRepository = authorizedClientRepository;
    }

    @Override
    public void logout(
            HttpServletRequest request, HttpServletResponse response, @Nullable Authentication authentication) {
        if (authorizedClientRepository != null && authentication instanceof OAuth2AuthenticationToken oauthToken) {
            authorizedClientRepository.removeAuthorizedClient(
                    oauthToken.getAuthorizedClientRegistrationId(), oauthToken, request, response);
        }
    }
}
