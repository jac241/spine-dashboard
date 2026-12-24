package edu.jefferson.spine.security;

import edu.jefferson.spine.config.FhirProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/**
 * Customizes SMART on FHIR authorization redirects by attaching PKCE ({@code S256}) and the
 * mandatory Epic {@code aud=<fhir-base-url>} query parameter.
 *
 * <p><strong>Data Provenance:</strong> Builds outbound OAuth2 redirect URLs from configured
 * {@link FhirProperties#baseUrl()} without reading or storing patient data.
 */
public class SmartAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    private final DefaultOAuth2AuthorizationRequestResolver delegate;
    private final String fhirBaseUrl;

    public SmartAuthorizationRequestResolver(
            ClientRegistrationRepository clientRegistrationRepository, FhirProperties fhirProperties) {
        this.delegate =
                new DefaultOAuth2AuthorizationRequestResolver(clientRegistrationRepository, "/oauth2/authorization");
        this.delegate.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        this.fhirBaseUrl = fhirProperties.baseUrl();
    }

    @Override
    public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return enhance(delegate.resolve(request));
    }

    @Override
    public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return enhance(delegate.resolve(request, clientRegistrationId));
    }

    private @Nullable OAuth2AuthorizationRequest enhance(@Nullable OAuth2AuthorizationRequest request) {
        if (request == null) {
            return null;
        }
        return OAuth2AuthorizationRequest.from(request)
                .additionalParameters(params -> params.put("aud", fhirBaseUrl))
                .build();
    }
}
