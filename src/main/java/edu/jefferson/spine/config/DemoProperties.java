package edu.jefferson.spine.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Demo mode configuration properties controlling side-by-side demo persona sign-in and seeded
 * mock FHIR routing alongside live Epic SMART on FHIR OAuth2.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration ({@code spine.demo.*})
 * and environment variable {@code SPINE_DEMO_ENABLED}. Stores no patient or clinician data.
 *
 * @param enabled whether {@code /demo/login}, {@code /demo/session}, and seeded mock FHIR gateways
 *     are registered alongside live Epic OAuth2 ({@code true} by default in both {@code dev} and
 *     {@code prod}; set {@code SPINE_DEMO_ENABLED=false} for strict Epic-only deployments)
 */
@ConfigurationProperties(prefix = "spine.demo")
public record DemoProperties(@DefaultValue("true") boolean enabled) {}
