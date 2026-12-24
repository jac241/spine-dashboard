package edu.jefferson.spine.config;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for outbound Epic FHIR R4 client calls.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration ({@code spine.fhir.*})
 * and environment variables; points to the external Epic FHIR R4 API (public sandbox by default).
 *
 * @param baseUrl base URL of the FHIR R4 server (also passed as the OAuth2 {@code aud} parameter)
 * @param mrnSystem optional preferred OID system URI for extracting MRNs; when blank or null, the
 *     first identifier with coding {@code MR} is accepted
 * @param connectTimeout HTTP connect timeout for outbound FHIR client calls
 * @param socketTimeout HTTP read/socket timeout for outbound FHIR client calls
 */
@ConfigurationProperties(prefix = "spine.fhir")
public record FhirProperties(
        String baseUrl, @Nullable String mrnSystem, Duration connectTimeout, Duration socketTimeout) {}
