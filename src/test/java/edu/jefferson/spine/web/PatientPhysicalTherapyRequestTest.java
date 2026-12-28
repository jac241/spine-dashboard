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
import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
 * End-to-end request and WireMock integration tests for the read-only Physical Therapy endpoints:
 * {@code GET /patient/physical-therapy/summary} and {@code GET /patient/physical-therapy/sessions}
 * (instant shell, full fragment, stateless pagination, 4 PT states, disabled preview controls,
 * typography alignment, CSP safety, and session/token error handling).
 */
class PatientPhysicalTherapyRequestTest extends AbstractWebIntegrationTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void unauthenticatedHtmxReturns401AndNonHtmxSummaryRedirectsToPatient() {
        assertThat(mockMvc.get().uri("/patient/physical-therapy/summary").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get().uri("/patient/physical-therapy/sessions").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");

        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pt-redirect-tok", Instant.now().plusSeconds(600));
        assertThat(mockMvc.get().uri("/patient/physical-therapy/summary").cookie(session.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> "Bearer pt-redirect-tok".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void sessionsShellRendersContextualHeaderWithoutSwitcherRefreshOrFhirCalls() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pt-shell-tok", Instant.now().plusSeconds(600));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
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

        assertThat(doc.select("a[data-back-link]").attr("href")).isEqualTo("/patient");
        assertThat(doc.select("body > div > header h1").text()).isEqualTo("Physical Therapy");
        assertThat(doc.select("body > div > header").text()).contains("Elena Vance");
        assertThat(doc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");
        assertThat(doc.select("form[action=/logout] input[name=_csrf]")).isNotEmpty();
        assertThat(doc.select("[data-demo-phase-switcher]")).isEmpty();
        assertThat(doc.select("#spine-visits-refresh-indicator")).isEmpty();
        assertThat(doc.select("header button[hx-get]")).isEmpty();
        assertThat(doc.select("#pt-sessions").attr("hx-get")).isEqualTo("/patient/physical-therapy/sessions");
        assertThat(doc.select("#pt-sessions").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("[data-pt-skeleton]")).hasSize(1);
        assertNoInlineScriptsOrHandlers(doc);
        assertThat(html).doesNotContain("font-mono");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> "Bearer pt-shell-tok".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void upcomingAndCompletedStateSupportsPaginationDisabledControlsAndIgnoresPatientId() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pt-elena-tok", Instant.now().plusSeconds(600));
        stubElenaPtFixtures();

        // Summary card
        MvcTestResult summaryRes = mockMvc.get()
                .uri("/patient/physical-therapy/summary")
                .param("patientId", "attacker-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(summaryRes).hasStatusOk();
        String summaryHtml = summaryRes.getResponse().getContentAsString();
        Document summaryDoc = JsoupAssertions.parseHtml(summaryHtml);
        assertThat(summaryDoc.select("[data-pt-summary-card]").attr("data-pt-status"))
                .isEqualTo("UPCOMING_AND_COMPLETED");
        assertThat(summaryDoc.select("a[href=/patient/physical-therapy/sessions]"))
                .hasSize(1);
        assertThat(summaryHtml)
                .contains("Scheduled")
                .contains("12")
                .contains("Moss-Magee Spine PT")
                .doesNotContain("+35%")
                .doesNotContain("+40%")
                .doesNotContain("% better")
                .doesNotContain("font-mono")
                .doesNotContain("attacker-other-patient");
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                .withQueryParam("service-category", equalTo("appointment"))
                .withQueryParam("status", equalTo("booked,arrived,checked-in,fulfilled")));

        // Full fragment (page 1: Visits 12..8, 7 remaining)
        MvcTestResult page1Res = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .param("patientId", "attacker-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(page1Res).hasStatusOk();
        String page1Html = page1Res.getResponse().getContentAsString();
        Document page1Doc = JsoupAssertions.parseHtml(page1Html);
        assertNoInlineScriptsOrHandlers(page1Doc);
        assertThat(page1Doc.select("[data-pt-upcoming-card]")).hasSize(2);
        assertThat(page1Doc.select("[data-pt-completed-card]"))
                .extracting(el -> el.attr("data-visit-number"))
                .containsExactly("12", "11", "10", "9", "8");
        assertThat(page1Doc.select("[data-pt-show-more]").text()).contains("Show More (7 remaining)");
        assertThat(page1Doc.select("[data-pt-show-more]").attr("hx-get"))
                .isEqualTo("/patient/physical-therapy/sessions?completed=true&page=2");

        // Disabled preview controls & zero fabricated percentages
        assertThat(page1Doc.select("[data-pt-log-cta]").hasAttr("disabled")).isTrue();
        Element form = page1Doc.selectFirst("[data-pt-log-form]");
        assertThat(form).isNotNull();
        assertThat(form.text()).contains("Coming Soon").contains("Logging outside PT sessions");
        for (Element control : form.select("input, select, button")) {
            assertThat(control.hasAttr("disabled"))
                    .as("Form control %s must be disabled", control.tagName())
                    .isTrue();
        }
        for (Element input : form.select("input[type=text], input[type=date]")) {
            assertThat(input.attr("value")).isEmpty();
        }
        for (Element slider : page1Doc.select("input[type=range]")) {
            assertThat(slider.hasAttr("disabled")).isTrue();
            assertThat(slider.hasAttr("value")).isFalse();
        }
        assertThat(page1Html)
                .contains("Not yet rated")
                .contains("Epic Synced")
                .doesNotContain("+35%")
                .doesNotContain("+40%")
                .doesNotContain("45%")
                .doesNotContain("% better")
                .doesNotContain("font-mono");

        // Page 2: Visits 7..3, 2 remaining
        MvcTestResult page2Res = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .param("completed", "true")
                .param("page", "2")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(page2Res).hasStatusOk();
        Document page2Doc = JsoupAssertions.parseHtml(page2Res.getResponse().getContentAsString());
        assertThat(page2Doc.select("[data-pt-completed-card]"))
                .extracting(el -> el.attr("data-visit-number"))
                .containsExactly("7", "6", "5", "4", "3");
        assertThat(page2Doc.select("[data-pt-show-more]").text()).contains("Show More (2 remaining)");

        // Page 3: Visits 2..1, final page (no Show More button)
        MvcTestResult page3Res = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .param("completed", "true")
                .param("page", "3")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(page3Res).hasStatusOk();
        Document page3Doc = JsoupAssertions.parseHtml(page3Res.getResponse().getContentAsString());
        assertThat(page3Doc.select("[data-pt-completed-card]"))
                .extracting(el -> el.attr("data-visit-number"))
                .containsExactly("2", "1");
        assertThat(page3Doc.select("[data-pt-show-more]")).isEmpty();
    }

    @Test
    void rendersUpcomingOnlyReferralActiveAndNoRecordsStates() throws Exception {
        // 1. UPCOMING_ONLY (Robert Chen) -> "No completed PT sessions yet", NOT "No Epic PT Records Found"
        SpineUserPrincipal robert = persistedEpicPatient("Robert Chen");
        PersistedEpicSession robertSession =
                persistEpicSession(robert, "pt-robert-tok", Instant.now().plusSeconds(600));
        LocalDate base = LocalDate.now(CLINIC_ZONE);
        String upcomingStart = ZonedDateTime.of(base.plusDays(10), LocalTime.of(11, 0), CLINIC_ZONE)
                .toInstant()
                .toString();
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "resource": {
                                "resourceType": "Appointment",
                                "id": "mock-appt-robert-pt",
                                "status": "booked",
                                "serviceCategory": [{"coding": [{"system": "http://terminology.hl7.org/CodeSystem/service-category", "code": "appointment"}]}],
                                "serviceType": [{"text": "Physical Therapy"}],
                                "specialty": [{"text": "Physical Therapy"}],
                                "description": "Moss-Magee Spine PT session",
                                "start": "%s",
                                "participant": [
                                  {"actor": {"reference": "Patient/%s"}, "status": "accepted"},
                                  {"actor": {"reference": "Practitioner/mock-prac-rivera", "display": "Alex Rivera, PT, DPT"}, "status": "accepted"},
                                  {"actor": {"reference": "Location/mock-loc-pt", "display": "Moss-Magee Spine PT"}, "status": "accepted"}
                                ]
                              }
                            }
                          ]
                        }
                        """.formatted(upcomingStart, robert.fhirPatientId()))));
        stubPtPractitionerAndLocations();

        MvcTestResult robertRes = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(robertSession.cookie())
                .exchange();
        assertThat(robertRes).hasStatusOk();
        String robertHtml = robertRes.getResponse().getContentAsString();
        assertThat(robertHtml).contains("No completed PT sessions yet").doesNotContain("No Epic PT Records Found");

        // 2. REFERRAL_ACTIVE (Jordan Ellis)
        WIRE_MOCK.resetAll();
        SpineUserPrincipal jordan = persistedEpicPatient("Jordan Ellis");
        PersistedEpicSession jordanSession =
                persistEpicSession(jordan, "pt-jordan-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "resource": {
                                "resourceType": "ServiceRequest",
                                "id": "mock-ref-jordan-pt",
                                "status": "active",
                                "intent": "order",
                                "subject": {"reference": "Patient/%s"},
                                "authoredOn": "2026-12-20T14:00:00Z",
                                "category": [{"text": "Physical Therapy"}],
                                "code": {"text": "Moss-Magee Spine PT Evaluation"},
                                "requester": {"display": "Dr. Hannah Lee, MD"},
                                "performer": [{"display": "Moss-Magee Spine PT"}]
                              }
                            }
                          ]
                        }
                        """.formatted(jordan.fhirPatientId()))));

        MvcTestResult jordanSummary = mockMvc.get()
                .uri("/patient/physical-therapy/summary")
                .header("HX-Request", "true")
                .cookie(jordanSession.cookie())
                .exchange();
        assertThat(jordanSummary).hasStatusOk();
        assertThat(jordanSummary.getResponse().getContentAsString())
                .contains("Ready to Schedule")
                .contains("Call to Schedule")
                .contains("tel:18005333669")
                .contains("/patient/physical-therapy/sessions");

        MvcTestResult jordanSessions = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(jordanSession.cookie())
                .exchange();
        assertThat(jordanSessions).hasStatusOk();
        assertThat(jordanSessions.getResponse().getContentAsString())
                .contains("Ready to Schedule")
                .contains("Moss-Magee Spine PT Evaluation")
                .contains("Dr. Hannah Lee, MD")
                .contains("Call to Schedule")
                .contains("1-800-JEFF-NOW");

        // 3. NO_RECORDS (Maya Brooks)
        WIRE_MOCK.resetAll();
        SpineUserPrincipal maya = persistedEpicPatient("Maya Brooks");
        PersistedEpicSession mayaSession =
                persistEpicSession(maya, "pt-maya-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult mayaSessions = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .exchange();
        assertThat(mayaSessions).hasStatusOk();
        assertThat(mayaSessions.getResponse().getContentAsString())
                .contains("Not Scheduled")
                .contains("No Epic PT Records Found")
                .contains("Manual logging for outside PT sessions is coming soon.");
    }

    @Test
    void handles401SessionInvalidationAnd500RetryBanners() throws Exception {
        SpineUserPrincipal missingTokPatient = persistedEpicPatient("Elena Vance");
        ClientRegistration reg = registration();
        assertThat(mockMvc.get()
                        .uri("/patient/physical-therapy/summary")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(missingTokPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        SpineUserPrincipal patient401 = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session401 =
                persistEpicSession(patient401, "pt-401-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(401)));

        assertThat(mockMvc.get()
                        .uri("/patient/physical-therapy/sessions")
                        .header("HX-Request", "true")
                        .cookie(session401.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(session401.sessionId())).isNull();

        WIRE_MOCK.resetAll();
        SpineUserPrincipal patient500 = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session500 =
                persistEpicSession(patient500, "pt-500-secret", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(500).withBody("RAW_INTERNAL_FAILURE")));

        MvcTestResult summaryErr = mockMvc.get()
                .uri("/patient/physical-therapy/summary")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(summaryErr).hasStatusOk();
        assertThat(summaryErr.getResponse().getContentAsString())
                .contains("Try Again")
                .doesNotContain("RAW_INTERNAL_FAILURE")
                .doesNotContain("pt-500-secret");

        MvcTestResult pageErr = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .param("completed", "true")
                .param("page", "2")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(pageErr).hasStatusOk();
        String pageErrHtml = pageErr.getResponse().getContentAsString();
        Document pageErrDoc = JsoupAssertions.parseHtml(pageErrHtml);
        assertThat(pageErrDoc.select("button[hx-get]").attr("hx-get"))
                .isEqualTo("/patient/physical-therapy/sessions?completed=true&page=2");
        assertThat(pageErrHtml).contains("Try Again").doesNotContain("RAW_INTERNAL_FAILURE");
    }

    private void stubElenaPtFixtures() {
        LocalDate base = LocalDate.now(CLINIC_ZONE);
        StringBuilder entries = new StringBuilder();
        String up1 = ZonedDateTime.of(base.plusDays(6), LocalTime.of(11, 0), CLINIC_ZONE)
                .toInstant()
                .toString();
        String up2 = ZonedDateTime.of(base.plusDays(13), LocalTime.of(10, 30), CLINIC_ZONE)
                .toInstant()
                .toString();
        entries.append(apptJson(
                "mock-appt-elena-pt",
                "booked",
                up1,
                "Spine PT Session",
                DemoPersonaFixtures.LOC_PT_ID,
                "Moss-Magee Spine PT"));
        entries.append(',')
                .append(apptJson(
                        "mock-appt-elena-pt-2",
                        "booked",
                        up2,
                        "Lumbar Stabilization & Core",
                        DemoPersonaFixtures.LOC_PT_CHESTNUT_ID,
                        "Moss-Magee PT — Chestnut St"));

        int[] pastOffsets = {-4, -8, -12, -16, -21, -25, -30, -35, -42, -49, -56, -63};
        for (int i = 0; i < pastOffsets.length; i++) {
            String start = ZonedDateTime.of(base.plusDays(pastOffsets[i]), LocalTime.of(10, 0), CLINIC_ZONE)
                    .toInstant()
                    .toString();
            String locId = (i % 2 == 1) ? DemoPersonaFixtures.LOC_PT_CHESTNUT_ID : DemoPersonaFixtures.LOC_PT_ID;
            String locName = (i % 2 == 1) ? "Moss-Magee PT — Chestnut St" : "Moss-Magee Spine PT";
            entries.append(',')
                    .append(apptJson(
                            String.format("mock-appt-elena-pt-past-%02d", i + 1),
                            "fulfilled",
                            start,
                            "McKenzie Extension & Core",
                            locId,
                            locName));
        }

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(
                        jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + entries + "]}")));
        stubPtPractitionerAndLocations();
    }

    private void stubPtPractitionerAndLocations() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/" + DemoPersonaFixtures.PRAC_RIVERA_ID))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Practitioner",
                          "id": "mock-prac-rivera",
                          "name": [{"use": "official", "text": "Alex Rivera, PT, DPT"}]
                        }
                        """)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo(DemoPersonaFixtures.PRAC_RIVERA_ID))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "resource": {
                                "resourceType": "PractitionerRole",
                                "id": "mock-role-rivera",
                                "practitioner": {"reference": "Practitioner/mock-prac-rivera"},
                                "code": [{"text": "Physical Therapist"}],
                                "specialty": [{"text": "Physical Therapy"}]
                              }
                            }
                          ]
                        }
                        """)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/" + DemoPersonaFixtures.LOC_PT_ID))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Location",
                          "id": "mock-loc-pt",
                          "name": "Moss-Magee Spine PT",
                          "address": {"line": ["1513 Race St"], "city": "Philadelphia", "state": "PA", "postalCode": "19102"},
                          "telecom": [{"system": "phone", "value": "215-587-3000"}]
                        }
                        """)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/" + DemoPersonaFixtures.LOC_PT_CHESTNUT_ID))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Location",
                          "id": "mock-loc-pt-chestnut",
                          "name": "Moss-Magee PT — Chestnut St",
                          "address": {"line": ["833 Chestnut St", "Suite 210"], "city": "Philadelphia", "state": "PA", "postalCode": "19107"},
                          "telecom": [{"system": "phone", "value": "215-587-3100"}]
                        }
                        """)));
    }

    private static String apptJson(
            String id, String status, String start, String description, String locId, String locDisplay) {
        return """
                {
                  "resource": {
                    "resourceType": "Appointment",
                    "id": "%s",
                    "status": "%s",
                    "serviceCategory": [{"coding": [{"system": "http://terminology.hl7.org/CodeSystem/service-category", "code": "appointment"}]}],
                    "serviceType": [{"text": "Physical Therapy"}],
                    "specialty": [{"text": "Physical Therapy"}],
                    "description": "%s",
                    "start": "%s",
                    "participant": [
                      {"actor": {"reference": "Practitioner/mock-prac-rivera", "display": "Alex Rivera, PT, DPT"}, "status": "accepted"},
                      {"actor": {"reference": "Location/%s", "display": "%s"}, "status": "accepted"}
                    ]
                  }
                }
                """.formatted(id, status, description, start, locId, locDisplay);
    }

    private static void assertNoInlineScriptsOrHandlers(Document doc) {
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-pt-" + UUID.randomUUID();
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

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
