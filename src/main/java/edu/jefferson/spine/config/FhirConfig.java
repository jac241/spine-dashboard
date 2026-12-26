package edu.jefferson.spine.config;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.apache.ApacheRestfulClientFactory;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import org.apache.http.impl.client.HttpClientBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the singleton HAPI FHIR R4 context used by outbound Epic FHIR client gateways.
 *
 * <p><strong>Data Provenance:</strong> Infrastructure bean with no stored or fetched patient data.
 * Creating {@link FhirContext} is expensive, so a single thread-safe instance is shared and
 * lightweight per-request {@code IGenericClient} instances are created from it in gateways.
 */
@Configuration
public class FhirConfig {

    /**
     * Creates the shared HAPI FHIR R4 context with configured HTTP timeouts and automatic Apache
     * HttpClient retries disabled.
     *
     * <p>Disabling automatic retries ensures {@code StructuredTaskScope} sibling cancellation on
     * HTTP {@code 401} or stage timeouts aborts immediately without re-sending requests using a
     * revoked bearer token.
     *
     * <p><strong>Preconditions:</strong> {@code fhirProperties.connectTimeout()} and
     * {@code fhirProperties.socketTimeout()} must be non-negative durations fitting in milliseconds.
     *
     * @param fhirProperties FHIR client configuration properties
     * @return singleton thread-safe {@link FhirContext} configured for R4
     */
    @Bean
    public FhirContext fhirContextR4(FhirProperties fhirProperties) {
        FhirContext context = FhirContext.forR4();
        ApacheRestfulClientFactory clientFactory = new ApacheRestfulClientFactory(context) {
            @Override
            protected HttpClientBuilder getHttpClientBuilder() {
                return super.getHttpClientBuilder().disableAutomaticRetries();
            }
        };
        clientFactory.setServerValidationMode(ServerValidationModeEnum.NEVER);
        clientFactory.setConnectTimeout(
                Math.toIntExact(fhirProperties.connectTimeout().toMillis()));
        clientFactory.setSocketTimeout(
                Math.toIntExact(fhirProperties.socketTimeout().toMillis()));
        context.setRestfulClientFactory(clientFactory);
        return context;
    }
}
