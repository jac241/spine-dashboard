package edu.jefferson.spine.config;

import edu.jefferson.spine.security.HtmxAccessDeniedHandler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;

/**
 * Configures a dedicated {@code @Order(1)} security filter chain for {@code /demo/**} persona
 * sign-in endpoints when {@code spine.demo.enabled=true} (default in both {@code dev} and
 * {@code prod}).
 *
 * <p><strong>Data Provenance:</strong> Security boundary configuration active whenever demo mode is
 * enabled; stores and exposes no patient data directly.
 */
@Configuration
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoPersonaSecurityConfig {

    /**
     * Builds the {@code /demo/**} security filter chain with CSRF protection, strict security
     * headers, and HTMX-aware access-denied handling.
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default);
     * when {@code spine.demo.enabled=false}, {@code /demo/**} falls through to
     * {@link SecurityConfig} and requires authentication (and is unmapped).
     *
     * @param http Spring Security HTTP builder
     * @param htmxAccessDeniedHandler access-denied handler emitting {@code HX-Retarget} for HTMX
     * @return configured {@link SecurityFilterChain} matching {@code /demo/**}
     * @throws Exception if Spring Security fails to build the filter chain
     */
    @Bean
    @Order(1)
    public SecurityFilterChain demoPersonaSecurityFilterChain(
            HttpSecurity http, HtmxAccessDeniedHandler htmxAccessDeniedHandler) throws Exception {
        http.securityMatcher("/demo/**")
                .authorizeHttpRequests(auth -> auth.requestMatchers("/demo/login", "/demo/session")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .headers(headers -> headers.frameOptions(frame -> frame.deny())
                        .xssProtection(xss -> xss.headerValue(XXssProtectionHeaderWriter.HeaderValue.DISABLED))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(SecurityConfig.CSP_POLICY)))
                .exceptionHandling(ex -> ex.accessDeniedHandler(htmxAccessDeniedHandler));
        return http.build();
    }
}
