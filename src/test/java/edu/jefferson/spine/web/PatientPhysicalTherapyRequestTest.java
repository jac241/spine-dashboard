package edu.jefferson.spine.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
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
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyEpicSessionRatingRepository;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionEntity;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionRepository;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefRating;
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
 * End-to-end request and WireMock integration tests for Physical Therapy logging endpoints:
 * {@code GET /summary}, {@code GET /sessions}, manual CRUD ({@code POST}, {@code GET /edit},
 * {@code PATCH}, {@code DELETE}), nested relief ratings ({@code PUT .../rating}), merged
 * reverse-chronological pagination, {@code COMPLETED_ONLY}, latest-rated summary metrics,
 * embedded autocomplete deduplication, audit events, CSP safety, and session/token error handling.
 */
class PatientPhysicalTherapyRequestTest extends AbstractWebIntegrationTest {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/New_York");
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PhysicalTherapyManualSessionRepository manualSessionRepository;

    @Autowired
    private PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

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
    void sessionsShellLoadsFingerprintedExternalScriptWithoutInlineHandlersOrFhirCalls() throws Exception {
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
        assertThat(doc.select("#pt-sessions").attr("hx-get")).isEqualTo("/patient/physical-therapy/sessions");
        assertThat(doc.select("#pt-sessions").attr("hx-trigger")).isEqualTo("load");
        assertThat(doc.select("[data-pt-skeleton]")).hasSize(1);
        assertThat(doc.select("#toast-region")).hasSize(1);
        assertThat(doc.select("script[src*=/js/pt-logging]").attr("src"))
                .matches("^/js/pt-logging(-[0-9a-f]{32})?\\.js$");
        assertNoInlineScriptsOrHandlers(doc);
        assertThat(html).doesNotContain("font-mono");
        assertThat(WIRE_MOCK.getAllServeEvents())
                .filteredOn(e -> "Bearer pt-shell-tok".equals(e.getRequest().getHeader("Authorization")))
                .isEmpty();
    }

    @Test
    void upcomingAndCompletedStateShowsInteractiveControlsWithoutFakePercentagesAndIgnoresPatientId() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "pt-elena-tok", Instant.now().plusSeconds(600));
        stubElenaPtFixtures();

        // Summary card: zero fabricated relief when unrated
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
        assertThat(summaryDoc.select("[data-pt-summary-relief]")).isEmpty();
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

        // Full fragment: interactive log form with Visit Date defaulted to today and other inputs blank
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
        assertThat(page1Doc.select("[data-pt-log-cta]").hasAttr("disabled")).isFalse();
        assertThat(page1Doc.select("[data-pt-autofill-badge]").text()).contains("Epic Auto-Fill Ready");
        assertThat(page1Doc.select("#pt-overview-relief").hasClass("hidden")).isTrue();

        Element dateInput = page1Doc.selectFirst("#new-pt-date");
        assertThat(dateInput).isNotNull();
        assertThat(dateInput.attr("value")).isEqualTo(LocalDate.now(CLINIC_ZONE).toString());
        assertThat(dateInput.attr("max")).isEqualTo(LocalDate.now(CLINIC_ZONE).toString());
        assertThat(dateInput.attr("min"))
                .isEqualTo(LocalDate.now(CLINIC_ZONE).minusDays(180).toString());
        assertThat(page1Doc.select("#new-pt-location").attr("value")).isEmpty();
        assertThat(page1Doc.select("#new-pt-provider").attr("value")).isEmpty();
        assertThat(page1Doc.select("#new-pt-type option[selected]")).isEmpty();
        assertThat(page1Doc.select("#new-pt-type option")).hasSize(9); // placeholder + 8 closed modalities
        assertThat(page1Doc.select("#new-pt-type").text()).contains("Unsure");

        // All completed Epic cards expose inline interactive relief form with Save + neutral Cancel initially hidden
        for (Element card : page1Doc.select("[data-pt-completed-card]")) {
            Element ratingForm = card.selectFirst("[data-pt-rating-form]");
            assertThat(ratingForm).isNotNull();
            assertThat(ratingForm.hasAttr("hx-disabled-elt")).isTrue();
            Element actionsRow = card.selectFirst("[data-pt-relief-actions]");
            assertThat(actionsRow).isNotNull();
            assertThat(actionsRow.hasClass("hidden")).isTrue();
            Element saveBtn = card.selectFirst("[data-pt-save-relief]");
            assertThat(saveBtn).isNotNull();
            assertThat(saveBtn.hasAttr("disabled")).isTrue();
            assertThat(saveBtn.text()).isEqualTo("Save");
            assertThat(saveBtn.select("svg.btn-spinner")).hasSize(1);
            Element cancelBtn = card.selectFirst("[data-pt-cancel-relief]");
            assertThat(cancelBtn).isNotNull();
            assertThat(cancelBtn.text()).isEqualTo("Cancel");
            assertThat(cancelBtn.className()).doesNotContain("bg-light-primary").doesNotContain("bg-light-secondary");
            assertThat(card.select("[data-pt-edit-trigger]")).isEmpty();
            assertThat(card.select("[data-pt-delete-trigger]")).isEmpty();
        }
        assertThat(page1Doc.select("#new-pt-form form").attr("hx-disabled-elt")).isNotEmpty();
        assertThat(page1Doc.select("#new-pt-form button[type=submit] svg.btn-spinner"))
                .hasSize(1);
        assertThat(page1Doc.select("[data-pt-show-more]").attr("hx-disabled-elt"))
                .isEqualTo("this");
        assertThat(page1Doc.select("[data-pt-show-more] svg.btn-spinner")).hasSize(1);
        assertThat(page1Html)
                .contains("Not yet rated")
                .contains("Epic Synced")
                .doesNotContain("Save Relief")
                .doesNotContain("+35%")
                .doesNotContain("+40%")
                .doesNotContain("font-mono");
    }

    @Test
    void manualCrudLifecycleAuditingValidationErrorsAndCrossPatientIsolation() throws Exception {
        SpineUserPrincipal maya = persistedEpicPatient("Maya Brooks");
        PersistedEpicSession mayaSession =
                persistEpicSession(maya, "pt-maya-crud", Instant.now().plusSeconds(600));
        SpineUserPrincipal other = persistedEpicPatient("Other Patient");
        PersistedEpicSession otherSession =
                persistEpicSession(other, "pt-other-crud", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment")).willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        LocalDate today = LocalDate.now(CLINIC_ZONE);

        // 1. Unseeded startup state: NO_RECORDS with zero fabricated percentages
        MvcTestResult initialRes = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .exchange();
        assertThat(initialRes).hasStatusOk();
        assertThat(initialRes.getResponse().getContentAsString())
                .contains("NO_RECORDS")
                .contains("No Epic PT Records Found")
                .doesNotContain("coming soon")
                .doesNotContain("data-toast");

        // 2. Validation failures return 422 with HX-Retarget: #new-pt-form
        assertCreateValidation422(
                mayaSession, today.plusDays(1).toString(), "UNSURE", "Clinic", "", "NO_CHANGE", "0", "visitDate");
        assertCreateValidation422(
                mayaSession, today.minusDays(181).toString(), "UNSURE", "Clinic", "", "NO_CHANGE", "0", "visitDate");
        assertCreateValidation422(
                mayaSession, today.toString(), "BAD_MODALITY", "Clinic", "", "NO_CHANGE", "0", "modality");
        assertCreateValidation422(mayaSession, today.toString(), "UNSURE", "   ", "", "NO_CHANGE", "0", "clinicName");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "A".repeat(256), "", "NO_CHANGE", "0", "clinicName");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "Clinic", "B".repeat(256), "NO_CHANGE", "0", "therapistName");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "Clinic", "", "IMPROVED", "0", "reliefPercent");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "Clinic", "", "IMPROVED", "42", "reliefPercent");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "Clinic", "", "NO_CHANGE", "20", "reliefPercent");
        assertCreateValidation422(
                mayaSession, today.toString(), "UNSURE", "Clinic", "", "WORSE", "10", "reliefPercent");

        // 3. Valid HTMX POST transitions Maya Brooks to COMPLETED_ONLY and hides "No Epic PT Records Found"
        MvcTestResult createdRes = mockMvc.post()
                .uri("/patient/physical-therapy/sessions")
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .param("visitDate", today.toString())
                .param("modality", "LUMBAR_STABILIZATION")
                .param("clinicName", "  Ivy Rehab — South Philly  ")
                .param("therapistName", "   ")
                .param("reliefOutcome", "IMPROVED")
                .param("reliefPercent", "40")
                .exchange();
        assertThat(createdRes).hasStatusOk();
        String createdHtml = createdRes.getResponse().getContentAsString();
        Document createdDoc = JsoupAssertions.parseHtml(createdHtml);
        assertNoInlineScriptsOrHandlers(createdDoc);
        assertThat(createdDoc.select("[data-pt-overview]").attr("data-pt-status"))
                .isEqualTo("COMPLETED_ONLY");
        assertToastOob(createdDoc, "PT visit saved to your chart.");
        assertThat(createdHtml)
                .contains("Entered by you")
                .contains("Ivy Rehab — South Philly")
                .contains("+40%")
                .doesNotContain("No Epic PT Records Found")
                .doesNotContain("font-mono");

        UUID mayaUuid = requirePatientUuid(maya);
        List<PhysicalTherapyManualSessionEntity> rows =
                manualSessionRepository.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        mayaUuid, today.minusDays(180));
        assertThat(rows).hasSize(1);
        PhysicalTherapyManualSessionEntity saved = rows.getFirst();
        assertThat(saved.getClinicName()).isEqualTo("Ivy Rehab — South Philly");
        assertThat(saved.getTherapistName()).isNull();
        UUID sessionId = saved.getId();

        // 4. Summary reflects COMPLETED_ONLY + +40%
        MvcTestResult summaryRes = mockMvc.get()
                .uri("/patient/physical-therapy/summary")
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .exchange();
        assertThat(summaryRes).hasStatusOk();
        assertThat(summaryRes.getResponse().getContentAsString())
                .contains("COMPLETED_ONLY")
                .contains("Not Scheduled")
                .contains("+40%");

        // 5. Cross-patient isolation returns 404 on edit, patch, delete, and rating
        assertThat(mockMvc.get()
                        .uri("/patient/physical-therapy/sessions/{id}/edit", sessionId)
                        .cookie(otherSession.cookie()))
                .hasStatus(404);
        assertThat(mockMvc.patch()
                        .uri("/patient/physical-therapy/sessions/{id}", sessionId)
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(otherSession.cookie())
                        .param("visitDate", today.toString())
                        .param("modality", "UNSURE")
                        .param("clinicName", "Hijack")
                        .param("reliefOutcome", "WORSE")
                        .param("reliefPercent", "0"))
                .hasStatus(404);
        assertThat(mockMvc.put()
                        .uri("/patient/physical-therapy/sessions/{id}/rating", sessionId)
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(otherSession.cookie())
                        .param("reliefOutcome", "NO_CHANGE")
                        .param("reliefPercent", "0"))
                .hasStatus(404);
        assertThat(mockMvc.delete()
                        .uri("/patient/physical-therapy/sessions/{id}", sessionId)
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(otherSession.cookie()))
                .hasStatus(404);

        // 6. Inline edit form + PATCH update to NO_CHANGE (0%)
        MvcTestResult editFormRes = mockMvc.get()
                .uri("/patient/physical-therapy/sessions/{id}/edit", sessionId)
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .exchange();
        assertThat(editFormRes).hasStatusOk();
        assertThat(editFormRes.getResponse().getContentAsString()).contains("edit-pt-form-" + sessionId);

        MvcTestResult updatedRes = mockMvc.patch()
                .uri("/patient/physical-therapy/sessions/{id}", sessionId)
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .param("visitDate", today.toString())
                .param("modality", "UNSURE")
                .param("clinicName", "Ivy Rehab — South Philly")
                .param("therapistName", "Dana Kim, PT")
                .param("reliefOutcome", "NO_CHANGE")
                .param("reliefPercent", "0")
                .exchange();
        assertThat(updatedRes).hasStatusOk();
        String updatedHtml = updatedRes.getResponse().getContentAsString();
        assertThat(updatedHtml).contains("0%").contains("Dana Kim, PT");
        assertToastOob(JsoupAssertions.parseHtml(updatedHtml), "PT visit updated.");

        // 7. Manual rating PUT returns single card + hx-swap-oob WORSE readout
        MvcTestResult ratingRes = mockMvc.put()
                .uri("/patient/physical-therapy/sessions/{id}/rating", sessionId)
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .param("reliefOutcome", "WORSE")
                .param("reliefPercent", "0")
                .exchange();
        assertThat(ratingRes).hasStatusOk();
        Document ratingDoc = JsoupAssertions.parseHtml(ratingRes.getResponse().getContentAsString());
        assertThat(ratingDoc.select("#pt-overview-relief").attr("hx-swap-oob")).isEqualTo("outerHTML");
        assertThat(ratingDoc.select("#pt-overview-relief").text()).contains("Worse");
        assertToastOob(ratingDoc, "Symptom relief saved.");

        // 8. Hard DELETE removes row and restores NO_RECORDS
        MvcTestResult deletedRes = mockMvc.delete()
                .uri("/patient/physical-therapy/sessions/{id}", sessionId)
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(mayaSession.cookie())
                .exchange();
        assertThat(deletedRes).hasStatusOk();
        String deletedHtml = deletedRes.getResponse().getContentAsString();
        assertThat(deletedHtml).contains("NO_RECORDS").contains("No Epic PT Records Found");
        assertToastOob(JsoupAssertions.parseHtml(deletedHtml), "PT visit deleted.");
        assertThat(manualSessionRepository.findById(sessionId)).isEmpty();

        // 9. Verify non-PHI audit trail across create/update/rate/delete
        List<AuditEventEntity> events = auditEventRepository.findAll();
        assertThat(events)
                .extracting(AuditEventEntity::getEventType)
                .contains(
                        AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED,
                        AuditEventType.PHYSICAL_THERAPY_SESSION_UPDATED,
                        AuditEventType.PHYSICAL_THERAPY_RELIEF_RATED,
                        AuditEventType.PHYSICAL_THERAPY_SESSION_DELETED);
        for (AuditEventEntity event : events) {
            assertThat(event.getPatientId()).isEqualTo(mayaUuid);
            assertThat(event.getActorSubject()).isNotEqualTo(mayaUuid.toString());
            if (event.getDetails() != null) {
                assertThat(event.getDetails()).doesNotContainKeys("clinicName", "therapistName", "notes");
            }
        }

        // 10. Non-HTMX POST returns 303 See Other
        assertThat(mockMvc.post()
                        .uri("/patient/physical-therapy/sessions")
                        .with(csrf())
                        .cookie(mayaSession.cookie())
                        .param("visitDate", today.toString())
                        .param("modality", "UNSURE")
                        .param("clinicName", "Direct Form Clinic")
                        .param("reliefOutcome", "NO_CHANGE")
                        .param("reliefPercent", "0"))
                .hasStatus(303)
                .headers()
                .hasValue("Location", "/patient/physical-therapy/sessions");
    }

    @Test
    void epicRatingOwnershipCheckMergedPaginationAndAutocompleteDeduplication() throws Exception {
        SpineUserPrincipal elena = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(elena, "pt-elena-merge", Instant.now().plusSeconds(600));
        stubElenaPtFixtures();

        UUID elenaUuid = requirePatientUuid(elena);
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        // Seed 2 manual sessions: 1 newer than all Epic visits, 1 duplicating an Epic clinic name
        manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                elenaUuid,
                today.minusDays(1),
                PhysicalTherapyModality.AQUATIC_THERAPY,
                "Ivy Rehab — South Philly",
                "Dana Kim, PT",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40)));
        manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                elenaUuid,
                today.minusDays(6),
                PhysicalTherapyModality.UNSURE,
                "moss-magee spine pt",
                "Duplicate Therapist",
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));

        // Merged page 1: 12 Epic + 2 manual = 14 total -> Visit #14..#10, 9 remaining
        MvcTestResult mergedRes = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .exchange();
        assertThat(mergedRes).hasStatusOk();
        String mergedHtml = mergedRes.getResponse().getContentAsString();
        Document mergedDoc = JsoupAssertions.parseHtml(mergedHtml);
        assertThat(mergedDoc.select("[data-pt-completed-card]"))
                .extracting(el -> el.attr("data-visit-number"))
                .containsExactly("14", "13", "12", "11", "10");
        assertThat(mergedDoc.select("[data-pt-completed-card]"))
                .extracting(el -> el.attr("data-pt-source"))
                .containsExactly("MANUAL", "EPIC", "MANUAL", "EPIC", "EPIC");
        assertThat(mergedDoc.select("[data-pt-show-more]").text()).contains("Show More (9 remaining)");
        assertThat(mergedDoc.select("#pt-overview-relief").text()).contains("+40%");

        // Autocomplete deduplication: "Moss-Magee Spine PT" appears once with Epic badge, "Ivy Rehab" with Recent
        List<Element> options = mergedDoc.select("[data-pt-location-dropdown] [data-pt-location-option]");
        assertThat(options)
                .extracting(el -> el.attr("data-clinic"))
                .contains("Moss-Magee Spine PT", "Ivy Rehab — South Philly");
        long mossCount = options.stream()
                .filter(el -> "moss-magee spine pt".equalsIgnoreCase(el.attr("data-clinic")))
                .count();
        assertThat(mossCount).isEqualTo(1);
        Element mossOption = options.stream()
                .filter(el -> "Moss-Magee Spine PT".equals(el.attr("data-clinic")))
                .findFirst()
                .orElseThrow();
        assertThat(mossOption.text()).contains("Epic").contains("1513 Race St");

        Element ivyOption = options.stream()
                .filter(el -> "Ivy Rehab — South Philly".equals(el.attr("data-clinic")))
                .findFirst()
                .orElseThrow();
        assertThat(ivyOption.text()).contains("Recent").contains("Entered by you");

        // Epic rating PUT rejects invalid syntax, unowned ID, and booked (non-fulfilled) appointment
        assertThat(mockMvc.put()
                        .uri("/patient/physical-therapy/epic-sessions/{id}/rating", "bad_id!")
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(session.cookie())
                        .param("reliefOutcome", "IMPROVED")
                        .param("reliefPercent", "25"))
                .hasStatus(404);
        assertThat(mockMvc.put()
                        .uri("/patient/physical-therapy/epic-sessions/{id}/rating", "other-patients-appt")
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(session.cookie())
                        .param("reliefOutcome", "IMPROVED")
                        .param("reliefPercent", "25"))
                .hasStatus(404);
        assertThat(mockMvc.put()
                        .uri("/patient/physical-therapy/epic-sessions/{id}/rating", "mock-appt-elena-pt")
                        .with(csrf())
                        .header("HX-Request", "true")
                        .cookie(session.cookie())
                        .param("reliefOutcome", "IMPROVED")
                        .param("reliefPercent", "25"))
                .hasStatus(404);

        // Valid Epic rating PUT persists, keeps FHIR title untouched, and emits hx-swap-oob
        MvcTestResult epicRateRes = mockMvc.put()
                .uri("/patient/physical-therapy/epic-sessions/{id}/rating", "mock-appt-elena-pt-past-01")
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .param("reliefOutcome", "IMPROVED")
                .param("reliefPercent", "65")
                .exchange();
        assertThat(epicRateRes).hasStatusOk();
        String epicRateHtml = epicRateRes.getResponse().getContentAsString();
        assertThat(epicRateHtml)
                .contains("McKenzie Extension &amp; Core")
                .contains("65% better")
                .contains("hx-swap-oob=\"outerHTML\"")
                .contains("+40%"); // Latest rated is still manual Visit #14 (newer than past-01)
        assertToastOob(JsoupAssertions.parseHtml(epicRateHtml), "Symptom relief saved.");
        assertThat(epicSessionRatingRepository.findByPatientIdAndFhirAppointmentId(
                        elenaUuid, "mock-appt-elena-pt-past-01"))
                .isPresent();
    }

    @Test
    void handles401SessionInvalidationAndFullFragment500RetryEvenWhenManualRowsExist() throws Exception {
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

        // Epic 500 fails the full fragment with retry banner (no degraded manual-only fallback)
        WIRE_MOCK.resetAll();
        SpineUserPrincipal patient500 = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session500 =
                persistEpicSession(patient500, "pt-500-secret", Instant.now().plusSeconds(600));
        manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                requirePatientUuid(patient500),
                LocalDate.now(CLINIC_ZONE),
                PhysicalTherapyModality.UNSURE,
                "Saved Manual Clinic",
                null,
                PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .willReturn(aResponse().withStatus(500).withBody("RAW_INTERNAL_FAILURE")));

        MvcTestResult sessionsErr = mockMvc.get()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .cookie(session500.cookie())
                .exchange();
        assertThat(sessionsErr).hasStatusOk();
        assertThat(sessionsErr.getResponse().getContentAsString())
                .contains("Try Again")
                .doesNotContain("Saved Manual Clinic")
                .doesNotContain("RAW_INTERNAL_FAILURE")
                .doesNotContain("pt-500-secret");
    }

    private void assertCreateValidation422(
            PersistedEpicSession session,
            String visitDate,
            String modality,
            String clinicName,
            String therapistName,
            String reliefOutcome,
            String reliefPercent,
            String expectedErrorField)
            throws Exception {
        MvcTestResult res = mockMvc.post()
                .uri("/patient/physical-therapy/sessions")
                .with(csrf())
                .header("HX-Request", "true")
                .cookie(session.cookie())
                .param("visitDate", visitDate)
                .param("modality", modality)
                .param("clinicName", clinicName)
                .param("therapistName", therapistName)
                .param("reliefOutcome", reliefOutcome)
                .param("reliefPercent", reliefPercent)
                .exchange();
        assertThat(res).hasStatus(422).headers().hasValue("HX-Retarget", "#new-pt-form");
        Document doc = JsoupAssertions.parseHtml(res.getResponse().getContentAsString());
        assertThat(doc.select("[data-pt-error=" + expectedErrorField + "]"))
                .as("Expected validation error for field %s", expectedErrorField)
                .isNotEmpty();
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

    private static void assertToastOob(Document doc, String expectedMessage) {
        Element toastRegion = doc.selectFirst("#toast-region");
        assertThat(toastRegion).isNotNull();
        assertThat(toastRegion.attr("hx-swap-oob")).isEqualTo("innerHTML");
        Element toast = toastRegion.selectFirst("[data-toast]");
        assertThat(toast).isNotNull();
        assertThat(toast.text()).contains(expectedMessage);
    }

    private static void assertNoInlineScriptsOrHandlers(Document doc) {
        assertThat(doc.select("script:not([src])")).isEmpty();
        assertThat(doc.select("[onclick], [oninput], [onfocus], [onmousedown], [onchange]"))
                .isEmpty();
    }

    private static UUID requirePatientUuid(SpineUserPrincipal principal) {
        UUID uuid = principal.patientUuid();
        assertThat(uuid).isNotNull();
        return uuid;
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
