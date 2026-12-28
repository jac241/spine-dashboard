package edu.jefferson.spine.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.apache.ApacheRestfulClientFactory;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.FhirProperties;
import org.apache.http.impl.client.HttpClientBuilder;
import org.springframework.stereotype.Component;

/**
 * Creates lightweight per-call HAPI FHIR R4 {@link IGenericClient} instances routed strictly by
 * {@link FhirCallContext}.
 *
 * <p><strong>Data Provenance:</strong> Targets the live Epic FHIR R4 API
 * ({@code spine.fhir.base-url}) with a {@link BearerTokenAuthInterceptor} for
 * {@link FhirDataSource#EPIC}, or the loopback-only demo HAPI FHIR R4 server
 * ({@code spine.demo.fhir-base-url}) with <strong>no</strong> {@code Authorization} header for
 * {@link FhirDataSource#DEMO}. Stores no patient data and never mutates the shared
 * {@link FhirContext} timeouts.
 */
@Component
public class FhirClientFactory {

    private static final long MIN_SEED_SOCKET_TIMEOUT_MILLIS = 5_000L;

    private final FhirContext fhirContext;
    private final FhirProperties fhirProperties;
    private final DemoProperties demoProperties;
    private final ApacheRestfulClientFactory seedClientFactory;

    /**
     * Creates the FHIR client factory sharing the singleton R4 {@link FhirContext}.
     *
     * <p><strong>Preconditions:</strong> {@code demoProperties.seedConnectTimeout()} must be a
     * non-negative duration fitting in milliseconds.
     *
     * @param fhirContext shared thread-safe HAPI FHIR R4 context
     * @param fhirProperties live Epic FHIR R4 base URL and timeout configuration
     * @param demoProperties demo mode enablement, base URL, and seed connect timeout configuration
     */
    public FhirClientFactory(FhirContext fhirContext, FhirProperties fhirProperties, DemoProperties demoProperties) {
        this.fhirContext = fhirContext;
        this.fhirProperties = fhirProperties;
        this.demoProperties = demoProperties;

        int seedConnectMillis =
                Math.toIntExact(demoProperties.seedConnectTimeout().toMillis());
        int seedSocketMillis = Math.toIntExact(Math.max(
                MIN_SEED_SOCKET_TIMEOUT_MILLIS,
                demoProperties.seedConnectTimeout().toMillis()));
        this.seedClientFactory = new ApacheRestfulClientFactory(fhirContext) {
            @Override
            protected HttpClientBuilder getHttpClientBuilder() {
                return super.getHttpClientBuilder().disableAutomaticRetries();
            }
        };
        this.seedClientFactory.setServerValidationMode(ServerValidationModeEnum.NEVER);
        this.seedClientFactory.setConnectTimeout(seedConnectMillis);
        this.seedClientFactory.setSocketTimeout(seedSocketMillis);
    }

    /**
     * Builds a per-call HAPI {@link IGenericClient} configured for the requested
     * {@link FhirCallContext}.
     *
     * <p><strong>Preconditions:</strong> {@link FhirDataSource#DEMO} calls require
     * {@code spine.demo.enabled=true} and never register any {@code Authorization} interceptor.
     *
     * @param context immutable per-call routing and authorization context
     * @return configured HAPI FHIR R4 client bound to either Epic or the demo HAPI server
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}, or if an {@link FhirDataSource#EPIC} context lacks a
     *     bearer token
     */
    public IGenericClient newClient(FhirCallContext context) {
        return switch (context.dataSource()) {
            case EPIC -> {
                IGenericClient client = fhirContext.newRestfulGenericClient(fhirProperties.baseUrl());
                client.registerInterceptor(new BearerTokenAuthInterceptor(context.requireBearerToken()));
                yield client;
            }
            case DEMO -> {
                requireDemoEnabled();
                yield fhirContext.newRestfulGenericClient(demoProperties.fhirBaseUrl());
            }
        };
    }

    /**
     * Builds a short-timeout HAPI {@link IGenericClient} without any {@code Authorization} header
     * for lazy seeding of the demo HAPI FHIR R4 sidecar.
     *
     * <p><strong>Preconditions:</strong> Requires {@code spine.demo.enabled=true}. Uses an isolated
     * {@link ApacheRestfulClientFactory} so shared Epic client timeouts are never altered.
     *
     * @return lightweight unauthenticated HAPI client targeting {@code spine.demo.fhir-base-url}
     * @throws IllegalStateException if {@code spine.demo.enabled=false}
     */
    public IGenericClient newDemoSeedClient() {
        requireDemoEnabled();
        return seedClientFactory.newGenericClient(demoProperties.fhirBaseUrl());
    }

    private void requireDemoEnabled() {
        if (!demoProperties.enabled()) {
            throw new IllegalStateException("Demo FHIR server is disabled when spine.demo.enabled=false");
        }
    }
}
