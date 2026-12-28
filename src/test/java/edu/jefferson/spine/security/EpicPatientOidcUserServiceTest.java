package edu.jefferson.spine.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Integration tests for {@link EpicPatientOidcUserService} and {@link EpicAuthFailureHandler},
 * including MyChart proxy separation and missing {@code "patient"} claim handling.
 */
class EpicPatientOidcUserServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private PatientIdentityService patientIdentityService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private EpicAuthFailureHandler failureHandler;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Test
    void rejectsMissingTopLevelPatientClaimAndAuditsSafeFailureCode() throws IOException {
        OidcIdToken idToken = buildIdToken("proxy-spouse-sub", "RelatedPerson/spouse-1");
        OidcUserRequest req = buildUserRequest(idToken, Map.of());
        EpicPatientOidcUserService service = new EpicPatientOidcUserService(
                r -> new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), idToken),
                patientIdentityService);

        assertThatThrownBy(() -> service.loadUser(req))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class, ex -> {
                    assertThat(ex.getError().getErrorCode()).isEqualTo("missing_patient_context");
                    try {
                        MockHttpServletResponse res = new MockHttpServletResponse();
                        failureHandler.onAuthenticationFailure(new MockHttpServletRequest(), res, ex);
                        assertThat(res.getRedirectedUrl()).isEqualTo("/login?error=missing_patient_context");
                    } catch (IOException io) {
                        throw new AssertionError(io);
                    }
                });

        assertThat(patientRepository.count()).isZero();
        assertThat(auditEventRepository.findAll())
                .singleElement()
                .satisfies(ev -> assertThat(ev.getEventType()).isEqualTo(AuditEventType.LOGIN_FAILURE));
    }

    @Test
    void proxyLoginKeysSessionOnPatientClaimAndKeepsActorSeparateInAudit() throws IOException {
        String body = new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        WIRE_MOCK.stubFor(get(urlEqualTo("/epic/FHIR/R4/Patient/e0w0LEDCYOpLIy6rL5G5kQ3"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(body)));

        OidcIdToken idToken = buildIdToken("proxy-spouse-sub", "RelatedPerson/spouse-99");
        OidcUserRequest req = buildUserRequest(idToken, Map.of("patient", "e0w0LEDCYOpLIy6rL5G5kQ3"));
        EpicPatientOidcUserService service = new EpicPatientOidcUserService(
                r -> new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), idToken),
                patientIdentityService);

        OidcUser loaded = service.loadUser(req);

        assertThat(loaded).isInstanceOf(SpineUserPrincipal.class);
        SpineUserPrincipal principal = (SpineUserPrincipal) loaded;
        PatientEntity patient =
                patientRepository.findByFhirPatientId("e0w0LEDCYOpLIy6rL5G5kQ3").orElseThrow();
        assertThat(principal.patientUuid()).isEqualTo(patient.getId());
        assertThat(principal.actorSubject()).isEqualTo("proxy-spouse-sub");
        assertThat(principal.actorFhirUser()).isEqualTo("RelatedPerson/spouse-99");
        assertThat(principal.role()).isEqualTo(SpineUserPrincipal.ROLE_PATIENT);

        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.PATIENT_PROVISIONED))
                .singleElement()
                .satisfies((AuditEventEntity ev) -> {
                    assertThat(ev.getPatientId()).isEqualTo(patient.getId());
                    assertThat(ev.getActorSubject()).isEqualTo("proxy-spouse-sub");
                    assertThat(ev.getActorFhirUser()).isEqualTo("RelatedPerson/spouse-99");
                });
    }

    @Test
    void failureHandlerMapsUnknownErrorsToSafeCodeWithoutLeakingDetails() throws IOException {
        MockHttpServletResponse res = new MockHttpServletResponse();
        failureHandler.onAuthenticationFailure(
                new MockHttpServletRequest(),
                res,
                new OAuth2AuthenticationException(new OAuth2Error("server_error", "secret-token-leaked", null)));

        assertThat(res.getRedirectedUrl()).isEqualTo("/login?error=auth_failed");
        assertThat(res.getRedirectedUrl()).doesNotContain("secret-token-leaked");
    }

    private OidcIdToken buildIdToken(String subject, String fhirUser) {
        return new OidcIdToken(
                "raw-id-token-value",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of(
                        "iss", WIRE_MOCK.baseUrl() + "/oauth2",
                        "sub", subject,
                        "fhirUser", fhirUser));
    }

    private OidcUserRequest buildUserRequest(OidcIdToken idToken, Map<String, Object> additionalParams) {
        ClientRegistration registration =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(registration).isNotNull();
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                "secret-access-token",
                Instant.now(),
                Instant.now().plusSeconds(3600));
        return new OidcUserRequest(registration, accessToken, idToken, additionalParams);
    }
}
