package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.SecurityConfig;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Request-level security tests covering 3-namespace RBAC, CSRF, HTMX {@code 401}/{@code 403},
 * security headers, logout cleanup, actuator health, and non-{@code dev} isolation of
 * {@code /dev/**}.
 */
class SecurityAndHtmxRequestTest extends AbstractWebIntegrationTest {

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private OAuth2AuthorizedClientService authorizedClientService;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private Environment environment;

    @Test
    void actuatorHealthIsUpAndPublic() {
        assertThat(mockMvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyText()
                .contains("\"status\":\"UP\"");
    }

    @Test
    void productionSessionTimeoutAndCookieFlagsAreConfigured() {
        assertThat(environment.getProperty("server.servlet.session.timeout")).isEqualTo("15m");
        assertThat(environment.getProperty("server.servlet.session.cookie.http-only"))
                .isEqualTo("true");
        assertThat(environment.getProperty("server.servlet.session.cookie.same-site"))
                .isEqualTo("lax");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure"))
                .isEqualTo("true");
    }

    @Test
    void loginPageHasZeroExternalCdnsStrictHeadersAndHtmxConfig() throws Exception {
        MvcTestResult result = mockMvc.get().uri("/login").exchange();
        assertThat(result).hasStatusOk();
        assertThat(result)
                .headers()
                .hasValue("X-Frame-Options", "DENY")
                .hasValue("Content-Security-Policy", SecurityConfig.CSP_POLICY);

        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);
        JsoupAssertions.assertNoExternalCdnAssets(doc);
        assertThat(doc.select("meta[name=htmx-config]").attr("content"))
                .contains("includeIndicatorStyles")
                .contains("allowEval");
        assertThat(doc.select("a[href=/dev/login]")).isEmpty();
    }

    @Test
    void loginPageDisplaysSafeLocalizedBannersAndIgnoresUnknownErrorDetails() throws Exception {
        assertThat(mockMvc.get().uri("/login?error=missing_patient_context"))
                .hasStatusOk()
                .bodyText()
                .contains("We could not determine your patient chart");
        assertThat(mockMvc.get().uri("/login?error=access_denied"))
                .hasStatusOk()
                .bodyText()
                .contains("Sign-in was canceled before access was granted.");
        assertThat(mockMvc.get().uri("/login?error=session_expired"))
                .hasStatusOk()
                .bodyText()
                .contains("Your session expired for your security.");
        assertThat(mockMvc.get().uri("/login?loggedOut"))
                .hasStatusOk()
                .bodyText()
                .contains("You have been signed out safely.");

        MvcTestResult unknown =
                mockMvc.get().uri("/login?error=raw_secret_leak").exchange();
        assertThat(unknown).hasStatusOk();
        assertThat(unknown.getResponse().getContentAsString())
                .contains("We could not complete your sign-in.")
                .doesNotContain("raw_secret_leak");
    }

    @Test
    void externalAppJsConfiguresCsrfAndErrorSwaps() throws Exception {
        MvcTestResult result = mockMvc.get().uri("/js/app.js").exchange();
        assertThat(result).hasStatusOk();
        assertThat(result.getResponse().getContentAsString())
                .contains("htmx:configRequest")
                .contains("htmx:beforeSwap")
                .contains("403")
                .contains("422")
                .contains("shouldSwap = true");
    }

    @Test
    void unauthenticatedRequestsRedirectOrReturnHxRedirect() {
        assertThat(mockMvc.get().uri("/")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.get().uri("/patient")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.get().uri("/surgeon")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.get().uri("/navigator")).hasStatus3xxRedirection().hasRedirectedUrl("/login");

        assertThat(mockMvc.get().uri("/patient").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
    }

    @Test
    void oauth2RedirectIncludesAudAndPkceS256() {
        MvcTestResult result =
                mockMvc.get().uri("/oauth2/authorization/epic-patient").exchange();
        assertThat(result).hasStatus3xxRedirection();
        String location = result.getResponse().getRedirectedUrl();
        assertThat(location)
                .contains("/oauth2/authorize")
                .contains("aud=")
                .contains("code_challenge_method=S256")
                .contains("code_challenge=")
                .doesNotContain("offline_access");
    }

    @Test
    void threeNamespaceRbacEnforcesRolesAndRedirectsRoot() {
        SpineUserPrincipal patient = persistedPatientPrincipal("Elena Vance");
        SpineUserPrincipal surgeon = clinicianPrincipal(SpineUserPrincipal.ROLE_SURGEON, "Dr. Marcus Thorne");
        SpineUserPrincipal navigator = clinicianPrincipal(SpineUserPrincipal.ROLE_NAVIGATOR, "Spine Care Coordinator");

        assertThat(mockMvc.get().uri("/").with(oidcLogin().oidcUser(patient)))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.get().uri("/patient").with(oidcLogin().oidcUser(patient)))
                .hasStatusOk();
        assertThat(mockMvc.get().uri("/surgeon").with(oidcLogin().oidcUser(patient)))
                .hasStatus(403);
        assertThat(mockMvc.get().uri("/navigator").with(oidcLogin().oidcUser(patient)))
                .hasStatus(403);

        assertThat(mockMvc.get().uri("/").with(oidcLogin().oidcUser(surgeon)))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
        assertThat(mockMvc.get().uri("/surgeon").with(oidcLogin().oidcUser(surgeon)))
                .hasStatusOk();
        assertThat(mockMvc.get().uri("/patient").with(oidcLogin().oidcUser(surgeon)))
                .hasStatus(403);
        assertThat(mockMvc.get().uri("/navigator").with(oidcLogin().oidcUser(surgeon)))
                .hasStatus(403);

        assertThat(mockMvc.get().uri("/").with(oidcLogin().oidcUser(navigator)))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/navigator");
        assertThat(mockMvc.get().uri("/navigator").with(oidcLogin().oidcUser(navigator)))
                .hasStatusOk();
        assertThat(mockMvc.get().uri("/patient").with(oidcLogin().oidcUser(navigator)))
                .hasStatus(403);
        assertThat(mockMvc.get().uri("/surgeon").with(oidcLogin().oidcUser(navigator)))
                .hasStatus(403);
    }

    @Test
    void crossRoleAccessReturns403AndAuditsAndHtmxRetargetsGlobalAlert() {
        SpineUserPrincipal patient = persistedPatientPrincipal("Elena Vance");

        assertThat(mockMvc.get().uri("/surgeon").with(oidcLogin().oidcUser(patient)))
                .hasStatus(403);
        assertThat(mockMvc.get()
                        .uri("/navigator")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(patient)))
                .hasStatus(403)
                .headers()
                .hasValue("HX-Retarget", "#global-alert")
                .hasValue("HX-Reswap", "innerHTML");

        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.ACCESS_DENIED))
                .isNotEmpty();
    }

    @Test
    void patientHomeRendersDisplayNameAndCsrfLogoutInputWithoutLeakingTokens() throws Exception {
        SpineUserPrincipal patient = persistedPatientPrincipal("Elena Vance");
        MvcTestResult result = mockMvc.get()
                .uri("/patient")
                .with(oidcLogin().oidcUser(patient))
                .exchange();

        assertThat(result).hasStatusOk();
        String html = result.getResponse().getContentAsString();
        assertThat(html).contains("Elena Vance").doesNotContain("secret-raw-id-token");

        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("form[action=/logout] input[name=_csrf]")).isNotEmpty();
    }

    @Test
    void logoutRequiresCsrfAcceptsHeaderPurgesOAuthTokenAndAudits() {
        SpineUserPrincipal patient = persistedPatientPrincipal("Elena Vance");
        ClientRegistration registration =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(registration).isNotNull();

        OAuth2AuthenticationToken authToken =
                new OAuth2AuthenticationToken(patient, patient.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "secret-access-token",
                Instant.now(),
                Instant.now().plusSeconds(300));
        authorizedClientService.saveAuthorizedClient(
                new OAuth2AuthorizedClient(registration, patient.getName(), accessToken), authToken);

        assertThat(mockMvc.post()
                        .uri("/logout")
                        .with(oidcLogin().oidcUser(patient).clientRegistration(registration)))
                .hasStatus(403);
        OAuth2AuthorizedClient stillStored =
                authorizedClientService.loadAuthorizedClient(EpicOAuth2Config.EPIC_REGISTRATION_ID, patient.getName());
        assertThat(stillStored).isNotNull();

        assertThat(mockMvc.post()
                        .uri("/logout")
                        .with(csrf().asHeader())
                        .with(oidcLogin().oidcUser(patient).clientRegistration(registration)))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login?loggedOut");

        OAuth2AuthorizedClient afterLogout =
                authorizedClientService.loadAuthorizedClient(EpicOAuth2Config.EPIC_REGISTRATION_ID, patient.getName());
        assertThat(afterLogout).isNull();
        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.LOGOUT))
                .hasSize(1);
    }

    @Test
    void devLoginRoutesAreAbsentOutsideDevProfile() {
        assertThat(mockMvc.get().uri("/dev/login")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login");
    }

    private SpineUserPrincipal persistedPatientPrincipal(String name) {
        String fhirId = "fhir-test-" + UUID.randomUUID();
        PatientEntity patient = patientRepository.saveAndFlush(
                new PatientEntity(fhirId, "urn:oid:test", "MRN-" + UUID.randomUUID(), name));
        OidcIdToken idToken = OidcIdToken.withTokenValue("secret-raw-id-token")
                .subject("sub-patient-" + patient.getId())
                .claim("iss", WIRE_MOCK.baseUrl() + "/oauth2")
                .build();
        return SpineUserPrincipal.forEpicPatient(
                patient.getId(),
                fhirId,
                WIRE_MOCK.baseUrl() + "/oauth2",
                "sub-patient-" + patient.getId(),
                "Patient/" + fhirId,
                name,
                idToken,
                null,
                Map.of("sub", "sub-patient-" + patient.getId()));
    }

    private static SpineUserPrincipal clinicianPrincipal(String role, String name) {
        return SpineUserPrincipal.forMockPersona(null, null, "actor-" + role, role, name);
    }
}
