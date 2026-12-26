package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.EpicOAuth2Properties;
import edu.jefferson.spine.config.FhirProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;

/**
 * Unit tests verifying PKCE {@code S256}, mandatory {@code aud=}, read-only scopes (without
 * {@code offline_access}), Epic sandbox OIDC JWKS defaults, and confidential/public client
 * fallback.
 */
class SmartAuthorizationRequestResolverTest {

    private static final String EPIC_SANDBOX_JWKS_URI =
            "https://fhir.epic.com/interconnect-fhir-oauth/api/epic/2019/Security/Open/PublicKeys/530027/OIDC";

    @Test
    void appendsAudAndPkceS256ForConfidentialEpicClient() {
        EpicOAuth2Properties epicProps = new EpicOAuth2Properties(
                "client-123",
                "secret-456",
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/authorize",
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/token",
                EPIC_SANDBOX_JWKS_URI,
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2");
        EpicOAuth2Config config = new EpicOAuth2Config();
        ClientRegistrationRepository repo = config.clientRegistrationRepository(epicProps);
        ClientRegistration reg = repo.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);

        assertThat(reg).isNotNull();
        assertThat(reg.getClientAuthenticationMethod()).isEqualTo(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
        assertThat(reg.getProviderDetails().getJwkSetUri()).isEqualTo(EPIC_SANDBOX_JWKS_URI);
        assertThat(reg.getScopes())
                .contains(
                        "openid",
                        "fhirUser",
                        "launch/patient",
                        "patient/Patient.read",
                        "patient/Appointment.read",
                        "patient/Location.read",
                        "patient/Practitioner.read",
                        "patient/PractitionerRole.read",
                        "patient/ServiceRequest.read",
                        "patient/DiagnosticReport.read",
                        "patient/Procedure.read",
                        "patient/MedicationRequest.read",
                        "patient/Observation.read")
                .doesNotContain("offline_access", "patient/Condition.read");

        SmartAuthorizationRequestResolver resolver = new SmartAuthorizationRequestResolver(
                repo,
                new FhirProperties(
                        "https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4",
                        null,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10)));

        MockHttpServletRequest req =
                new MockHttpServletRequest("GET", "/oauth2/authorization/" + EpicOAuth2Config.EPIC_REGISTRATION_ID);
        req.setServletPath("/oauth2/authorization/" + EpicOAuth2Config.EPIC_REGISTRATION_ID);
        req.setScheme("http");
        req.setServerName("localhost");
        req.setServerPort(8085);

        OAuth2AuthorizationRequest authReq = resolver.resolve(req);
        assertThat(authReq).isNotNull();
        assertThat(authReq.getAdditionalParameters())
                .containsEntry("aud", "https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4")
                .containsEntry("code_challenge_method", "S256")
                .containsKey("code_challenge");
    }

    @Test
    void fallsBackToPublicPkceOnlyClientWhenSecretIsBlank() {
        EpicOAuth2Properties epicProps = new EpicOAuth2Properties(
                "public-client-123",
                "   ",
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/authorize",
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/token",
                EPIC_SANDBOX_JWKS_URI,
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2");
        ClientRegistrationRepository repo = new EpicOAuth2Config().clientRegistrationRepository(epicProps);
        ClientRegistration reg = repo.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);

        assertThat(reg).isNotNull();
        assertThat(reg.getClientAuthenticationMethod()).isEqualTo(ClientAuthenticationMethod.NONE);
    }

    @Test
    void defaultEpicPropertiesUseLiveSandboxOidcJwksUri() throws IOException {
        for (String resource : new String[] {"application.properties", "application-epic.properties"}) {
            Properties props = new Properties();
            try (InputStream in = new ClassPathResource(resource).getInputStream()) {
                props.load(in);
            }
            assertThat(props.getProperty("spine.epic.jwk-set-uri"))
                    .as("spine.epic.jwk-set-uri in %s", resource)
                    .isEqualTo("${SPINE_EPIC_JWK_SET_URI:" + EPIC_SANDBOX_JWKS_URI + "}");
        }
    }

    @Test
    void tokenRequestHeadersConverterDoesNotUrlEncodeBase64ClientSecret() {
        String clientId = "925f9f03-4de4-42df-99a9-3e6fabda40ce";
        String base64Secret = "abc+def/ghi==";
        EpicOAuth2Properties epicProps = new EpicOAuth2Properties(
                clientId,
                base64Secret,
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/authorize",
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2/token",
                EPIC_SANDBOX_JWKS_URI,
                "https://fhir.epic.com/interconnect-fhir-oauth/oauth2");
        ClientRegistration registration = new EpicOAuth2Config()
                .clientRegistrationRepository(epicProps)
                .findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(registration).isNotNull();

        OAuth2AuthorizationRequest authReq = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://fhir.epic.com/interconnect-fhir-oauth/oauth2/authorize")
                .clientId(clientId)
                .redirectUri("http://localhost:8085/login/oauth2/code/epic-patient")
                .state("state-1")
                .build();
        OAuth2AuthorizationResponse authRes = OAuth2AuthorizationResponse.success("code-1")
                .redirectUri("http://localhost:8085/login/oauth2/code/epic-patient")
                .state("state-1")
                .build();
        OAuth2AuthorizationCodeGrantRequest grantRequest = new OAuth2AuthorizationCodeGrantRequest(
                registration, new OAuth2AuthorizationExchange(authReq, authRes));

        HttpHeaders headers =
                EpicOAuth2Config.createEpicTokenRequestHeadersConverter().convert(grantRequest);
        assertThat(headers).isNotNull();
        String expectedBasic = "Basic "
                + Base64.getEncoder().encodeToString((clientId + ":" + base64Secret).getBytes(StandardCharsets.UTF_8));
        assertThat(headers.getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo(expectedBasic);
    }
}
