package edu.jefferson.spine.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.client.endpoint.DefaultOAuth2TokenRequestHeadersConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/**
 * Registers the Epic SMART on FHIR R4 Standalone Patient OAuth2 client programmatically so blank
 * {@code EPIC_CLIENT_SECRET} values fall back cleanly to public PKCE-only ({@code none}) client
 * authentication.
 *
 * <p><strong>Data Provenance:</strong> Configuration-only bean; OAuth2 tokens issued via this
 * registration are kept strictly server-side inside the PostgreSQL-backed {@code HttpSession} via
 * {@link HttpSessionOAuth2AuthorizedClientRepository}.
 */
@Configuration
@Profile("!mock")
public class EpicOAuth2Config {

    public static final String EPIC_REGISTRATION_ID = "epic-patient";

    public static final List<String> PHASE_1_READ_ONLY_SCOPES = List.of(
            "openid",
            "fhirUser",
            "launch/patient",
            "patient/Patient.read",
            "patient/Appointment.read",
            "patient/Location.read",
            "patient/Practitioner.read",
            "patient/PractitionerRole.read",
            "patient/ServiceRequest.read",
            "patient/DiagnosticReport.read",
            "patient/Procedure.read",
            "patient/MedicationRequest.read",
            "patient/Observation.read");

    /**
     * Builds the {@link ClientRegistrationRepository} containing {@value #EPIC_REGISTRATION_ID}.
     *
     * <p>Uses {@link ClientAuthenticationMethod#CLIENT_SECRET_BASIC} when
     * {@code EPIC_CLIENT_SECRET} is configured, or {@link ClientAuthenticationMethod#NONE} (public
     * PKCE-only) when blank.
     *
     * @param epicProperties Epic OAuth2/OIDC configuration properties
     * @return repository holding the Epic patient client registration
     */
    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(EpicOAuth2Properties epicProperties) {
        String clientId = epicProperties.clientId().isBlank() ? "EPIC_CLIENT_ID_NOT_SET" : epicProperties.clientId();
        boolean confidential = epicProperties.hasClientSecret();

        ClientRegistration.Builder builder = ClientRegistration.withRegistrationId(EPIC_REGISTRATION_ID)
                .clientId(clientId)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope(PHASE_1_READ_ONLY_SCOPES)
                .authorizationUri(epicProperties.authorizationUri())
                .tokenUri(epicProperties.tokenUri())
                .jwkSetUri(epicProperties.jwkSetUri())
                .issuerUri(epicProperties.issuerUri())
                .userNameAttributeName("sub")
                .clientName("MyJeffersonHealth (Epic FHIR R4)");

        if (confidential) {
            builder.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .clientSecret(epicProperties.clientSecret());
        } else {
            builder.clientAuthenticationMethod(ClientAuthenticationMethod.NONE);
        }

        return new InMemoryClientRegistrationRepository(builder.build());
    }

    /**
     * Stores issued OAuth2 access and ID tokens strictly inside the server-side
     * {@code HttpSession} (persisted in PostgreSQL via Spring Session JDBC).
     *
     * <p>Tying tokens to the session lifecycle prevents unbounded memory leaks from abandoned
     * MyChart WebViews, automatically purges tokens on idle timeout or logout, and survives
     * DevTools restarts and production rolling deploys.
     *
     * @return session-backed {@link OAuth2AuthorizedClientRepository}
     */
    @Bean
    public OAuth2AuthorizedClientRepository authorizedClientRepository() {
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    /**
     * Creates the OAuth2 authorization-code token response client configured for Epic's Basic Auth
     * expectations.
     *
     * <p><strong>Data Provenance:</strong> Outbound token exchange against Epic's configured
     * {@code token_endpoint}; never logs or persists client secrets or issued tokens.
     *
     * <p>Epic generates Base64 client secrets containing {@code +}, {@code /}, and {@code ==} and
     * expects raw {@code base64(client_id + ":" + client_secret)} in the {@code Authorization}
     * header rather than URL-encoded credentials.
     *
     * @return configured {@link OAuth2AccessTokenResponseClient} for Epic SMART authorization codes
     */
    @Bean
    public OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest>
            epicAuthorizationCodeTokenResponseClient() {
        RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setHeadersConverter(createEpicTokenRequestHeadersConverter());
        return client;
    }

    /**
     * Builds a token request headers converter with URL-encoding of Basic Auth client credentials
     * disabled so Epic Base64 secrets containing {@code +}, {@code /}, and {@code =} are sent
     * verbatim inside the Base64-encoded {@code Authorization: Basic} header.
     *
     * @return headers converter for {@link OAuth2AuthorizationCodeGrantRequest}
     */
    public static DefaultOAuth2TokenRequestHeadersConverter<OAuth2AuthorizationCodeGrantRequest>
            createEpicTokenRequestHeadersConverter() {
        DefaultOAuth2TokenRequestHeadersConverter<OAuth2AuthorizationCodeGrantRequest> converter =
                new DefaultOAuth2TokenRequestHeadersConverter<>();
        converter.setEncodeClientCredentials(false);
        return converter;
    }
}
