package edu.jefferson.spine.fhir;

import org.jspecify.annotations.Nullable;

/**
 * Immutable per-call routing and authorization context passed through FHIR gateways and
 * {@code StructuredTaskScope} virtual threads.
 *
 * <p><strong>Data Provenance:</strong> Constructed strictly from the server-side authenticated
 * session ({@code SpineUserPrincipal.isEpicAuthenticated()}) and server-side
 * {@code OAuth2AuthorizedClientRepository} token store — never from client parameters.
 *
 * <p><strong>Preconditions:</strong> {@link FhirDataSource#EPIC} contexts must carry a non-blank
 * OAuth2 bearer token. {@link FhirDataSource#DEMO} contexts must carry {@code null} so no bearer
 * token can ever be attached to requests sent to the unauthenticated demo HAPI FHIR server.
 *
 * @param dataSource target FHIR data source ({@link FhirDataSource#EPIC} or
 *     {@link FhirDataSource#DEMO})
 * @param bearerToken server-side OAuth2 bearer token for {@link FhirDataSource#EPIC}, or
 *     {@code null} for {@link FhirDataSource#DEMO}
 */
public record FhirCallContext(
        FhirDataSource dataSource, @Nullable String bearerToken) {

    /**
     * Compact constructor enforcing token-presence invariants for both data sources.
     *
     * @throws IllegalArgumentException if {@code dataSource} is {@code null}, if
     *     {@link FhirDataSource#EPIC} lacks a non-blank bearer token, or if
     *     {@link FhirDataSource#DEMO} supplies a non-null bearer token
     */
    public FhirCallContext {
        if (dataSource == null) {
            throw new IllegalArgumentException("dataSource must not be null");
        }
        if (dataSource == FhirDataSource.EPIC && (bearerToken == null || bearerToken.isBlank())) {
            throw new IllegalArgumentException("Epic FHIR calls require a non-blank bearer token");
        }
        if (dataSource == FhirDataSource.DEMO && bearerToken != null) {
            throw new IllegalArgumentException("Demo FHIR calls must not carry a bearer token");
        }
    }

    /**
     * Creates a context targeting the live Epic FHIR R4 API with a server-side bearer token.
     *
     * @param bearerToken non-blank OAuth2 access token (never logged)
     * @return immutable {@link FhirCallContext} for {@link FhirDataSource#EPIC}
     * @throws IllegalArgumentException if {@code bearerToken} is blank
     */
    public static FhirCallContext epic(String bearerToken) {
        return new FhirCallContext(FhirDataSource.EPIC, bearerToken);
    }

    /**
     * Creates a tokenless context targeting the loopback demo HAPI FHIR R4 server.
     *
     * @return immutable {@link FhirCallContext} for {@link FhirDataSource#DEMO} with {@code null}
     *     bearer token
     */
    public static FhirCallContext demo() {
        return new FhirCallContext(FhirDataSource.DEMO, null);
    }

    /**
     * Returns the non-blank bearer token for {@link FhirDataSource#EPIC} calls.
     *
     * @return non-blank OAuth2 bearer token
     * @throws IllegalStateException if invoked on a {@link FhirDataSource#DEMO} context or when the
     *     token is unexpectedly absent
     */
    public String requireBearerToken() {
        if (dataSource != FhirDataSource.EPIC || bearerToken == null || bearerToken.isBlank()) {
            throw new IllegalStateException("Bearer token is only available for Epic FHIR call contexts");
        }
        return bearerToken;
    }

    /**
     * Returns a redacted string representation safe for logs and exception diagnostics.
     *
     * @return string containing the data source name without exposing the bearer token
     */
    @Override
    public String toString() {
        return "FhirCallContext[dataSource="
                + dataSource
                + ", bearerToken="
                + (bearerToken != null ? "[REDACTED]" : "none")
                + "]";
    }
}
