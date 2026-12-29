package edu.jefferson.spine.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.SecurityConfig;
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
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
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
 * End-to-end request and WireMock integration tests for the mobile-first patient outpatient shell,
 * PostgreSQL-backed Spring Session JDBC storage, and RESTful {@code GET /patient/spine-visits}
 * resource (HTMX fragment + OOB status banner and full-page progressive enhancement) under default
 * {@code prod} configuration with {@code spine.demo.enabled=true}.
 */
class PatientOutpatientRequestTest extends AbstractWebIntegrationTest {

    private static final Pattern STANDALONE_SURGERY = Pattern.compile("\\bsurgery\\b", Pattern.CASE_INSENSITIVE);
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void prodPatientShellRendersImmediatelyWithDemoSwitcherAndWithoutCdnsInlineScriptsOrFhirCalls() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "valid-epic-token", Instant.now().plusSeconds(600));

        MvcTestResult result =
                mockMvc.get().uri("/patient").cookie(session.cookie()).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result)
                .headers()
                .hasValue("X-Frame-Options", "DENY")
                .hasValue("Content-Security-Policy", SecurityConfig.CSP_POLICY);

        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);
        JsoupAssertions.assertNoExternalCdnAssets(doc);

        assertThat(html).contains("Elena Vance").doesNotContain("valid-epic-token");
        assertThat(doc.select("body > div > header").text()).doesNotContainIgnoringCase("surgery");
        assertThat(doc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");
        assertThat(doc.select("[data-demo-phase-switcher]")).hasSize(1);
        assertThat(doc.select("[data-demo-phase-switcher]").text())
                .contains("Outpatient")
                .contains("Pre-Op")
                .contains("Post-Op")
                .contains("Soon")
                .doesNotContainIgnoringCase("surgery");
        assertThat(doc.select("#patient-status-banner")).hasSize(1);
        assertThat(doc.select("#spine-visits").attr("hx-get")).isEqualTo("/patient/spine-visits");
        assertThat(doc.select("#spine-visits").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("#pt-summary").attr("hx-get")).isEqualTo("/patient/physical-therapy/summary");
        assertThat(doc.select("#pt-summary").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("#pain-management-summary").attr("hx-get")).isEqualTo("/patient/pain-management/summary");
        assertThat(doc.select("#pain-management-summary").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("a[href=/patient/pain-management]")).isNotEmpty();
        assertThat(doc.select("a[href=/patient/spine-visits]")).isNotEmpty();
        assertThat(doc.select("header button[hx-get]")).isEmpty();
        assertThat(doc.select("#spine-visits-refresh-indicator")).isEmpty();
        assertThat(doc.select("[data-coming-soon-card]")).hasSize(1);
        assertThat(doc.select("[data-coming-soon-card=physical-therapy]")).isEmpty();
        assertThat(doc.select("[data-coming-soon-card=pain-management]")).isEmpty();
        assertThat(doc.select("[data-coming-soon-card=symptom-mapper]")).hasSize(1);
        assertThat(doc.select("[data-coming-soon-section]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(doc.select("form[action=/logout] input[name=_csrf]")).isNotEmpty();
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(html).doesNotContain("font-mono");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> "Bearer valid-epic-token".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void unauthenticatedHtmxFragmentReturns401WithHxRedirect() {
        assertThat(mockMvc.get().uri("/patient/spine-visits").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
    }

    @Test
    void directNonHtmxSpineVisitsRequestRendersFullProgressivelyEnhancedPage() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "epic-token-full", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-patel"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/spine-visits")
                .cookie(session.cookie())
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result)
                .headers()
                .hasValue("X-Frame-Options", "DENY")
                .hasValue("Content-Security-Policy", SecurityConfig.CSP_POLICY);

        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);
        JsoupAssertions.assertNoExternalCdnAssets(doc);

        assertThat(html).containsIgnoringCase("<!DOCTYPE html>");
        assertThat(doc.select("#patient-status-banner")).hasSize(1);
        assertThat(doc.select("#patient-status-banner").hasAttr("hx-swap-oob")).isFalse();
        assertThat(doc.select("[data-visit-card]")).hasSize(3);
        assertThat(doc.select("#pt-summary").attr("hx-get")).isEqualTo("/patient/physical-therapy/summary");
        assertThat(doc.select("#pt-summary").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("#pain-management-summary").attr("hx-get")).isEqualTo("/patient/pain-management/summary");
        assertThat(doc.select("#pain-management-summary").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("[data-coming-soon-card]")).hasSize(1);
        assertThat(doc.select("[data-coming-soon-card=physical-therapy]")).isEmpty();
        assertThat(doc.select("[data-coming-soon-card=pain-management]")).isEmpty();
        assertThat(doc.select("[data-coming-soon-card=symptom-mapper]")).hasSize(1);
        assertThat(doc.select("header button[hx-get]")).isEmpty();
        assertThat(doc.select("#spine-visits-refresh-indicator")).isEmpty();
        assertThat(doc.select("body > div > header").text()).doesNotContainIgnoringCase("surgery");
        assertThat(doc.select("[data-status-banner]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(doc.select("[data-coming-soon-section]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(html).doesNotContainPattern(STANDALONE_SURGERY).doesNotContain("font-mono");
    }

    @Test
    void missingOrExpiredEpicTokenTriggers401HxRedirectAndInvalidatesSession() {
        SpineUserPrincipal missingTokenPatient = persistedEpicPatient("Elena Vance");
        ClientRegistration reg = registration();

        assertThat(mockMvc.get()
                        .uri("/patient/spine-visits")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(missingTokenPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        SpineUserPrincipal expiredPatient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession expiredSession = persistEpicSession(
                expiredPatient, "expired-epic-token", Instant.now().minusSeconds(60));

        assertThat(mockMvc.get()
                        .uri("/patient/spine-visits")
                        .header("HX-Request", "true")
                        .cookie(expiredSession.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        assertThat(sessionRepository.findById(expiredSession.sessionId())).isNull();
    }

    @Test
    void upstream401InStage2PurgesTokenAndEmitsHxRedirect() throws IOException {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "epic-token-401", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .willReturn(aResponse().withStatus(401)));

        assertThat(mockMvc.get()
                        .uri("/patient/spine-visits")
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        assertThat(sessionRepository.findById(session.sessionId())).isNull();
    }

    @Test
    void primaryOutageRendersCalmInlineRetryBannerWithoutLeakingDetails() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "secret-token-xyz", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(500).withBody("INTERNAL_RAW_STACK_TRACE")));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();

        assertThat(result).hasStatusOk();
        String html = result.getResponse().getContentAsString();
        Document errorDoc = JsoupAssertions.parseHtml(html);
        assertThat(errorDoc.select("#patient-status-banner").attr("hx-swap-oob"))
                .isEqualTo("true");
        assertThat(errorDoc.select("button[hx-get=/patient/spine-visits][hx-target=#spine-visits]"))
                .hasSize(1);
        assertThat(html)
                .contains("We could not load your schedule right now")
                .contains("Try Again")
                .doesNotContain("INTERNAL_RAW_STACK_TRACE")
                .doesNotContain("secret-token-xyz")
                .doesNotContain("Exception");
    }

    @Test
    void endToEndWireMockScheduledVisitsIgnoresClientPatientIdAndOmitsSurgeryCopy() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "epic-token-ok", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-patel"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/spine-visits")
                .param("patientId", "attacker-supplied-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();

        assertThat(result).hasStatusOk();
        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);

        assertThat(doc.select("#patient-status-banner").attr("hx-swap-oob")).isEqualTo("true");
        assertThat(doc.select("[data-visit-card]")).hasSize(3);
        assertThat(doc.select("[data-status-banner]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(html)
                .contains("Visit Scheduled")
                .contains("Dr. Marcus Thorne, MD")
                .contains("Maya Patel, PA-C")
                .contains("111 S. 11th St, Suite 400, Philadelphia, PA 19107")
                .contains("215-955-7000")
                .contains("Open in Maps")
                .contains("Video / Telehealth Visit")
                .contains("PreCheck-In available in MyChart")
                .doesNotContainPattern(STANDALONE_SURGERY)
                .doesNotContain("attacker-supplied-other-patient");

        // Verified strictly against session principal's fhirPatientId, ignoring query param
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                .withQueryParam("service-category", equalTo("appointment")));
    }

    @Test
    void endToEndWireMockUnscheduledReferralAndEmptyStateAndSpineSurgeryBanner() throws Exception {
        // 1. Unscheduled active referral (ignores newer PT referral)
        SpineUserPrincipal referralPatient = persistedEpicPatient("Jordan Ellis");
        PersistedEpicSession session = persistEpicSession(
                referralPatient, "epic-token-ref", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .willReturn(jsonOk(loadFixture("fhir/service-requests-bundle.json"))));

        MvcTestResult refResult = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(refResult).hasStatusOk();
        String refHtml = refResult.getResponse().getContentAsString();
        Document refDoc = JsoupAssertions.parseHtml(refHtml);
        assertThat(refDoc.select("#patient-status-banner").attr("hx-swap-oob")).isEqualTo("true");
        assertThat(refDoc.select("[data-status-banner]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(refHtml)
                .contains("Ready to Schedule")
                .contains("Neurosurgery Spine Consultation")
                .contains("Dr. Hannah Lee, MD")
                .contains("Call to Schedule")
                .contains("1-800-JEFF-NOW")
                .doesNotContain("Moss-Magee")
                .doesNotContainPattern(STANDALONE_SURGERY);

        // 2. Empty state (no visits, no referrals)
        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult emptyResult = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(emptyResult).hasStatusOk();
        assertThat(emptyResult.getResponse().getContentAsString())
                .contains("Outpatient Care")
                .contains("You have no upcoming spine visits scheduled.")
                .contains("Call to Schedule")
                .contains("1-800-JEFF-NOW")
                .doesNotContainIgnoringCase("surgery");

        // 3. Scheduled spine surgery triggers Surgery Scheduled banner (cataract ignored)
        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-surgery-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-eye"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-eye"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult surgResult = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(surgResult).hasStatusOk();
        assertThat(surgResult.getResponse().getContentAsString())
                .contains("Surgery Scheduled")
                .contains("Your spine surgery is scheduled for February 10.");
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-outpatient-" + UUID.randomUUID();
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

    private ClientRegistration registration() {
        ClientRegistration reg =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(reg).isNotNull();
        return reg;
    }

    private PersistedEpicSession persistEpicSession(SpineUserPrincipal patient, String tokenValue, Instant expiresAt) {
        ClientRegistration reg = registration();
        OAuth2AuthenticationToken authToken =
                new OAuth2AuthenticationToken(patient, patient.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, tokenValue, expiresAt.minusSeconds(300), expiresAt);
        Map<String, OAuth2AuthorizedClient> authorizedClients = new HashMap<>();
        authorizedClients.put(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, new OAuth2AuthorizedClient(reg, patient.getName(), accessToken));

        String sessionId = saveSession(sessionRepository, authToken, authorizedClients);

        Cookie cookie = new Cookie(
                "JSESSIONID", Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8)));
        return new PersistedEpicSession(sessionId, cookie);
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

    private record PersistedEpicSession(String sessionId, Cookie cookie) {}

    private static String emptyBundle() {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}";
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
