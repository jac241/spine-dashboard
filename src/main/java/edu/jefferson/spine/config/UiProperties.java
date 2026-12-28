package edu.jefferson.spine.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * UI feature-flag configuration properties.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration ({@code spine.ui.*})
 * and environment variables. Stores no patient or clinician data.
 *
 * @param demoPhaseSwitcherEnabled whether the patient header renders the 3-tab Demo Preview
 *     care-phase switcher (defaults to {@code spine.demo.enabled}, which is {@code true} by
 *     default; independently overridable via {@code SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED})
 */
@ConfigurationProperties(prefix = "spine.ui")
public record UiProperties(@DefaultValue("false") boolean demoPhaseSwitcherEnabled) {}
