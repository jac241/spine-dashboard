package edu.jefferson.spine.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Demo mode configuration properties controlling side-by-side demo persona sign-in and loopback
 * HAPI FHIR R4 routing alongside live Epic SMART on FHIR OAuth2.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration ({@code spine.demo.*})
 * and environment variables ({@code SPINE_DEMO_ENABLED}, {@code SPINE_DEMO_FHIR_BASE_URL},
 * {@code SPINE_DEMO_AUTO_SEED}, {@code SPINE_DEMO_SEED_CONNECT_TIMEOUT}). Stores no patient or
 * clinician data.
 *
 * <p><strong>Preconditions:</strong> {@code fhirBaseUrl} must point to a non-public, demo-only
 * FHIR R4 server (loopback {@code http://127.0.0.1:8088/fhir} by default) when {@code enabled} is
 * {@code true}. {@code seedConnectTimeout} must be a non-negative duration fitting in milliseconds.
 *
 * @param enabled whether {@code /demo/login}, {@code /demo/session}, lazy seeding, and demo FHIR
 *     routing are enabled alongside live Epic OAuth2 ({@code true} by default in both {@code dev}
 *     and {@code prod}; set {@code SPINE_DEMO_ENABLED=false} for strict Epic-only deployments)
 * @param fhirBaseUrl base URL of the loopback-only HAPI FHIR R4 demo server (never receives an
 *     {@code Authorization} header)
 * @param autoSeed whether {@code DemoFhirSeeder} automatically sends the idempotent seed
 *     transaction bundle on first demo login access ({@code false} in WireMock integration tests)
 * @param seedConnectTimeout HTTP connect timeout used by the lazy demo seeder client so
 *     {@code GET /demo/login} responds promptly while the HAPI sidecar is still starting
 */
@ConfigurationProperties(prefix = "spine.demo")
public record DemoProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("http://127.0.0.1:8088/fhir") String fhirBaseUrl,
        @DefaultValue("true") boolean autoSeed,
        @DefaultValue("2s") Duration seedConnectTimeout) {}
