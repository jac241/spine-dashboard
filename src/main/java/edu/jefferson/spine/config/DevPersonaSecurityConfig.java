package edu.jefferson.spine.config;

import edu.jefferson.spine.security.HtmxAccessDeniedHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;

/**
 * Configures a dedicated {@code @Order(1)} security filter chain for {@code /dev/**} persona
 * sign-in endpoints when running under the {@code dev} Spring profile.
 *
 * <p><strong>Data Provenance:</strong> Security boundary configuration active only in local
 * development ({@code dev}); stores and exposes no patient data directly.
 */
@Configuration
@Profile("dev")
public class DevPersonaSecurityConfig {

    /**
     * Builds the {@code /dev/**} security filter chain with CSRF protection, strict security
     * headers, and HTMX-aware access-denied handling.
     *
     * <p><strong>Preconditions:</strong> Active strictly when the {@code dev} Spring profile is
     * enabled; outside {@code dev}, {@code /dev/**} falls through to {@link SecurityConfig} and
     * requires authentication.
     *
     * @param http Spring Security HTTP builder
     * @param htmxAccessDeniedHandler access-denied handler emitting {@code HX-Retarget} for HTMX
     * @return configured {@link SecurityFilterChain} matching {@code /dev/**}
     * @throws Exception if Spring Security fails to build the filter chain
     */
    @Bean
    @Order(1)
    public SecurityFilterChain devPersonaSecurityFilterChain(
            HttpSecurity http, HtmxAccessDeniedHandler htmxAccessDeniedHandler) throws Exception {
        http.securityMatcher("/dev/**")
                .authorizeHttpRequests(auth -> auth.requestMatchers("/dev/login", "/dev/session")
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
