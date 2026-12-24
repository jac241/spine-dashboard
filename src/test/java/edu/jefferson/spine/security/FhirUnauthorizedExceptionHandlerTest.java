package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

/**
 * Unit tests for {@link FhirUnauthorizedExceptionHandler} verifying session invalidation, OAuth2
 * token cleanup, and browser vs. HTMX redirect behavior on upstream FHIR {@code 401} responses.
 */
class FhirUnauthorizedExceptionHandlerTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void browserRequestPurgesTokenInvalidatesSessionAndRedirects() throws IOException {
        Fixture fixture = new Fixture();
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();

        fixture.handler.handleFhirUnauthorized(
                new FhirUnauthorizedException("Upstream 401", new RuntimeException("HTTP 401")), request, response);

        OAuth2AuthorizedClient remaining = fixture.clientService.loadAuthorizedClient(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, fixture.token.getName());
        assertThat(remaining).isNull();
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=session_expired");
    }

    @Test
    void htmxRequestPurgesTokenInvalidatesSessionAndEmitsHxRedirect() throws IOException {
        Fixture fixture = new Fixture();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("HX-Request", "true");
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();

        fixture.handler.handleFhirUnauthorized(
                new FhirUnauthorizedException("Upstream 401", new RuntimeException("HTTP 401")), request, response);

        OAuth2AuthorizedClient remaining = fixture.clientService.loadAuthorizedClient(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, fixture.token.getName());
        assertThat(remaining).isNull();
        assertThat(session.isInvalid()).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("HX-Redirect")).isEqualTo("/login?error=session_expired");
    }

    private static final class Fixture {
        final OAuth2AuthorizedClientService clientService;
        final OAuth2AuthenticationToken token;
        final FhirUnauthorizedExceptionHandler handler;

        Fixture() {
            ClientRegistration registration = ClientRegistration.withRegistrationId(
                            EpicOAuth2Config.EPIC_REGISTRATION_ID)
                    .clientId("client-id")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost:8085/login/oauth2/code/epic-patient")
                    .authorizationUri("https://fhir.example/oauth2/authorize")
                    .tokenUri("https://fhir.example/oauth2/token")
                    .scope("openid")
                    .build();
            ClientRegistrationRepository repo = new InMemoryClientRegistrationRepository(registration);
            this.clientService = new InMemoryOAuth2AuthorizedClientService(repo);
            DefaultOAuth2User user = new DefaultOAuth2User(
                    List.of(new SimpleGrantedAuthority("ROLE_PATIENT")), Map.of("sub", "actor-1"), "sub");
            this.token =
                    new OAuth2AuthenticationToken(user, user.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
            OAuth2AccessToken accessToken = new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER,
                    "access-token-value",
                    Instant.now(),
                    Instant.now().plusSeconds(300));
            this.clientService.saveAuthorizedClient(
                    new OAuth2AuthorizedClient(registration, this.token.getName(), accessToken), this.token);
            SecurityContextHolder.getContext().setAuthentication(this.token);
            this.handler = new FhirUnauthorizedExceptionHandler(new EpicLogoutHandler(this.clientService));
        }
    }
}
