package edu.jefferson.spine.config;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.security.EpicAuthFailureHandler;
import edu.jefferson.spine.security.EpicLogoutHandler;
import edu.jefferson.spine.security.EpicPatientOidcUserService;
import edu.jefferson.spine.security.HtmxAccessDeniedHandler;
import edu.jefferson.spine.security.HtmxAuthenticationEntryPoint;
import edu.jefferson.spine.security.SmartAuthorizationRequestResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;

/**
 * Configures three-namespace RBAC ({@code /patient/**}, {@code /surgeon/**},
 * {@code /navigator/**}), CSRF + HTMX error handling, strict CSP, and Epic SMART OAuth2 login.
 *
 * <p><strong>Data Provenance:</strong> Security boundary configuration; no patient data is stored
 * or exposed directly here.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String CSP_POLICY =
            "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'";

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            FhirProperties fhirProperties,
            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
            ObjectProvider<OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest>>
                    authorizationCodeTokenResponseClient,
            EpicPatientOidcUserService epicPatientOidcUserService,
            EpicAuthFailureHandler epicAuthFailureHandler,
            EpicLogoutHandler epicLogoutHandler,
            HtmxAuthenticationEntryPoint htmxAuthenticationEntryPoint,
            HtmxAccessDeniedHandler htmxAccessDeniedHandler)
            throws Exception {
        http.authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                                    "/",
                                    "/login",
                                    "/error",
                                    "/favicon.ico",
                                    "/favicon.svg",
                                    "/css/**",
                                    "/js/**",
                                    "/fonts/**",
                                    "/actuator/health")
                            .permitAll();
                    auth.requestMatchers("/patient/**")
                            .hasAuthority(SpineUserPrincipal.ROLE_PATIENT)
                            .requestMatchers("/surgeon/**")
                            .hasAuthority(SpineUserPrincipal.ROLE_SURGEON)
                            .requestMatchers("/navigator/**")
                            .hasAuthority(SpineUserPrincipal.ROLE_NAVIGATOR)
                            .anyRequest()
                            .authenticated();
                })
                .headers(headers -> headers.frameOptions(frame -> frame.deny())
                        .xssProtection(xss -> xss.headerValue(XXssProtectionHeaderWriter.HeaderValue.DISABLED))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CSP_POLICY)))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(htmxAuthenticationEntryPoint)
                        .accessDeniedHandler(htmxAccessDeniedHandler))
                .logout(logout -> logout.logoutUrl("/logout")
                        .addLogoutHandler(epicLogoutHandler)
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessUrl("/login?loggedOut"));

        ClientRegistrationRepository repo = clientRegistrations.getIfAvailable();
        if (repo != null) {
            SmartAuthorizationRequestResolver resolver = new SmartAuthorizationRequestResolver(repo, fhirProperties);
            OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient =
                    authorizationCodeTokenResponseClient.getIfAvailable();
            http.oauth2Login(oauth2 -> {
                oauth2.loginPage("/login")
                        .authorizationEndpoint(end -> end.authorizationRequestResolver(resolver))
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(epicPatientOidcUserService))
                        .failureHandler(epicAuthFailureHandler)
                        .defaultSuccessUrl("/patient", true);
                if (tokenClient != null) {
                    oauth2.tokenEndpoint(token -> token.accessTokenResponseClient(tokenClient));
                }
            });
        }

        return http.build();
    }
}
