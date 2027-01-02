package edu.jefferson.spine.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.SecurityConfig;
import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureInput;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureRepository;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitRepository;
import edu.jefferson.spine.painmanagement.PainProcedureType;
import edu.jefferson.spine.painmanagement.PainReliefDurationUnit;
import edu.jefferson.spine.painmanagement.PainReliefLevel;
import edu.jefferson.spine.painmanagement.SpinalLaterality;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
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
 * End-to-end request and WireMock integration tests for read-only Pain Management endpoints:
 * {@code GET /patient/pain-management}, {@code GET /patient/pain-management/visits},
 * {@code GET /patient/pain-management/procedures},
 * {@code GET /patient/pain-management/medications}, and
 * {@code GET /patient/pain-management/summary}.
 */
class PatientPainManagementRequestTest extends AbstractWebIntegrationTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private PainManagementManualVisitRepository manualVisitRepository;

    @Autowired
    private PainManagementManualProcedureRepository manualProcedureRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Test
    void unauthenticatedHtmxReturns401WithHxRedirectAndNonHtmxSubRoutesRedirect() {
        assertThat(mockMvc.get().uri("/patient/pain-management").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get().uri("/patient/pain-management/visits").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get().uri("/patient/pain-management/procedures").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get().uri("/patient/pain-management/medications").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get().uri("/patient/pain-management/summary").header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");

        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-redirect-tok", Instant.now().plusSeconds(600));

        assertThat(mockMvc.get().uri("/patient/pain-management/visits").cookie(session.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient/pain-management");
        assertThat(mockMvc.get().uri("/patient/pain-management/procedures").cookie(session.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient/pain-management");
        assertThat(mockMvc.get().uri("/patient/pain-management/medications").cookie(session.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient/pain-management");
        assertThat(mockMvc.get().uri("/patient/pain-management/summary").cookie(session.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(
                        e -> "Bearer pain-redirect-tok".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void subPageShellRendersContextualHeaderComingSoonCardsAndZeroFhirCalls() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-shell-tok", Instant.now().plusSeconds(600));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/pain-management")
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
        assertThat(doc.select("header h1").text()).isEqualTo("Pain Management");
        assertThat(doc.select("header").text()).contains("Elena Vance");
        assertThat(doc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");
        assertThat(doc.select("[data-demo-phase-switcher]")).isEmpty();
        assertThat(doc.select("form[action=/logout] input[name=_csrf]")).isNotEmpty();

        assertThat(doc.select("#pain-visits").attr("hx-get")).isEqualTo("/patient/pain-management/visits");
        assertThat(doc.select("#pain-visits").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("#pain-procedures").attr("hx-get")).isEqualTo("/patient/pain-management/procedures");
        assertThat(doc.select("#pain-procedures").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("[data-pain-procedures-skeleton]")).hasSize(1);
        assertThat(doc.select("#pain-medications").attr("hx-get")).isEqualTo("/patient/pain-management/medications");
        assertThat(doc.select("#pain-medications").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("[data-pain-medications-skeleton]")).hasSize(1);
        assertThat(doc.select("noscript")).hasSize(1);
        assertThat(doc.select("noscript a[href=/patient]")).hasSize(1);
        assertThat(html.indexOf("id=\"pain-medications\"")).isLessThan(html.indexOf("<noscript>"));
        assertThat(doc.select("[data-pain-coming-soon-section]")).isEmpty();
        assertThat(doc.select("[data-pain-coming-soon-card]")).isEmpty();

        assertThat(doc.select("script[src*=/js/pain-management]").attr("src"))
                .matches("^/js/pain-management(-[0-9a-f]{32})?\\.js$");
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(html).doesNotContainIgnoringCase("surgery").doesNotContain("pain-shell-tok");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> "Bearer pain-shell-tok".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void singleUpcomingVisitIgnoresClientPatientIdAndRendersReadOnlyCardAndSummary() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-single-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        Instant start = ZonedDateTime.of(today.plusDays(9), LocalTime.of(13, 30), CLINIC_ZONE)
                .toInstant();
        Instant end = start.plusSeconds(1800);

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(appointmentBundle(appointmentJson(
                        "appt-pain-1",
                        "booked",
                        start,
                        end,
                        "Pain Management",
                        "Pain Management",
                        "Injection follow-up",
                        Objects.requireNonNull(patient.fhirPatientId()),
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center")))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-nair"))
                .willReturn(jsonOk(practitionerJson("prac-nair", "Dr. Priya Nair, MD"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-nair"))
                .willReturn(jsonOk(
                        practitionerRoleBundle("role-nair", "prac-nair", "Pain Specialist", "Pain Management"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-pain"))
                .willReturn(jsonOk(locationJson(
                        "loc-pain",
                        "Jefferson Pain Center",
                        "909 Walnut St, Suite 200",
                        "Philadelphia",
                        "PA",
                        "19107",
                        "215-955-6500"))));

        MvcTestResult visitsResult = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .param("patientId", "attacker-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(visitsResult).hasStatusOk();
        String visitsHtml = visitsResult.getResponse().getContentAsString();
        Document visitsDoc = JsoupAssertions.parseHtml(visitsHtml);
        assertThat(visitsDoc
                        .select("#pain-visits-heading > span:not(.material-symbols-outlined)")
                        .text())
                .isEqualTo("Next Pain Visit");
        assertThat(visitsDoc.select("[data-pain-visits-count]")).isEmpty();
        assertThat(visitsDoc.select("[data-pain-visit-card]")).hasSize(1);
        assertThat(visitsDoc.select("[data-pain-visit-card]").attr("data-pain-source"))
                .isEqualTo("EPIC");
        assertThat(visitsDoc.select("button[data-pain-visit-toggle]")).hasSize(1);
        assertThat(visitsDoc.select("button[data-pain-visit-toggle]").attr("aria-expanded"))
                .isEqualTo("false");
        assertThat(visitsDoc.select("#new-pain-visit-container").hasClass("hidden"))
                .isTrue();
        assertThat(visitsHtml)
                .contains("Dr. Priya Nair, MD")
                .contains("Jefferson Pain Center")
                .contains("909 Walnut St, Suite 200, Philadelphia, PA 19107")
                .contains("215-955-6500")
                .contains("Epic Synced")
                .contains("Open in Maps")
                .contains("PreCheck-In available in MyChart")
                .contains("+ Outside Visit")
                .doesNotContain("attacker-other-patient")
                .doesNotContain("Hybrid Lookup")
                .doesNotContain("Shared with Dr. Thorne")
                .doesNotContainIgnoringCase("surgery");

        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                        .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                        .withQueryParam("service-category", equalTo("appointment")));
        WIRE_MOCK.verify(
                0,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                        .withQueryParam("patient", equalTo("attacker-other-patient")));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")));

        MvcTestResult summaryResult = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(summaryResult).hasStatusOk();
        String summaryHtml = summaryResult.getResponse().getContentAsString();
        Document summaryDoc = JsoupAssertions.parseHtml(summaryHtml);
        assertThat(summaryDoc.select("[data-pain-summary-card]").attr("data-pain-status"))
                .isEqualTo("VISIT_SCHEDULED");
        assertThat(summaryDoc.select("a[data-pain-details-link]").attr("href")).isEqualTo("/patient/pain-management");
        assertThat(summaryHtml)
                .contains("Visit Scheduled")
                .contains("Dr. Priya Nair, MD")
                .contains("Jefferson Pain Center")
                .doesNotContain("Procedures")
                .doesNotContain("Medications")
                .doesNotContainIgnoringCase("surgery");
    }

    @Test
    void multipleUpcomingVisitsDisplayPluralHeadingCountBadgeAndEarliestSummary() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-multi-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        Instant earlierStart = ZonedDateTime.of(today.plusDays(4), LocalTime.of(9, 0), CLINIC_ZONE)
                .toInstant();
        Instant laterStart = ZonedDateTime.of(today.plusDays(12), LocalTime.of(14, 0), CLINIC_ZONE)
                .toInstant();

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(jsonOk(appointmentBundle(
                        appointmentJson(
                                "appt-pmr-late",
                                "booked",
                                laterStart,
                                laterStart.plusSeconds(1800),
                                "PM&R",
                                "Physiatry",
                                "Injection evaluation",
                                Objects.requireNonNull(patient.fhirPatientId()),
                                "prac-pmr",
                                "Dr. Second Physiatrist, MD",
                                "loc-pmr",
                                "Jefferson PM&R"),
                        appointmentJson(
                                "appt-pain-early",
                                "booked",
                                earlierStart,
                                earlierStart.plusSeconds(1800),
                                "Pain Management",
                                "Pain Management",
                                "Follow-up",
                                Objects.requireNonNull(patient.fhirPatientId()),
                                "prac-nair",
                                "Dr. First Pain, MD",
                                "loc-pain",
                                "Jefferson Pain Center")))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-nair"))
                .willReturn(jsonOk(practitionerJson("prac-nair", "Dr. First Pain, MD"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-pmr"))
                .willReturn(jsonOk(practitionerJson("prac-pmr", "Dr. Second Physiatrist, MD"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-pain"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-pmr"))
                .willReturn(aResponse().withStatus(404)));

        MvcTestResult visitsResult = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(visitsResult).hasStatusOk();
        Document visitsDoc =
                JsoupAssertions.parseHtml(visitsResult.getResponse().getContentAsString());
        assertThat(visitsDoc
                        .select("#pain-visits-heading > span:not(.material-symbols-outlined)")
                        .text())
                .isEqualTo("Upcoming Pain Visits");
        assertThat(visitsDoc.select("[data-pain-visits-count]").text()).isEqualTo("2");
        assertThat(visitsDoc.select("[data-pain-visit-card]")).hasSize(2);
        assertThat(visitsDoc.select("[data-pain-visit-card]").get(0).text()).contains("Dr. First Pain, MD");
        assertThat(visitsDoc.select("[data-pain-visit-card]").get(1).text()).contains("Dr. Second Physiatrist, MD");

        MvcTestResult summaryResult = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(summaryResult).hasStatusOk();
        String summaryHtml = summaryResult.getResponse().getContentAsString();
        assertThat(summaryHtml).contains("2 Scheduled").contains("Dr. First Pain, MD");
    }

    @Test
    void activeReferralAndEmptyStatesRenderGuidanceWithoutFakeCountsOrWriteButtons() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Jordan Ellis");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-ref-tok", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .willReturn(jsonOk(referralBundle(
                        referralJson(
                                "ref-pain-active",
                                "active",
                                "2026-12-28T14:00:00Z",
                                "Pain Management",
                                "Pain Management Consultation",
                                "Dr. Hannah Lee, MD",
                                "Jefferson Pain Center"),
                        referralJson(
                                "ref-pain-completed",
                                "completed",
                                "2026-12-30T14:00:00Z",
                                "Pain Management",
                                "Old Completed Pain Eval",
                                "Dr. Hannah Lee, MD",
                                "Jefferson Pain Center")))));

        MvcTestResult refVisits = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(refVisits).hasStatusOk();
        String refVisitsHtml = refVisits.getResponse().getContentAsString();
        Document refDoc = JsoupAssertions.parseHtml(refVisitsHtml);
        assertThat(refDoc.select("button[data-pain-visit-toggle]")).hasSize(1);
        assertThat(refDoc.select("#new-pain-visit-container").hasClass("hidden"))
                .isTrue();
        assertThat(refVisitsHtml)
                .contains("Ready to Schedule")
                .contains("Pain Management Consultation")
                .contains("Jefferson Pain Center")
                .contains("Call to Schedule")
                .contains("tel:18005333669")
                .contains("+ Outside Visit")
                .doesNotContain("Old Completed Pain Eval");

        MvcTestResult refSummary = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(refSummary).hasStatusOk();
        assertThat(refSummary.getResponse().getContentAsString())
                .contains("Ready to Schedule")
                .contains("Pain Management Consultation")
                .contains("Call to Schedule")
                .contains("tel:18005333669");

        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult emptyVisits = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(emptyVisits).hasStatusOk();
        String emptyVisitsHtml = emptyVisits.getResponse().getContentAsString();
        assertThat(emptyVisitsHtml)
                .contains("Not Scheduled")
                .contains("No upcoming pain management visits scheduled")
                .contains("Call to Schedule")
                .contains("tel:18005333669")
                .contains("+ Outside Visit");
        Document emptyDoc = JsoupAssertions.parseHtml(emptyVisitsHtml);
        assertThat(emptyDoc.select("button[data-pain-visit-toggle]")).hasSize(1);
        assertThat(emptyDoc.select("#new-pain-visit-container").hasClass("hidden"))
                .isTrue();
        assertThat(emptyDoc.select("button[disabled]")).isEmpty();

        MvcTestResult emptySummary = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(emptySummary).hasStatusOk();
        assertThat(emptySummary.getResponse().getContentAsString())
                .contains("Not Scheduled")
                .contains("No upcoming pain management visits scheduled")
                .contains("Call to Schedule");
    }

    @Test
    void missingExpiredOrUpstream401InvalidatesSessionAnd500RendersCalmRetryBanner() throws Exception {
        SpineUserPrincipal missingTokenPatient = persistedEpicPatient("Elena Vance");
        ClientRegistration reg = registration();
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management")
                        .with(oidcLogin().oidcUser(missingTokenPatient).clientRegistration(reg)))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login?error=session_expired");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(missingTokenPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(missingTokenPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        SpineUserPrincipal expiredPatient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession expiredShellSession = persistEpicSession(
                expiredPatient, "expired-pain-shell-tok", Instant.now().minusSeconds(60));
        assertThat(mockMvc.get().uri("/patient/pain-management").cookie(expiredShellSession.cookie()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login?error=session_expired");
        assertThat(sessionRepository.findById(expiredShellSession.sessionId())).isNull();

        PersistedEpicSession expiredShellHtmxSession = persistEpicSession(
                expiredPatient, "expired-pain-shell-htmx-tok", Instant.now().minusSeconds(60));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management")
                        .header("HX-Request", "true")
                        .cookie(expiredShellHtmxSession.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(expiredShellHtmxSession.sessionId()))
                .isNull();
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> {
                    String auth = e.getRequest().getHeader("Authorization");
                    return "Bearer expired-pain-shell-tok".equals(auth)
                            || "Bearer expired-pain-shell-htmx-tok".equals(auth);
                })
                .isEmpty();

        PersistedEpicSession expiredSession = persistEpicSession(
                expiredPatient, "expired-pain-tok", Instant.now().minusSeconds(60));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/summary")
                        .header("HX-Request", "true")
                        .cookie(expiredSession.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(expiredSession.sessionId())).isNull();

        SpineUserPrincipal activePatient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session401 =
                persistEpicSession(activePatient, "pain-tok-401", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(401)));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .cookie(session401.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(session401.sessionId())).isNull();

        WIRE_MOCK.resetAll();
        PersistedEpicSession session500 = persistEpicSession(
                activePatient, "secret-pain-tok-500", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(500).withBody("RAW_INTERNAL_ERROR")));

        MvcTestResult errVisits = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(errVisits).hasStatusOk();
        String errVisitsHtml = errVisits.getResponse().getContentAsString();
        Document errVisitsDoc = JsoupAssertions.parseHtml(errVisitsHtml);
        assertThat(errVisitsDoc.select("button[hx-get=/patient/pain-management/visits][hx-disabled-elt=this]"))
                .hasSize(1);
        assertThat(errVisitsDoc.select("button[hx-get=/patient/pain-management/visits] .btn-spinner"))
                .hasSize(1);
        assertThat(errVisitsHtml)
                .contains("We could not load your pain management visits right now")
                .doesNotContain("RAW_INTERNAL_ERROR")
                .doesNotContain("secret-pain-tok-500");

        MvcTestResult errSummary = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(errSummary).hasStatusOk();
        Document errSummaryDoc =
                JsoupAssertions.parseHtml(errSummary.getResponse().getContentAsString());
        assertThat(errSummaryDoc.select("button[hx-get=/patient/pain-management/summary][hx-disabled-elt=this]"))
                .hasSize(1);
    }

    @Test
    void proceduresEndpointIgnoresClientPatientIdRendersReadOnlyCardsNewestFirstAndExcludesNoise() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-proc-tok", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                .willReturn(jsonOk(procedureBundle(
                        procedureJson(
                                "proc-esi",
                                "completed",
                                "Lumbar Epidural Steroid Injection",
                                "2026-10-01T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-mbb",
                                "completed",
                                "Diagnostic L4\u2013L5 Medial Branch Block",
                                "2026-11-15T15:30:00Z",
                                "prac-nair",
                                "Dr. Priya Nair, MD",
                                "loc-pain",
                                "Jefferson Pain Center"),
                        procedureJson(
                                "proc-mild",
                                "completed",
                                "Minimally Invasive Lumbar Decompression",
                                "2026-10-20T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-intracept",
                                "completed",
                                "Intracept Basivertebral Nerve Ablation",
                                "2026-10-15T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-si",
                                "completed",
                                "Sacroiliac Joint Injection",
                                "2026-10-10T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-mild-sedation",
                                "completed",
                                "Mild Sedation for Screening",
                                "2026-12-05T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-colonoscopy",
                                "completed",
                                "Screening Colonoscopy",
                                "2026-12-01T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-appendectomy",
                                "completed",
                                "Appendectomy",
                                "2026-12-02T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-ecg",
                                "completed",
                                "Screening Electrocardiogram",
                                "2026-12-03T14:00:00Z",
                                null,
                                null,
                                null,
                                null),
                        procedureJson(
                                "proc-pt-eval",
                                "completed",
                                "Physical Therapy Evaluation",
                                "2026-12-04T14:00:00Z",
                                null,
                                null,
                                null,
                                null)))));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/pain-management/procedures")
                .param("patientId", "attacker-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(result).hasStatusOk();

        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                        .withQueryParam("patient", equalTo(patient.fhirPatientId())));
        WIRE_MOCK.verify(
                0,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                        .withQueryParam("patient", equalTo("attacker-other-patient")));

        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("[data-pain-procedures-count]").text()).isEqualTo("5");
        assertThat(doc.select("[data-pain-procedure-card]")).hasSize(5);
        assertThat(doc.select("[data-pain-procedure-toggle]").text()).isEqualTo("+ Log Outside Procedure");
        assertThat(doc.select("#new-pain-procedure-container").hasClass("hidden"))
                .isTrue();
        assertThat(doc.select("#new-pain-procedure-form #pain-procedure-clinic-suggestions-store"))
                .isEmpty();
        assertThat(doc.select("#pain-procedure-clinic-suggestions-store")).hasSize(1);
        assertThat(doc.select("#new-pain-procedure-form input[type=radio][name=reliefLevel]"))
                .hasSize(4);
        assertThat(doc.select("#new-pain-procedure-form [data-pain-spinal-input][role=combobox]"))
                .hasSize(1);
        assertThat(doc.select("#new-pain-procedure-form [data-pain-spinal-chip][aria-pressed]"))
                .hasSize(7);
        assertThat(doc.select("[data-pain-procedure-card]").get(0).text())
                .contains("Diagnostic L4\u2013L5 Medial Branch Block")
                .contains("Nov 15, 2026")
                .contains("Dr. Priya Nair, MD")
                .contains("Jefferson Pain Center")
                .contains("Epic Synced");
        assertThat(doc.select("[data-pain-procedure-card]").get(0).select("[data-pain-procedure-date]"))
                .allMatch(el -> el.hasClass("font-label") && el.hasClass("tabular-nums"));
        assertThat(doc.select("[data-pain-procedure-card]").get(1).text())
                .contains("Minimally Invasive Lumbar Decompression")
                .contains("Oct 20, 2026")
                .contains("Epic Synced");
        assertThat(doc.select("[data-pain-procedure-card]").get(2).text())
                .contains("Intracept Basivertebral Nerve Ablation")
                .contains("Oct 15, 2026")
                .contains("Epic Synced");
        assertThat(doc.select("[data-pain-procedure-card]").get(3).text())
                .contains("Sacroiliac Joint Injection")
                .contains("Oct 10, 2026")
                .contains("Epic Synced");
        assertThat(doc.select("[data-pain-procedure-card]").get(4).text())
                .contains("Lumbar Epidural Steroid Injection")
                .contains("Oct 1, 2026")
                .contains("Epic Synced");
        assertThat(doc.select("button[disabled]")).isEmpty();
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(html)
                .doesNotContain("Mild Sedation for Screening")
                .doesNotContain("Screening Colonoscopy")
                .doesNotContain("Appendectomy")
                .doesNotContain("Screening Electrocardiogram")
                .doesNotContain("Physical Therapy Evaluation")
                .doesNotContain("60% Relief")
                .doesNotContain("3 Weeks")
                .doesNotContain("8/10 -> 3/10")
                .doesNotContain("attacker-other-patient")
                .doesNotContainIgnoringCase("surgery");
    }

    @Test
    void proceduresEmptyStateAndErrorIsolationAnd401SessionInvalidation() throws Exception {
        SpineUserPrincipal emptyPatient = persistedEpicPatient("Maya Brooks");
        PersistedEpicSession emptySession = persistEpicSession(
                emptyPatient, "pain-proc-empty-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult emptyResult = mockMvc.get()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .cookie(emptySession.cookie())
                .exchange();
        assertThat(emptyResult).hasStatusOk();
        String emptyHtml = emptyResult.getResponse().getContentAsString();
        Document emptyDoc = JsoupAssertions.parseHtml(emptyHtml);
        assertThat(emptyDoc.select("[data-pain-procedures-empty]")).hasSize(1);
        assertThat(emptyDoc.select("[data-pain-procedure-card]")).isEmpty();
        assertThat(emptyDoc.select("[data-pain-procedure-toggle]").text()).isEqualTo("+ Log Outside Procedure");
        assertThat(emptyDoc.select("#new-pain-procedure-container").hasClass("hidden"))
                .isTrue();
        assertThat(emptyDoc.select("button[disabled]")).isEmpty();
        assertThat(emptyHtml)
                .contains("No epidural injections or nerve blocks recorded yet")
                .doesNotContainIgnoringCase("surgery");

        ClientRegistration reg = registration();
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(emptyPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        PersistedEpicSession expiredSession = persistEpicSession(
                emptyPatient, "expired-pain-proc-tok", Instant.now().minusSeconds(60));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .cookie(expiredSession.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(expiredSession.sessionId())).isNull();

        WIRE_MOCK.resetAll();
        PersistedEpicSession session401 = persistEpicSession(
                emptyPatient, "pain-proc-401-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .willReturn(aResponse().withStatus(401)));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .cookie(session401.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(session401.sessionId())).isNull();

        // Procedure 500 renders calm retry banner without failing /visits
        WIRE_MOCK.resetAll();
        PersistedEpicSession session500 = persistEpicSession(
                emptyPatient, "secret-proc-tok-500", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .willReturn(aResponse().withStatus(500).withBody("RAW_PROC_FAILURE")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult errProc = mockMvc.get()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(errProc).hasStatusOk();
        String errProcHtml = errProc.getResponse().getContentAsString();
        Document errProcDoc = JsoupAssertions.parseHtml(errProcHtml);
        assertThat(errProcDoc.select("[data-pain-procedures-error]")).hasSize(1);
        assertThat(errProcDoc.select("button[hx-get=/patient/pain-management/procedures][hx-disabled-elt=this]"))
                .hasSize(1);
        assertThat(errProcDoc.select("button[hx-get=/patient/pain-management/procedures] .btn-spinner"))
                .hasSize(1);
        assertThat(errProcHtml)
                .contains("We could not load your pain procedures right now")
                .doesNotContain("RAW_PROC_FAILURE")
                .doesNotContain("secret-proc-tok-500");

        MvcTestResult visitsStillOk = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(visitsStillOk).hasStatusOk();
        assertThat(visitsStillOk.getResponse().getContentAsString())
                .contains("No upcoming pain management visits scheduled");
    }

    @Test
    void medicationsEndpointIgnoresClientPatientIdRendersCardsWithoutBadgesOrRatingsAndExcludesNoise()
            throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-med-tok", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                .withQueryParam("status", equalTo("active"))
                .withQueryParam("category", equalTo("community,discharge"))
                .willReturn(jsonOk(medicationBundle(
                        medicationJson(
                                "med-meloxicam",
                                "active",
                                "plan",
                                "community",
                                "Meloxicam 15 mg oral tablet",
                                "Take 1 tablet by mouth once daily with food.",
                                "2026-11-20T15:00:00Z",
                                "Dr. Priya Nair, MD"),
                        "{\"resource\":{\"resourceType\":\"MedicationRequest\",\"id\":\"med-gabapentin\",\"status\":\"active\",\"intent\":\"order\",\"category\":[{\"coding\":[{\"system\":\"http://terminology.hl7.org/CodeSystem/medicationrequest-category\",\"code\":\"community\"}]}],\"medicationCodeableConcept\":{\"text\":\"310431\",\"coding\":[{\"system\":\"http://www.nlm.nih.gov/research/umls/rxnorm\",\"code\":\"310431\",\"display\":\"Gabapentin 300 mg oral capsule\"}]},\"dosageInstruction\":[{\"patientInstruction\":\"Take 1 capsule by mouth three times daily for nerve pain.\"}],\"authoredOn\":\"2026-12-10T15:00:00Z\",\"requester\":{\"display\":\"Dr. Priya Nair, MD\"}}}",
                        medicationJson(
                                "med-apixaban",
                                "active",
                                "order",
                                "community",
                                "Apixaban (Eliquis) 5 mg oral tablet",
                                "Take 1 tablet twice daily.",
                                "2026-12-15T15:00:00Z",
                                "Dr. Hannah Lee, MD"),
                        medicationJson(
                                "med-atorvastatin",
                                "active",
                                "order",
                                "community",
                                "Atorvastatin 20 mg oral tablet",
                                "Take 1 tablet nightly.",
                                "2026-12-15T15:00:00Z",
                                "Dr. Hannah Lee, MD"),
                        medicationJson(
                                "med-aspirin-combo",
                                "active",
                                "order",
                                "community",
                                "Acetaminophen / Aspirin / Caffeine",
                                "Take as directed.",
                                "2026-12-15T15:00:00Z",
                                "Dr. Hannah Lee, MD"),
                        medicationJson(
                                "med-oxycodone",
                                "active",
                                "order",
                                "community",
                                "Oxycodone 5 mg oral tablet",
                                "Take as directed.",
                                "2026-12-15T15:00:00Z",
                                "Dr. Priya Nair, MD"),
                        "{\"resource\":{\"resourceType\":\"MedicationRequest\",\"id\":\"med-negated-ibuprofen\",\"status\":\"active\",\"intent\":\"order\",\"doNotPerform\":true,\"category\":[{\"coding\":[{\"system\":\"http://terminology.hl7.org/CodeSystem/medicationrequest-category\",\"code\":\"community\"}]}],\"medicationCodeableConcept\":{\"text\":\"Ibuprofen 400 mg oral tablet\"},\"authoredOn\":\"2026-12-18T15:00:00Z\",\"requester\":{\"display\":\"Dr. Priya Nair, MD\"}}}",
                        medicationJson(
                                "med-completed",
                                "completed",
                                "order",
                                "community",
                                "Methylprednisolone Dosepak",
                                "6-day taper.",
                                "2026-12-18T15:00:00Z",
                                "Dr. Priya Nair, MD"),
                        "{\"resource\":{\"resourceType\":\"MedicationRequest\",\"id\":\"med-inpatient-text-only\",\"status\":\"active\",\"intent\":\"order\",\"category\":[{\"text\":\"Inpatient\"}],\"medicationCodeableConcept\":{\"text\":\"Ketorolac 30 mg IV\"},\"dosageInstruction\":[{\"patientInstruction\":\"Inpatient only.\"}],\"authoredOn\":\"2026-12-18T15:00:00Z\",\"requester\":{\"display\":\"Dr. Priya Nair, MD\"}}}",
                        medicationJson(
                                "med-proposal",
                                "active",
                                "proposal",
                                "community",
                                "Celecoxib 200 mg capsule",
                                "Proposed.",
                                "2026-12-18T15:00:00Z",
                                "Dr. Priya Nair, MD")))));

        MvcTestResult result = mockMvc.get()
                .uri("/patient/pain-management/medications")
                .param("patientId", "attacker-other-patient")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(result).hasStatusOk();

        WIRE_MOCK.verify(
                1,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                        .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                        .withQueryParam("status", equalTo("active"))
                        .withQueryParam("category", equalTo("community,discharge")));
        WIRE_MOCK.verify(
                0,
                getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                        .withQueryParam("patient", equalTo("attacker-other-patient")));

        String html = result.getResponse().getContentAsString();
        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("#pain-medications-heading > span:not(.material-symbols-outlined)")
                        .text())
                .isEqualTo("Active Pain Medications");
        assertThat(doc.select("[data-pain-medications-count]").text()).isEqualTo("3");
        assertThat(doc.select("[data-pain-medication-card]")).hasSize(3);

        String firstCardText = doc.select("[data-pain-medication-card]").get(0).text();
        assertThat(firstCardText)
                .contains("Oxycodone 5 mg oral tablet")
                .contains("Take as directed.")
                .contains("Dec 15, 2026")
                .contains("Dr. Priya Nair, MD")
                .doesNotContain("Epic Synced")
                .doesNotContain("Active")
                .doesNotContainIgnoringCase("relief");

        String secondCardText = doc.select("[data-pain-medication-card]").get(1).text();
        assertThat(secondCardText)
                .contains("Gabapentin 300 mg oral capsule")
                .contains("Take 1 capsule by mouth three times daily for nerve pain.")
                .contains("Dec 10, 2026")
                .contains("Dr. Priya Nair, MD")
                .doesNotContain("310431")
                .doesNotContain("Epic Synced")
                .doesNotContain("Active")
                .doesNotContainIgnoringCase("relief");
        assertThat(doc.select("[data-pain-medication-card]").get(1).select("[data-pain-medication-date]"))
                .allMatch(el -> el.hasClass("font-label") && el.hasClass("tabular-nums"));

        String thirdCardText = doc.select("[data-pain-medication-card]").get(2).text();
        assertThat(thirdCardText)
                .contains("Meloxicam 15 mg oral tablet")
                .contains("Take 1 tablet by mouth once daily with food.")
                .contains("Nov 20, 2026")
                .contains("Dr. Priya Nair, MD")
                .doesNotContain("Epic Synced")
                .doesNotContain("Active");

        assertThat(doc.select("button")).isEmpty();
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(html)
                .doesNotContain("Apixaban")
                .doesNotContain("Atorvastatin")
                .doesNotContain("Aspirin")
                .doesNotContain("Ibuprofen")
                .doesNotContain("310431")
                .doesNotContain("Methylprednisolone")
                .doesNotContain("Ketorolac")
                .doesNotContain("Celecoxib")
                .doesNotContain("Epic Synced")
                .doesNotContain("attacker-other-patient")
                .doesNotContainIgnoringCase("surgery");
    }

    @Test
    void medicationsEmptyStateAndErrorIsolationAnd401SessionInvalidation() throws Exception {
        SpineUserPrincipal emptyPatient = persistedEpicPatient("Maya Brooks");
        PersistedEpicSession emptySession = persistEpicSession(
                emptyPatient, "pain-med-empty-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult emptyResult = mockMvc.get()
                .uri("/patient/pain-management/medications")
                .header("HX-Request", "true")
                .cookie(emptySession.cookie())
                .exchange();
        assertThat(emptyResult).hasStatusOk();
        String emptyHtml = emptyResult.getResponse().getContentAsString();
        Document emptyDoc = JsoupAssertions.parseHtml(emptyHtml);
        assertThat(emptyDoc.select("[data-pain-medications-empty]")).hasSize(1);
        assertThat(emptyDoc.select("[data-pain-medication-card]")).isEmpty();
        assertThat(emptyDoc.select("button")).isEmpty();
        assertThat(emptyHtml)
                .contains("No active pain medications synced from Epic")
                .doesNotContain("Epic Synced")
                .doesNotContainIgnoringCase("surgery");

        ClientRegistration reg = registration();
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/medications")
                        .header("HX-Request", "true")
                        .with(oidcLogin().oidcUser(emptyPatient).clientRegistration(reg)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");

        PersistedEpicSession expiredSession = persistEpicSession(
                emptyPatient, "expired-pain-med-tok", Instant.now().minusSeconds(60));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/medications")
                        .header("HX-Request", "true")
                        .cookie(expiredSession.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(expiredSession.sessionId())).isNull();

        WIRE_MOCK.resetAll();
        PersistedEpicSession session401 = persistEpicSession(
                emptyPatient, "pain-med-401-tok", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .willReturn(aResponse().withStatus(401)));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/medications")
                        .header("HX-Request", "true")
                        .cookie(session401.cookie()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(sessionRepository.findById(session401.sessionId())).isNull();

        // MedicationRequest 500 renders calm retry banner without failing /visits or /procedures
        WIRE_MOCK.resetAll();
        PersistedEpicSession session500 = persistEpicSession(
                emptyPatient, "secret-med-tok-500", Instant.now().plusSeconds(600));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/MedicationRequest"))
                .willReturn(aResponse().withStatus(500).withBody("RAW_MED_FAILURE")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult errMed = mockMvc.get()
                .uri("/patient/pain-management/medications")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(errMed).hasStatusOk();
        String errMedHtml = errMed.getResponse().getContentAsString();
        Document errMedDoc = JsoupAssertions.parseHtml(errMedHtml);
        assertThat(errMedDoc.select("[data-pain-medications-error]")).hasSize(1);
        assertThat(errMedDoc.select("button[hx-get=/patient/pain-management/medications][hx-disabled-elt=this]"))
                .hasSize(1);
        assertThat(errMedDoc.select("button[hx-get=/patient/pain-management/medications] .btn-spinner"))
                .hasSize(1);
        assertThat(errMedHtml)
                .contains("We could not load your pain medications right now")
                .doesNotContain("RAW_MED_FAILURE")
                .doesNotContain("secret-med-tok-500");

        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .cookie(session500.cookie()))
                .hasStatusOk();
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .cookie(session500.cookie()))
                .hasStatusOk();
    }

    @Test
    void manualVisitEndpointsEnforceAuthRoleAndCsrf() {
        UUID anyId = UUID.randomUUID();
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits/{id}/edit", anyId)
                        .header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/visits/{id}", anyId)
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/visits/{id}", anyId)
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");

        SpineUserPrincipal surgeon = SpineUserPrincipal.forMockPersona(
                null, null, "demo-surgeon", SpineUserPrincipal.ROLE_SURGEON, "Dr. Marcus Thorne");
        var surgeonAuth = UsernamePasswordAuthenticationToken.authenticated(surgeon, null, surgeon.getAuthorities());
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .with(authentication(surgeonAuth))
                        .with(csrf()))
                .hasStatus(403);

        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-csrf-tok", Instant.now().plusSeconds(600));
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/visits/{id}", anyId)
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/visits/{id}", anyId)
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
    }

    @Test
    void manualVisitCreateEditDeleteAuditToastsNonHtmxRedirectAndIgnoresClientPatientId() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        SpineUserPrincipal otherPatient = persistedEpicPatient("Other Patient");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-crud-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        UUID patientId = Objects.requireNonNull(patient.patientUuid());
        UUID otherPatientId = Objects.requireNonNull(otherPatient.patientUuid());
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        // 1. HTMX Create (with spoofed patientId query param ignored)
        MvcTestResult created = mockMvc.post()
                .uri("/patient/pain-management/visits")
                .param("patientId", otherPatientId.toString())
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("visitDate", today.plusDays(4).toString())
                .param("visitTime", "10:30")
                .param("clinicName", "Rothman Orthopaedics — Pain Management")
                .param("specialistName", "Dr. J. Morales, MD")
                .param("notes", "Initial pain consult")
                .exchange();
        assertThat(created).hasStatusOk();
        String createHtml = created.getResponse().getContentAsString();
        Document createDoc = JsoupAssertions.parseHtml(createHtml);
        assertThat(createDoc.select("[data-pain-visit-card][data-pain-source=MANUAL]"))
                .hasSize(1);
        assertThat(createDoc
                        .select("#toast-region[hx-swap-oob=innerHTML] [data-toast]")
                        .text())
                .contains("Outside pain visit saved.");
        assertThat(createDoc.select("script:not([src])")).isEmpty();
        assertThat(createDoc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(createHtml)
                .contains("Entered by you")
                .doesNotContain("Outside Log")
                .contains("Rothman Orthopaedics — Pain Management")
                .contains("Dr. J. Morales, MD")
                .contains("Initial pain consult")
                .doesNotContain("Shared with Dr. Thorne")
                .doesNotContain("Jefferson Pain Management Team")
                .doesNotContain("Hybrid Lookup")
                .doesNotContain("NPI")
                .doesNotContain("Past Visit");
        // Hidden suggestion store sits outside #new-pain-visit-form and carries honest badges
        assertThat(createDoc.select("#new-pain-visit-form #pain-clinic-suggestions-store"))
                .isEmpty();
        assertThat(createDoc.select("#pain-clinic-suggestions-store [data-pain-clinic-option]"))
                .hasSize(3);
        assertThat(createDoc.select("#pain-clinic-suggestions-store").text())
                .contains("Recent")
                .contains("Suggested")
                .contains("Penn Pain Medicine \u2014 Tuttleman")
                .doesNotContain("â€”")
                .doesNotContain("NPI")
                .doesNotContain("mi away");
        // Delete uses inline two-step controls with buttonSpinner + hx-disabled-elt
        assertThat(createDoc.select("[data-pain-delete-trigger]")).hasSize(1);
        assertThat(createDoc.select(
                        "[data-pain-delete-confirm-group].hidden [data-pain-delete-confirm][hx-disabled-elt=this]"))
                .hasSize(1);

        List<PainManagementManualVisitEntity> savedRows =
                manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(patientId);
        assertThat(savedRows).hasSize(1);
        assertThat(manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(otherPatientId))
                .isEmpty();
        UUID visitId = savedRows.getFirst().getId();

        // 2. Non-HTMX POST returns 303 See Other to /patient/pain-management
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/visits")
                        .with(csrf())
                        .cookie(session.cookie())
                        .param("visitDate", today.minusDays(2).toString())
                        .param("clinicName", "Second Outside Clinic"))
                .hasStatus(303)
                .headers()
                .hasValue("Location", "/patient/pain-management");

        // 3. Inline edit GET + PATCH
        MvcTestResult editForm = mockMvc.get()
                .uri("/patient/pain-management/visits/{id}/edit", visitId)
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(editForm).hasStatusOk();
        Document editDoc = JsoupAssertions.parseHtml(editForm.getResponse().getContentAsString());
        assertThat(editDoc.select("#edit-pain-visit-form-" + visitId)).hasSize(1);
        assertThat(editDoc.select("input[name=clinicName]").attr("value"))
                .isEqualTo("Rothman Orthopaedics — Pain Management");
        assertThat(editDoc.select("button[type=submit]").text()).contains("Save");
        assertThat(editDoc.select("button[hx-get=/patient/pain-management/visits][hx-disabled-elt=this]")
                        .text())
                .contains("Cancel");

        MvcTestResult updated = mockMvc.patch()
                .uri("/patient/pain-management/visits/{id}", visitId)
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("visitDate", today.plusDays(6).toString())
                .param("visitTime", "")
                .param("clinicName", "Penn Pain Medicine — Tuttleman")
                .param("specialistName", "")
                .param("notes", "Updated focus")
                .exchange();
        assertThat(updated).hasStatusOk();
        String updatedHtml = updated.getResponse().getContentAsString();
        Document updatedDoc = JsoupAssertions.parseHtml(updatedHtml);
        assertThat(updatedDoc.select("#toast-region [data-toast]").text()).contains("Outside pain visit updated.");
        assertThat(updatedDoc
                        .select("[data-pain-visit-card][data-pain-source=MANUAL]")
                        .text())
                .contains("Penn Pain Medicine \u2014 Tuttleman")
                .contains("Updated focus")
                .doesNotContain("Dr. J. Morales, MD")
                .doesNotContain("Jefferson Pain Management Team");

        // 4. Hard DELETE
        MvcTestResult deleted = mockMvc.delete()
                .uri("/patient/pain-management/visits/{id}", visitId)
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .exchange();
        assertThat(deleted).hasStatusOk();
        Document deletedDoc = JsoupAssertions.parseHtml(deleted.getResponse().getContentAsString());
        assertThat(deletedDoc.select("#toast-region [data-toast]").text()).contains("Outside pain visit deleted.");
        assertThat(deletedDoc.select("[data-pain-visit-card]")).isEmpty();
        assertThat(manualVisitRepository.findByIdAndPatientId(visitId, patientId))
                .isEmpty();

        // 5. Audit allowlist check: zero PHI persisted
        List<AuditEventEntity> audits = auditEventRepository.findAll();
        assertThat(audits)
                .extracting(AuditEventEntity::getEventType)
                .containsExactlyInAnyOrder(
                        AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED,
                        AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED,
                        AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED,
                        AuditEventType.PAIN_MANAGEMENT_VISIT_DELETED);
        for (AuditEventEntity audit : audits) {
            assertThat(audit.getDetails())
                    .containsKeys("visitId", "visitTiming", "visitSource")
                    .doesNotContainKeys("clinicName", "specialistName", "notes");
        }
    }

    @Test
    void manualVisitValidationReturns422AndCrossPatientOrMissingIdsReturn404BeforeValidation() throws Exception {
        SpineUserPrincipal patientA = persistedEpicPatient("Patient A");
        SpineUserPrincipal patientB = persistedEpicPatient("Patient B");
        PersistedEpicSession sessionA =
                persistEpicSession(patientA, "pain-val-a", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);

        UUID patientBId = Objects.requireNonNull(patientB.patientUuid());
        PainManagementManualVisitEntity patientBVisit =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientBId, today.plusDays(3), null, "Private Clinic", "Dr. B", "Private notes"));

        // Invalid create payload -> 422 with HX-Retarget/HX-Reswap
        MvcTestResult badCreate = mockMvc.post()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(sessionA.cookie())
                .param("visitDate", today.plusDays(400).toString())
                .param("visitTime", "99:99")
                .param("clinicName", "   ")
                .param("specialistName", "S".repeat(256))
                .param("notes", "N".repeat(501))
                .exchange();
        assertThat(badCreate)
                .hasStatus(422)
                .headers()
                .hasValue("HX-Retarget", "#new-pain-visit-form")
                .hasValue("HX-Reswap", "outerHTML");
        Document badDoc = JsoupAssertions.parseHtml(badCreate.getResponse().getContentAsString());
        assertThat(badDoc.select("[data-pain-error=visitDate]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=visitTime]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=clinicName]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=specialistName]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=notes]")).hasSize(1);

        // Unicode whitespace-only clinicName and seconds-precision visitTime also return 422
        MvcTestResult unicodeAndSeconds = mockMvc.post()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(sessionA.cookie())
                .param("visitDate", today.toString())
                .param("visitTime", "10:30:45")
                .param("clinicName", "\u2003\u2003")
                .exchange();
        assertThat(unicodeAndSeconds).hasStatus(422);
        Document unicodeDoc =
                JsoupAssertions.parseHtml(unicodeAndSeconds.getResponse().getContentAsString());
        assertThat(unicodeDoc.select("[data-pain-error=visitTime]")).hasSize(1);
        assertThat(unicodeDoc.select("[data-pain-error=clinicName]")).hasSize(1);

        // Cross-patient GET edit, PATCH (even with INVALID payload!), and DELETE all return 404
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits/{id}/edit", patientBVisit.getId())
                        .header("HX-Request", "true")
                        .cookie(sessionA.cookie()))
                .hasStatus(404);
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/visits/{id}", patientBVisit.getId())
                        .header("HX-Request", "true")
                        .with(csrf())
                        .cookie(sessionA.cookie())
                        .param("visitDate", "bad-date")
                        .param("visitTime", "bad-time")
                        .param("clinicName", ""))
                .hasStatus(404);
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/visits/{id}", patientBVisit.getId())
                        .header("HX-Request", "true")
                        .with(csrf())
                        .cookie(sessionA.cookie()))
                .hasStatus(404);

        // Missing UUID also returns 404
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/visits/{id}", UUID.randomUUID())
                        .header("HX-Request", "true")
                        .with(csrf())
                        .cookie(sessionA.cookie())
                        .param("visitDate", "bad-date")
                        .param("clinicName", ""))
                .hasStatus(404);

        assertThat(manualVisitRepository.findByIdAndPatientId(patientBVisit.getId(), patientBId))
                .isPresent();
    }

    @Test
    void manualTimelessAndPastVisitsMergeSummaryBadgeFooterNoteAndReferralTransition() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Jordan Ellis");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-merge-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest"))
                .willReturn(jsonOk(referralBundle(referralJson(
                        "ref-pain-active",
                        "active",
                        "2026-12-28T14:00:00Z",
                        "Pain Management",
                        "Pain Management Consultation",
                        "Dr. Hannah Lee, MD",
                        "Jefferson Pain Center")))));

        UUID patientId = Objects.requireNonNull(patient.patientUuid());
        // 1. Add past outside visit: referral stays visible, summary footer switches to outside note
        PainManagementManualVisitEntity pastVisit =
                manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        patientId, today.minusDays(5), LocalTime.of(14, 0), "Past Clinic", "Dr. Old", null));

        MvcTestResult pastOnlyVisits = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(pastOnlyVisits).hasStatusOk();
        Document pastOnlyDoc =
                JsoupAssertions.parseHtml(pastOnlyVisits.getResponse().getContentAsString());
        assertThat(pastOnlyDoc.select("[data-pain-referral-card]")).hasSize(1);
        assertThat(pastOnlyDoc.select("[data-pain-past-visits-section] [data-pain-past-visit-card]"))
                .hasSize(1);

        MvcTestResult pastOnlySummary = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(pastOnlySummary).hasStatusOk();
        assertThat(pastOnlySummary.getResponse().getContentAsString())
                .contains("Ready to Schedule")
                .contains("Synced from Epic · outside visits logged");

        // 2. Add timeless same-day upcoming visit: transitions uniformly to VISIT_SCHEDULED, hides referral
        PainManagementManualVisitEntity timelessToday = manualVisitRepository.saveAndFlush(
                new PainManagementManualVisitEntity(patientId, today, null, "Outside Today Clinic", null, null));

        MvcTestResult visitsResult = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(visitsResult).hasStatusOk();
        Document visitsDoc =
                JsoupAssertions.parseHtml(visitsResult.getResponse().getContentAsString());
        assertThat(visitsDoc.select("[data-pain-visits-section]").attr("data-pain-status"))
                .isEqualTo("VISIT_SCHEDULED");
        assertThat(visitsDoc.select("[data-pain-referral-card]")).isEmpty();
        assertThat(visitsDoc.select("[data-pain-visit-card][data-pain-source=MANUAL]"))
                .hasSize(1);
        // Epic referral clinic still appears in suggestion store with Epic badge
        assertThat(visitsDoc.select(
                        "#pain-clinic-suggestions-store [data-source=EPIC][data-clinic='Jefferson Pain Center']"))
                .hasSize(1);

        MvcTestResult summaryResult = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(summaryResult).hasStatusOk();
        String summaryHtml = summaryResult.getResponse().getContentAsString();
        Document summaryDoc = JsoupAssertions.parseHtml(summaryHtml);
        assertThat(summaryDoc.select("[data-pain-summary-card]").attr("data-pain-status"))
                .isEqualTo("VISIT_SCHEDULED");
        assertThat(summaryDoc.select("[data-pain-summary-outside-badge]").text())
                .isEqualTo("Entered by you");
        assertThat(summaryDoc.select("[data-pain-summary-sync-note]").text())
                .isEqualTo("Synced from Epic · outside visits logged");
        assertThat(summaryHtml)
                .contains("Visit Scheduled")
                .contains("Outside Today Clinic")
                .doesNotContain("AM")
                .doesNotContain("PM")
                .doesNotContain("Jefferson Pain Management Team");

        // 3. Deleting both manual visits restores referral and default footer note
        manualVisitRepository.delete(timelessToday);
        manualVisitRepository.delete(pastVisit);
        manualVisitRepository.flush();

        MvcTestResult restoredSummary = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(restoredSummary).hasStatusOk();
        Document restoredDoc =
                JsoupAssertions.parseHtml(restoredSummary.getResponse().getContentAsString());
        assertThat(restoredDoc.select("[data-pain-summary-card]").attr("data-pain-status"))
                .isEqualTo("READY_TO_SCHEDULE");
        assertThat(restoredDoc.select("[data-pain-summary-sync-note]").text())
                .isEqualTo("Visits synced via Epic Appointment R4");
    }

    @Test
    void fhirOutageFailsClosedWithManualVisitsAndDemoModeStartsUnseededButPersistsMutations() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "pain-fail-closed-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                Objects.requireNonNull(patient.patientUuid()),
                today.plusDays(2),
                LocalTime.of(11, 0),
                "Outside Clinic",
                "Dr. M",
                null));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(500).withBody("UPSTREAM_FAIL")));

        MvcTestResult visitsOutage = mockMvc.get()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(visitsOutage).hasStatusOk();
        Document visitsOutageDoc =
                JsoupAssertions.parseHtml(visitsOutage.getResponse().getContentAsString());
        assertThat(visitsOutageDoc.select("[data-pain-visits-error]")).hasSize(1);
        assertThat(visitsOutage.getResponse().getContentAsString())
                .doesNotContain("Outside Clinic")
                .doesNotContain("UPSTREAM_FAIL");

        MvcTestResult summaryOutage = mockMvc.get()
                .uri("/patient/pain-management/summary")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(summaryOutage).hasStatusOk();
        Document summaryOutageDoc =
                JsoupAssertions.parseHtml(summaryOutage.getResponse().getContentAsString());
        assertThat(summaryOutageDoc.select("[data-pain-summary-error]")).hasSize(1);
        assertThat(summaryOutage.getResponse().getContentAsString()).doesNotContain("Outside Clinic");

        // Post-commit FHIR refresh outage still renders fail-closed banner AND emits confirmation toastOob
        MvcTestResult createDuringOutage = mockMvc.post()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("visitDate", today.plusDays(5).toString())
                .param("clinicName", "Saved During Outage Clinic")
                .exchange();
        assertThat(createDuringOutage).hasStatusOk();
        Document createOutageDoc =
                JsoupAssertions.parseHtml(createDuringOutage.getResponse().getContentAsString());
        assertThat(createOutageDoc.select("[data-pain-visits-error]")).hasSize(1);
        assertThat(createOutageDoc
                        .select("#toast-region[hx-swap-oob=innerHTML] [data-toast]")
                        .text())
                .contains("Outside pain visit saved.");
        assertThat(manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(
                        Objects.requireNonNull(patient.patientUuid())))
                .extracting(PainManagementManualVisitEntity::getClinicName)
                .contains("Saved During Outage Clinic");

        // Demo mode starts unseeded and persists live mutations
        PatientEntity demoPatient = patientRepository.saveAndFlush(new PatientEntity(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_MRN_SYSTEM,
                DemoPersonaFixtures.MOCK_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_PATIENT_NAME));
        assertThat(manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(demoPatient.getId()))
                .isEmpty();

        SpineUserPrincipal demoPrincipal = SpineUserPrincipal.forMockPersona(
                demoPatient.getId(),
                demoPatient.getFhirPatientId(),
                "demo-patient",
                SpineUserPrincipal.ROLE_PATIENT,
                DemoPersonaFixtures.MOCK_PATIENT_NAME);
        var demoAuth =
                UsernamePasswordAuthenticationToken.authenticated(demoPrincipal, null, demoPrincipal.getAuthorities());
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult demoCreate = mockMvc.post()
                .uri("/patient/pain-management/visits")
                .header("HX-Request", "true")
                .with(authentication(demoAuth))
                .with(csrf())
                .param("visitDate", today.plusDays(8).toString())
                .param("clinicName", "Demo Outside Pain Clinic")
                .exchange();
        assertThat(demoCreate).hasStatusOk();
        assertThat(manualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(demoPatient.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.getClinicName()).isEqualTo("Demo Outside Pain Clinic"));
    }

    @Test
    void manualProcedureEndpointsEnforceAuthRoleAndCsrf() {
        UUID anyId = UUID.randomUUID();
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}/edit", anyId)
                        .header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/procedures/{id}", anyId)
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/procedures/{id}", anyId)
                        .header("HX-Request", "true")
                        .with(csrf()))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");

        SpineUserPrincipal surgeon = SpineUserPrincipal.forMockPersona(
                null, null, "demo-surgeon", SpineUserPrincipal.ROLE_SURGEON, "Dr. Marcus Thorne");
        var surgeonAuth = UsernamePasswordAuthenticationToken.authenticated(surgeon, null, surgeon.getAuthorities());
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .with(authentication(surgeonAuth))
                        .with(csrf()))
                .hasStatus(403);

        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-proc-csrf-tok", Instant.now().plusSeconds(600));
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/procedures")
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/procedures/{id}", anyId)
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/procedures/{id}", anyId)
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(403);
    }

    @Test
    void manualProcedureCreateEditDeleteAuditToastsNonHtmxRedirectAndDecoupledSuggestions() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        SpineUserPrincipal otherPatient = persistedEpicPatient("Other Patient");
        PersistedEpicSession session =
                persistEpicSession(patient, "pain-proc-crud-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        UUID patientId = Objects.requireNonNull(patient.patientUuid());
        UUID otherPatientId = Objects.requireNonNull(otherPatient.patientUuid());

        manualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                patientId, today.minusDays(20), null, "Manual Visit Pain Clinic", "Dr. Visit Clinician", null));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .withQueryParam("patient", equalTo(patient.fhirPatientId()))
                .willReturn(jsonOk(procedureBundle(procedureJson(
                        "proc-epic-1",
                        "completed",
                        "Lumbar Epidural Steroid Injection",
                        today.minusDays(5).toString() + "T15:00:00Z",
                        "prac-nair",
                        "Dr. Priya Nair, MD",
                        "loc-pain",
                        "Jefferson Pain Center")))));

        // 1. HTMX Create (with spoofed patientId query param ignored and trailing comma trimmed)
        MvcTestResult created = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .param("patientId", otherPatientId.toString())
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("procedureType", "MILD_PROCEDURE")
                .param("spinalLevel", "L4\u2013L5, L5\u2013S1, ")
                .param("laterality", "BILATERAL")
                .param("procedureDate", today.minusDays(10).toString())
                .param("reliefLevel", "SIGNIFICANT")
                .param("reliefDurationMode", "WORE_OFF")
                .param("reliefDurationValue", "6")
                .param("reliefDurationUnit", "WEEKS")
                .param("clinicName", "Rothman Orthopaedics \u2014 Pain Management")
                .param("performerName", "Dr. J. Morales, MD")
                .exchange();
        assertThat(created).hasStatusOk();
        String createHtml = created.getResponse().getContentAsString();
        Document createDoc = JsoupAssertions.parseHtml(createHtml);
        assertThat(createDoc.select("[data-pain-procedure-card][data-pain-source=MANUAL]"))
                .hasSize(1);
        assertThat(createDoc.select("[data-pain-procedure-card][data-pain-source=EPIC]"))
                .hasSize(1);
        assertThat(createDoc
                        .select("#toast-region[hx-swap-oob=innerHTML] [data-toast]")
                        .text())
                .contains("Outside procedure saved.");
        assertThat(createDoc.select("script:not([src])")).isEmpty();
        assertThat(createDoc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
        assertThat(createDoc
                        .select("[data-pain-procedure-card][data-pain-source=MANUAL] [data-pain-procedure-source]")
                        .text())
                .isEqualTo("Entered by you");
        assertThat(createDoc
                        .select("[data-pain-procedure-card][data-pain-source=MANUAL]")
                        .text())
                .contains("Minimally Invasive Lumbar Decompression (MILD)")
                .contains("L4\u2013L5, L5\u2013S1 \u00b7 Bilateral")
                .contains("Significant (60%+)")
                .contains("Wore off after 6 Weeks")
                .contains("Rothman Orthopaedics \u2014 Pain Management")
                .contains("Dr. J. Morales, MD");
        // Decoupled suggestion store combines Epic Procedure > Recent (manual procedures + visits) > Suggested
        assertThat(createDoc.select("#new-pain-procedure-form #pain-procedure-clinic-suggestions-store"))
                .isEmpty();
        assertThat(
                        createDoc.select(
                                "#pain-procedure-clinic-suggestions-store [data-source=EPIC][data-clinic='Jefferson Pain Center']"))
                .hasSize(1);
        assertThat(
                        createDoc.select(
                                "#pain-procedure-clinic-suggestions-store [data-source=RECENT][data-clinic='Manual Visit Pain Clinic']"))
                .hasSize(1);
        assertThat(createDoc.select("[data-pain-delete-trigger]")).hasSize(1);
        assertThat(createDoc.select(
                        "[data-pain-delete-confirm-group].hidden [data-pain-delete-confirm][hx-disabled-elt=this]"))
                .hasSize(1);
        // Zero /Appointment calls during procedure reads/writes
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment")));

        List<PainManagementManualProcedureEntity> savedRows =
                manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(patientId);
        assertThat(savedRows).hasSize(1);
        assertThat(savedRows.getFirst().getSpinalLevel()).isEqualTo("L4\u2013L5, L5\u2013S1");
        assertThat(manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(otherPatientId))
                .isEmpty();
        UUID procedureId = savedRows.getFirst().getId();

        // 2. Non-HTMX POST returns 303 See Other to /patient/pain-management
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/procedures")
                        .with(csrf())
                        .cookie(session.cookie())
                        .param("procedureType", "UNSURE")
                        .param("procedureDate", today.minusDays(30).toString())
                        .param("reliefLevel", "NO_RELIEF"))
                .hasStatus(303)
                .headers()
                .hasValue("Location", "/patient/pain-management");

        // 3. Inline edit GET + single-card Cancel restore GET + PATCH
        MvcTestResult editForm = mockMvc.get()
                .uri("/patient/pain-management/procedures/{id}/edit", procedureId)
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(editForm).hasStatusOk();
        Document editDoc = JsoupAssertions.parseHtml(editForm.getResponse().getContentAsString());
        assertThat(editDoc.select("#edit-pain-procedure-form-" + procedureId)).hasSize(1);
        assertThat(editDoc.select("input[name=spinalLevel]").attr("value")).isEqualTo("L4\u2013L5, L5\u2013S1");
        assertThat(editDoc.select("button[type=submit]").text()).contains("Save");
        assertThat(editDoc.select("button[hx-get=/patient/pain-management/procedures/" + procedureId
                                + "][hx-target=#edit-pain-procedure-form-" + procedureId
                                + "][hx-swap=outerHTML][hx-disabled-elt=this]")
                        .text())
                .contains("Cancel");

        // Single-card GET enforces auth, non-HTMX redirect, ownership 404, and skips FHIR calls
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}", procedureId)
                        .header("HX-Request", "true"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}", procedureId)
                        .cookie(session.cookie()))
                .hasStatus(302)
                .headers()
                .hasValue("Location", "/patient/pain-management");
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}", UUID.randomUUID())
                        .header("HX-Request", "true")
                        .cookie(session.cookie()))
                .hasStatus(404);
        PersistedEpicSession otherSession = persistEpicSession(
                otherPatient, "pain-proc-other-show", Instant.now().plusSeconds(600));
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}", procedureId)
                        .header("HX-Request", "true")
                        .cookie(otherSession.cookie()))
                .hasStatus(404);

        WIRE_MOCK.resetRequests();
        MvcTestResult restoredCard = mockMvc.get()
                .uri("/patient/pain-management/procedures/{id}", procedureId)
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(restoredCard).hasStatusOk();
        Document restoredDoc =
                JsoupAssertions.parseHtml(restoredCard.getResponse().getContentAsString());
        assertThat(restoredDoc.select("#pain-procedure-manual-" + procedureId
                        + "[data-pain-procedure-card][data-pain-source=MANUAL]"))
                .hasSize(1);
        assertThat(restoredDoc.select("[data-pain-procedure-source]").text()).isEqualTo("Entered by you");
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Procedure")));

        MvcTestResult updated = mockMvc.patch()
                .uri("/patient/pain-management/procedures/{id}", procedureId)
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("procedureType", "INTRACEPT_PROCEDURE")
                .param("spinalLevel", "L4, L5")
                .param("laterality", "")
                .param("procedureDate", today.minusDays(1).toString())
                .param("reliefLevel", "PARTIAL")
                .param("reliefDurationMode", "STILL_ACTIVE")
                .param("clinicName", "Penn Pain Medicine")
                .param("performerName", "")
                .exchange();
        assertThat(updated).hasStatusOk();
        Document updatedDoc = JsoupAssertions.parseHtml(updated.getResponse().getContentAsString());
        assertThat(updatedDoc.select("#toast-region [data-toast]").text()).contains("Outside procedure updated.");
        assertThat(updatedDoc.select("#pain-procedure-manual-" + procedureId).text())
                .contains("Basivertebral Nerve Ablation (Intracept)")
                .contains("L4, L5")
                .contains("Partial Relief")
                .contains("Still active")
                .doesNotContain("Dr. J. Morales, MD");

        // 4. Hard DELETE
        MvcTestResult deleted = mockMvc.delete()
                .uri("/patient/pain-management/procedures/{id}", procedureId)
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .exchange();
        assertThat(deleted).hasStatusOk();
        Document deletedDoc = JsoupAssertions.parseHtml(deleted.getResponse().getContentAsString());
        assertThat(deletedDoc.select("#toast-region [data-toast]").text()).contains("Outside procedure deleted.");
        assertThat(deletedDoc.select("#pain-procedure-manual-" + procedureId)).isEmpty();
        assertThat(manualProcedureRepository.findByIdAndPatientId(procedureId, patientId))
                .isEmpty();

        // 5. Audit allowlist check: zero PHI persisted (unauthenticated single-card GET also records ACCESS_DENIED)
        List<AuditEventEntity> audits = auditEventRepository.findAll();
        assertThat(audits)
                .extracting(AuditEventEntity::getEventType)
                .containsExactlyInAnyOrder(
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED,
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED,
                        AuditEventType.ACCESS_DENIED,
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_UPDATED,
                        AuditEventType.PAIN_MANAGEMENT_PROCEDURE_DELETED);
        for (AuditEventEntity audit : audits) {
            if (audit.getEventType() == AuditEventType.ACCESS_DENIED) {
                continue;
            }
            assertThat(audit.getDetails())
                    .containsKeys("procedureId", "procedureSource", "reliefLevel")
                    .doesNotContainKeys(
                            "procedureType",
                            "spinalLevel",
                            "laterality",
                            "clinicName",
                            "performerName",
                            "reliefStillActive",
                            "reliefDurationValue",
                            "reliefDurationUnit");
        }
    }

    @Test
    void manualProcedureValidationReturns422AndCrossPatientIdsReturn404BeforeValidation() throws Exception {
        SpineUserPrincipal patientA = persistedEpicPatient("Patient Proc A");
        SpineUserPrincipal patientB = persistedEpicPatient("Patient Proc B");
        PersistedEpicSession sessionA =
                persistEpicSession(patientA, "pain-proc-val-a", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        UUID patientBId = Objects.requireNonNull(patientB.patientUuid());
        PainManagementManualProcedureEntity patientBProc =
                manualProcedureRepository.saveAndFlush(new PainManagementManualProcedureEntity(
                        patientBId,
                        new PainManagementManualProcedureInput(
                                PainProcedureType.EPIDURAL_STEROID_INJECTION,
                                "L4\u2013L5",
                                SpinalLaterality.LEFT,
                                today.minusDays(15),
                                PainReliefLevel.SIGNIFICANT,
                                false,
                                4,
                                PainReliefDurationUnit.WEEKS,
                                "Private Clinic",
                                "Dr. B")));

        // Unknown enum, out-of-range date, oversized spinal level, contradictory NO_RELIEF duration -> 422
        MvcTestResult badCreate = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(sessionA.cookie())
                .param("procedureType", "BOGUS_TYPE")
                .param("spinalLevel", "L".repeat(65))
                .param("laterality", "SIDEWAYS")
                .param("procedureDate", today.plusDays(1).toString())
                .param("reliefLevel", "NO_RELIEF")
                .param("reliefDurationMode", "STILL_ACTIVE")
                .param("reliefDurationValue", "5")
                .param("reliefDurationUnit", "WEEKS")
                .param("clinicName", "C".repeat(256))
                .param("performerName", "P".repeat(256))
                .exchange();
        assertThat(badCreate)
                .hasStatus(422)
                .headers()
                .hasValue("HX-Retarget", "#new-pain-procedure-form")
                .hasValue("HX-Reswap", "outerHTML");
        Document badDoc = JsoupAssertions.parseHtml(badCreate.getResponse().getContentAsString());
        assertThat(badDoc.select("[data-pain-error=procedureType]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=spinalLevel]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=laterality]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=procedureDate]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=reliefDurationMode]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=clinicName]")).hasSize(1);
        assertThat(badDoc.select("[data-pain-error=performerName]")).hasSize(1);

        // Pre-1990 date, STILL_ACTIVE + duration, and WORE_OFF out of bounds -> 422
        MvcTestResult pre1990AndBounds = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(sessionA.cookie())
                .param("procedureType", "SACROILIAC_JOINT_INJECTION")
                .param("procedureDate", "1989-12-31")
                .param("reliefLevel", "PARTIAL")
                .param("reliefDurationMode", "WORE_OFF")
                .param("reliefDurationValue", "366")
                .param("reliefDurationUnit", "DAYS")
                .exchange();
        assertThat(pre1990AndBounds).hasStatus(422);
        Document boundsDoc =
                JsoupAssertions.parseHtml(pre1990AndBounds.getResponse().getContentAsString());
        assertThat(boundsDoc.select("[data-pain-error=procedureDate]")).hasSize(1);
        assertThat(boundsDoc.select("[data-pain-error=reliefDurationValue]")).hasSize(1);

        MvcTestResult stillActiveWithValue = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(sessionA.cookie())
                .param("procedureType", "EPIDURAL_STEROID_INJECTION")
                .param("procedureDate", today.minusDays(2).toString())
                .param("reliefLevel", "SIGNIFICANT")
                .param("reliefDurationMode", "STILL_ACTIVE")
                .param("reliefDurationValue", "2")
                .param("reliefDurationUnit", "MONTHS")
                .exchange();
        assertThat(stillActiveWithValue).hasStatus(422);
        assertThat(JsoupAssertions.parseHtml(stillActiveWithValue.getResponse().getContentAsString())
                        .select("[data-pain-error=reliefDurationValue]"))
                .hasSize(1);

        // Cross-patient GET edit, PATCH (even with invalid payload!), and DELETE all return 404
        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/procedures/{id}/edit", patientBProc.getId())
                        .header("HX-Request", "true")
                        .cookie(sessionA.cookie()))
                .hasStatus(404);
        assertThat(mockMvc.patch()
                        .uri("/patient/pain-management/procedures/{id}", patientBProc.getId())
                        .header("HX-Request", "true")
                        .with(csrf())
                        .cookie(sessionA.cookie())
                        .param("procedureType", "BOGUS")
                        .param("procedureDate", "bad-date")
                        .param("reliefLevel", "BOGUS"))
                .hasStatus(404);
        assertThat(mockMvc.delete()
                        .uri("/patient/pain-management/procedures/{id}", patientBProc.getId())
                        .header("HX-Request", "true")
                        .with(csrf())
                        .cookie(sessionA.cookie()))
                .hasStatus(404);
        assertThat(manualProcedureRepository.findByIdAndPatientId(patientBProc.getId(), patientBId))
                .isPresent();
    }

    @Test
    void procedureFhirOutageFailsClosedAndEmitsToastAfterCommitAndDemoStartsUnseeded() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "pain-proc-fail-closed-tok", Instant.now().plusSeconds(600));
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        UUID patientId = Objects.requireNonNull(patient.patientUuid());
        manualProcedureRepository.saveAndFlush(new PainManagementManualProcedureEntity(
                patientId,
                new PainManagementManualProcedureInput(
                        PainProcedureType.MILD_PROCEDURE,
                        "L4\u2013L5",
                        null,
                        today.minusDays(5),
                        PainReliefLevel.SIGNIFICANT,
                        true,
                        null,
                        null,
                        "Saved Outside Proc Clinic",
                        "Dr. M")));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Procedure"))
                .willReturn(aResponse().withStatus(500).withBody("UPSTREAM_PROC_FAIL")));

        MvcTestResult procOutage = mockMvc.get()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(procOutage).hasStatusOk();
        Document procOutageDoc =
                JsoupAssertions.parseHtml(procOutage.getResponse().getContentAsString());
        assertThat(procOutageDoc.select("[data-pain-procedures-error]")).hasSize(1);
        assertThat(procOutage.getResponse().getContentAsString())
                .doesNotContain("Saved Outside Proc Clinic")
                .doesNotContain("UPSTREAM_PROC_FAIL");

        // Post-commit FHIR refresh outage still renders fail-closed banner AND emits confirmation toastOob
        MvcTestResult createDuringOutage = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("procedureType", "INTRACEPT_PROCEDURE")
                .param("procedureDate", today.minusDays(1).toString())
                .param("reliefLevel", "PARTIAL")
                .param("reliefDurationMode", "NOT_SURE")
                .param("clinicName", "Proc Saved During Outage")
                .exchange();
        assertThat(createDuringOutage).hasStatusOk();
        Document createOutageDoc =
                JsoupAssertions.parseHtml(createDuringOutage.getResponse().getContentAsString());
        assertThat(createOutageDoc.select("[data-pain-procedures-error]")).hasSize(1);
        assertThat(createOutageDoc
                        .select("#toast-region[hx-swap-oob=innerHTML] [data-toast]")
                        .text())
                .contains("Outside procedure saved.");
        assertThat(manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(patientId))
                .extracting(PainManagementManualProcedureEntity::getClinicName)
                .contains("Proc Saved During Outage");

        // Demo mode starts unseeded and persists live mutations
        PatientEntity demoPatient = patientRepository.saveAndFlush(new PatientEntity(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_MRN_SYSTEM,
                DemoPersonaFixtures.MOCK_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_PATIENT_NAME));
        assertThat(manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(demoPatient.getId()))
                .isEmpty();

        SpineUserPrincipal demoPrincipal = SpineUserPrincipal.forMockPersona(
                demoPatient.getId(),
                demoPatient.getFhirPatientId(),
                "demo-patient",
                SpineUserPrincipal.ROLE_PATIENT,
                DemoPersonaFixtures.MOCK_PATIENT_NAME);
        var demoAuth =
                UsernamePasswordAuthenticationToken.authenticated(demoPrincipal, null, demoPrincipal.getAuthorities());
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Procedure")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult demoCreate = mockMvc.post()
                .uri("/patient/pain-management/procedures")
                .header("HX-Request", "true")
                .with(authentication(demoAuth))
                .with(csrf())
                .param("procedureType", "SACROILIAC_JOINT_INJECTION")
                .param("procedureDate", today.minusDays(8).toString())
                .param("reliefLevel", "MINIMAL")
                .param("reliefDurationMode", "WORE_OFF")
                .param("reliefDurationValue", "10")
                .param("reliefDurationUnit", "DAYS")
                .param("clinicName", "Demo Outside Procedure Clinic")
                .exchange();
        assertThat(demoCreate).hasStatusOk();
        assertThat(manualProcedureRepository.findByPatientIdOrderByProcedureDateDescCreatedAtDesc(demoPatient.getId()))
                .singleElement()
                .satisfies(row -> assertThat(row.getClinicName()).isEqualTo("Demo Outside Procedure Clinic"));
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-pain-" + UUID.randomUUID();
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

    private static String appointmentBundle(String... entries) {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + String.join(",", entries) + "]}";
    }

    private static String appointmentJson(
            String id,
            String status,
            Instant start,
            Instant end,
            String serviceType,
            String specialty,
            String description,
            String patientId,
            String practitionerId,
            String practitionerDisplay,
            String locationId,
            String locationDisplay) {
        return "{\"resource\":{\"resourceType\":\"Appointment\",\"id\":\""
                + id
                + "\",\"status\":\""
                + status
                + "\",\"start\":\""
                + start
                + "\",\"end\":\""
                + end
                + "\",\"description\":\""
                + description
                + "\",\"serviceCategory\":[{\"coding\":[{\"system\":\"http://terminology.hl7.org/CodeSystem/service-category\",\"code\":\"appointment\",\"display\":\"Appointment\"}],\"text\":\"Appointment\"}]"
                + ",\"serviceType\":[{\"text\":\""
                + serviceType
                + "\"}]"
                + ",\"specialty\":[{\"text\":\""
                + specialty
                + "\"}]"
                + ",\"participant\":["
                + "{\"actor\":{\"reference\":\"Patient/"
                + patientId
                + "\"},\"status\":\"accepted\"},"
                + "{\"actor\":{\"reference\":\"Practitioner/"
                + practitionerId
                + "\",\"display\":\""
                + practitionerDisplay
                + "\"},\"status\":\"accepted\"},"
                + "{\"actor\":{\"reference\":\"Location/"
                + locationId
                + "\",\"display\":\""
                + locationDisplay
                + "\"},\"status\":\"accepted\"}"
                + "]}}";
    }

    private static String practitionerJson(String id, String name) {
        return "{\"resourceType\":\"Practitioner\",\"id\":\""
                + id
                + "\",\"name\":[{\"use\":\"official\",\"text\":\""
                + name
                + "\"}]}";
    }

    private static String practitionerRoleBundle(String id, String practitionerId, String role, String specialty) {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[{\"resource\":{"
                + "\"resourceType\":\"PractitionerRole\",\"id\":\""
                + id
                + "\",\"practitioner\":{\"reference\":\"Practitioner/"
                + practitionerId
                + "\"},\"code\":[{\"text\":\""
                + role
                + "\"}],\"specialty\":[{\"text\":\""
                + specialty
                + "\"}]}}]}";
    }

    private static String locationJson(
            String id, String name, String line, String city, String state, String postal, String phone) {
        return "{\"resourceType\":\"Location\",\"id\":\""
                + id
                + "\",\"name\":\""
                + name
                + "\",\"address\":{\"line\":[\""
                + line
                + "\"],\"city\":\""
                + city
                + "\",\"state\":\""
                + state
                + "\",\"postalCode\":\""
                + postal
                + "\"},\"telecom\":[{\"system\":\"phone\",\"value\":\""
                + phone
                + "\"}]}";
    }

    private static String referralBundle(String... entries) {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + String.join(",", entries) + "]}";
    }

    private static String procedureBundle(String... entries) {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + String.join(",", entries) + "]}";
    }

    private static String medicationBundle(String... entries) {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + String.join(",", entries) + "]}";
    }

    private static String medicationJson(
            String id,
            String status,
            String intent,
            String category,
            String medicationText,
            String patientInstruction,
            String authoredOn,
            String requesterDisplay) {
        return "{\"resource\":{\"resourceType\":\"MedicationRequest\",\"id\":\""
                + id
                + "\",\"status\":\""
                + status
                + "\",\"intent\":\""
                + intent
                + "\",\"category\":[{\"coding\":[{\"system\":\"http://terminology.hl7.org/CodeSystem/medicationrequest-category\",\"code\":\""
                + category
                + "\"}]}],\"medicationCodeableConcept\":{\"text\":\""
                + medicationText
                + "\"},\"dosageInstruction\":[{\"patientInstruction\":\""
                + patientInstruction
                + "\"}],\"authoredOn\":\""
                + authoredOn
                + "\",\"requester\":{\"display\":\""
                + requesterDisplay
                + "\"}}}";
    }

    private static String procedureJson(
            String id,
            String status,
            String codeText,
            String performedDateTime,
            @org.jspecify.annotations.Nullable String practitionerId,
            @org.jspecify.annotations.Nullable String practitionerDisplay,
            @org.jspecify.annotations.Nullable String locationId,
            @org.jspecify.annotations.Nullable String locationDisplay) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"resource\":{\"resourceType\":\"Procedure\",\"id\":\"")
                .append(id)
                .append("\",\"status\":\"")
                .append(status)
                .append("\",\"code\":{\"text\":\"")
                .append(codeText)
                .append("\"},\"performedDateTime\":\"")
                .append(performedDateTime)
                .append("\"");
        if (practitionerId != null) {
            sb.append(",\"performer\":[{\"actor\":{\"reference\":\"Practitioner/")
                    .append(practitionerId)
                    .append("\"");
            if (practitionerDisplay != null) {
                sb.append(",\"display\":\"").append(practitionerDisplay).append("\"");
            }
            sb.append("}}]");
        }
        if (locationId != null) {
            sb.append(",\"location\":{\"reference\":\"Location/")
                    .append(locationId)
                    .append("\"");
            if (locationDisplay != null) {
                sb.append(",\"display\":\"").append(locationDisplay).append("\"");
            }
            sb.append("}");
        }
        sb.append("}}");
        return sb.toString();
    }

    private static String referralJson(
            String id,
            String status,
            String authoredOn,
            String category,
            String code,
            String requester,
            String performer) {
        return "{\"resource\":{\"resourceType\":\"ServiceRequest\",\"id\":\""
                + id
                + "\",\"status\":\""
                + status
                + "\",\"intent\":\"order\",\"authoredOn\":\""
                + authoredOn
                + "\",\"category\":[{\"text\":\""
                + category
                + "\"}],\"code\":{\"text\":\""
                + code
                + "\"},\"requester\":{\"display\":\""
                + requester
                + "\"},\"performer\":[{\"display\":\""
                + performer
                + "\"}]}}";
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
