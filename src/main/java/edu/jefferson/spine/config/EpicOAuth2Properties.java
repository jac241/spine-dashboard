package edu.jefferson.spine.config;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for Epic SMART on FHIR OAuth2/OIDC Standalone Patient Launch.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration ({@code spine.epic.*})
 * and environment variables. Secrets are never logged or persisted in the database.
 *
 * @param clientId Epic OAuth2 client identifier ({@code EPIC_CLIENT_ID})
 * @param clientSecret optional Epic OAuth2 client secret ({@code EPIC_CLIENT_SECRET}); when blank
 *     or null, the client authenticates as a public PKCE-only ({@code none}) client
 * @param authorizationUri Epic OAuth2 authorization endpoint URL
 * @param tokenUri Epic OAuth2 token endpoint URL
 * @param jwkSetUri Epic OIDC JWKS endpoint URL used to verify {@code id_token} signatures
 * @param issuerUri Epic OAuth2/OIDC issuer URI
 */
@ConfigurationProperties(prefix = "spine.epic")
public record EpicOAuth2Properties(
        String clientId,
        @Nullable String clientSecret,
        String authorizationUri,
        String tokenUri,
        String jwkSetUri,
        String issuerUri) {

    /**
     * Returns whether this client is configured as a confidential client with a non-blank secret.
     *
     * @return {@code true} if {@code clientSecret} is non-null and non-blank
     */
    public boolean hasClientSecret() {
        return clientSecret != null && !clientSecret.isBlank();
    }
}
