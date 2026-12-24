package edu.jefferson.spine.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;

/**
 * Removes server-side OAuth2 authorized client tokens when a user logs out.
 *
 * <p><strong>Data Provenance:</strong> Purges in-memory/server-side tokens managed by
 * {@link OAuth2AuthorizedClientService}; audit logging of {@code LOGOUT} is handled separately by
 * {@code SecurityAuditListener}.
 */
@Component
public class EpicLogoutHandler implements LogoutHandler {

    private final @Nullable OAuth2AuthorizedClientService authorizedClientService;

    public EpicLogoutHandler(@Nullable OAuth2AuthorizedClientService authorizedClientService) {
        this.authorizedClientService = authorizedClientService;
    }

    @Override
    public void logout(
            HttpServletRequest request, HttpServletResponse response, @Nullable Authentication authentication) {
        if (authorizedClientService != null && authentication instanceof OAuth2AuthenticationToken oauthToken) {
            authorizedClientService.removeAuthorizedClient(
                    oauthToken.getAuthorizedClientRegistrationId(), oauthToken.getName());
        }
    }
}
