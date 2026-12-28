package edu.jefferson.spine.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies default {@code prod} deployment with {@code spine.demo.enabled=true} runs live Epic
 * SMART OAuth2 and all four demo personas side-by-side on the same server instance with strict
 * per-session FHIR gateway routing.
 */
class DemoModeEnabledTest extends AbstractWebIntegrationTest {

    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void loginLinksToDemoLoginAndDemoLoginShowsAllFourPersonas() throws Exception {
        MvcTestResult login = mockMvc.get().uri("/login").exchange();
        assertThat(login).hasStatusOk();
        Document loginDoc = JsoupAssertions.parseHtml(login.getResponse().getContentAsString());
        assertThat(loginDoc.select("a[href=/oauth2/authorization/epic-patient]"))
                .isNotEmpty();
        assertThat(loginDoc.select("a[href=/demo/login]")).isNotEmpty();
        assertThat(loginDoc.select("a[href=/dev/login]")).isEmpty();

        MvcTestResult demoLogin = mockMvc.get().uri("/demo/login").exchange();
        assertThat(demoLogin).hasStatusOk();
        String html = demoLogin.getResponse().getContentAsString();
        assertThat(html)
                .contains("Elena Vance")
                .contains("Jordan Ellis")
                .contains("Dr. Marcus Thorne")
                .contains("Spine Care Coordinator");
        Document demoDoc = JsoupAssertions.parseHtml(html);
        assertThat(demoDoc.select("form[action=/demo/session] input[name=_csrf]"))
                .hasSize(4);
    }

    @Test
    void allFourPersonasSignInWithCsrfPersistDistinctPatientsAndAuditDemoPersona() {
        assertThat(mockMvc.post().uri("/demo/session").param("persona", "patient"))
                .hasStatus(403);

        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient-unscheduled")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "navigator")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/navigator");

        List<AuditEventEntity> loginEvents =
                auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.LOGIN_SUCCESS);
        assertThat(loginEvents).hasSize(4);
        assertThat(loginEvents).allSatisfy(event -> {
            Map<String, Object> details = event.getDetails();
            assertThat(details).isNotNull().containsEntry("authMethod", "demo_persona");
        });

        List<PatientEntity> patients = patientRepository.findAll();
        assertThat(patients).hasSize(2);
        assertThat(patients)
                .extracting(PatientEntity::getFhirPatientId)
                .containsExactlyInAnyOrder(
                        MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID,
                        MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID);
        assertThat(patients)
                .extracting(PatientEntity::getMrnValue)
                .containsExactlyInAnyOrder(
                        MockFhirPatientGateway.MOCK_PATIENT_MRN, MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_MRN);
    }

    @Test
    void legacyDevRoutesAreUnmapped() {
        assertThat(mockMvc.get().uri("/dev/login")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login");
    }

    @Test
    void sameServerRoutesEpicToWireMockAndDemoPersonasToSeededMockData() throws Exception {
        // 1. Live Epic session routes to WireMock (FhirDataSource.EPIC)
        SpineUserPrincipal epicPatient = persistedEpicPatient("Elena Epic");
        Cookie epicCookie = persistEpicSessionCookie(
                epicPatient, "epic-live-token", Instant.now().plusSeconds(600));
        stubEpicOutpatientFixtures();

        MvcTestResult epicShell =
                mockMvc.get().uri("/patient").cookie(epicCookie).exchange();
        assertThat(epicShell).hasStatusOk();
        Document epicShellDoc =
                JsoupAssertions.parseHtml(epicShell.getResponse().getContentAsString());
        assertThat(epicShellDoc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");
        assertThat(epicShellDoc.select("[data-demo-phase-switcher]")).hasSize(1);

        MvcTestResult epicFragment = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(epicCookie)
                .exchange();
        assertThat(epicFragment).hasStatusOk();
        Document epicDoc = JsoupAssertions.parseHtml(epicFragment.getResponse().getContentAsString());
        assertThat(epicDoc.select("[data-visit-card]")).hasSize(3);
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(epicPatient.fhirPatientId()))
                .withQueryParam("service-category", equalTo("appointment")));

        // 2. Demo sessions on the exact same running server make zero WireMock calls
        WIRE_MOCK.resetAll();

        MvcTestResult elenaLogin = mockMvc.post()
                .uri("/demo/session")
                .param("persona", "patient")
                .with(csrf())
                .exchange();
        assertThat(elenaLogin).hasStatus3xxRedirection().hasRedirectedUrl("/patient");
        Cookie elenaSessionCookie = elenaLogin.getResponse().getCookie("JSESSIONID");
        assertThat(elenaSessionCookie).isNotNull();

        MvcTestResult elenaShell =
                mockMvc.get().uri("/patient").cookie(elenaSessionCookie).exchange();
        assertThat(elenaShell).hasStatusOk();
        Document shellDoc = JsoupAssertions.parseHtml(elenaShell.getResponse().getContentAsString());
        assertThat(shellDoc.select("[data-sync-pill]").text()).isEqualTo("Demo Mode");
        assertThat(shellDoc.select("[data-demo-phase-switcher]")).hasSize(1);
        assertThat(shellDoc.select("[data-demo-phase-switcher]").text())
                .contains("Outpatient")
                .contains("Pre-Op")
                .contains("Post-Op")
                .contains("Soon")
                .doesNotContainIgnoringCase("surgery");
        assertThat(shellDoc.select("[data-coming-soon-card]")).hasSize(3);

        MvcTestResult elenaFragment = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(elenaSessionCookie)
                .exchange();
        assertThat(elenaFragment).hasStatusOk();
        String elenaHtml = elenaFragment.getResponse().getContentAsString();
        Document elenaDoc = JsoupAssertions.parseHtml(elenaHtml);
        assertThat(elenaDoc.select("#patient-status-banner").attr("hx-swap-oob"))
                .isEqualTo("true");
        assertThat(elenaDoc.select("[data-visit-card]")).hasSize(2);
        assertThat(elenaHtml)
                .contains("Visit Scheduled")
                .contains("Dr. Marcus Thorne, MD")
                .contains("Maya Patel, PA-C")
                .contains("111 S. 11th St, Suite 400, Philadelphia, PA 19107")
                .contains("Open in Maps")
                .contains("Video / Telehealth Visit")
                .contains("PreCheck-In available in MyChart")
                .doesNotContainIgnoringCase("surgery");

        MvcTestResult jordanLogin = mockMvc.post()
                .uri("/demo/session")
                .param("persona", "patient-unscheduled")
                .with(csrf())
                .exchange();
        assertThat(jordanLogin).hasStatus3xxRedirection().hasRedirectedUrl("/patient");
        Cookie jordanSessionCookie = jordanLogin.getResponse().getCookie("JSESSIONID");
        assertThat(jordanSessionCookie).isNotNull();

        MvcTestResult jordanFragment = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(jordanSessionCookie)
                .exchange();
        assertThat(jordanFragment).hasStatusOk();
        String jordanHtml = jordanFragment.getResponse().getContentAsString();
        Document jordanDoc = JsoupAssertions.parseHtml(jordanHtml);
        assertThat(jordanDoc.select("#patient-status-banner").attr("hx-swap-oob"))
                .isEqualTo("true");
        assertThat(jordanDoc.select("[data-visit-card]")).isEmpty();
        assertThat(jordanDoc.select("[data-referral-card]")).hasSize(1);
        assertThat(jordanHtml)
                .contains("Ready to Schedule")
                .contains("Active Spine Referral on File")
                .contains("Call to Schedule")
                .contains("1-800-JEFF-NOW")
                .contains("tel:18005333669")
                .doesNotContainIgnoringCase("surgery");

        WIRE_MOCK.verify(0, anyRequestedFor(anyUrl()));
    }

    private void stubEpicOutpatientFixtures() throws IOException {
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Practitioner/prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-patel"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/api/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-epic-" + UUID.randomUUID();
        PatientEntity entity = patientRepository.saveAndFlush(
                new PatientEntity(fhirId, "urn:oid:test", "MRN-" + UUID.randomUUID(), name));
        OidcIdToken idToken = OidcIdToken.withTokenValue("secret-raw-id-token")
                .subject("sub-" + entity.getId())
                .claim("iss", WIRE_MOCK.baseUrl() + "/oauth2")
                .build();
        return SpineUserPrincipal.forEpicPatient(
                entity.getId(),
                fhirId,
                WIRE_MOCK.baseUrl() + "/oauth2",
                "sub-" + entity.getId(),
                "Patient/" + fhirId,
                name,
                idToken,
                null,
                Map.of("sub", "sub-" + entity.getId()));
    }

    private Cookie persistEpicSessionCookie(SpineUserPrincipal patient, String tokenValue, Instant expiresAt) {
        ClientRegistration reg =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(reg).isNotNull();
        OAuth2AuthenticationToken authToken =
                new OAuth2AuthenticationToken(patient, patient.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, tokenValue, expiresAt.minusSeconds(300), expiresAt);
        Map<String, OAuth2AuthorizedClient> authorizedClients = new HashMap<>();
        authorizedClients.put(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, new OAuth2AuthorizedClient(reg, patient.getName(), accessToken));

        String sessionId = saveSession(sessionRepository, authToken, authorizedClients);
        return new Cookie("JSESSIONID", Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8)));
    }

    private static <S extends Session> String saveSession(
            SessionRepository<S> repository,
            OAuth2AuthenticationToken authToken,
            Map<String, OAuth2AuthorizedClient> authorizedClients) {
        S session = repository.createSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authToken));
        session.setAttribute(AUTHORIZED_CLIENTS_ATTR, authorizedClients);
        repository.save(session);
        return session.getId();
    }

    private static String loadFixture(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
