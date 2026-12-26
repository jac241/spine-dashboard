package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code dev,mock} exposes all four mock personas (including scheduled {@code Elena Vance}
 * and unscheduled {@code Jordan Ellis}), persists distinct patient rows, renders the Demo Preview
 * phase switcher, and serves realistic outpatient Spine Visits and referral fragments offline.
 */
@ActiveProfiles({"dev", "mock"})
class DevMockProfileTest extends AbstractWebIntegrationTest {

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private Environment environment;

    @Test
    void devSessionTimeoutAndCookieSecureOverridesAreActive() {
        assertThat(environment.getProperty("server.servlet.session.timeout")).isEqualTo("30m");
        assertThat(environment.getProperty("spring.session.timeout")).isEqualTo("30m");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure"))
                .isEqualTo("false");
    }

    @Test
    void devLoginShowsAllFourPersonas() throws Exception {
        MvcTestResult result = mockMvc.get().uri("/dev/login").exchange();
        assertThat(result).hasStatusOk();
        String html = result.getResponse().getContentAsString();
        assertThat(html)
                .contains("Elena Vance")
                .contains("Jordan Ellis")
                .contains("Dr. Marcus Thorne")
                .contains("Spine Care Coordinator");
        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("form[action=/dev/session] input[name=_csrf]")).hasSize(4);
    }

    @Test
    void personaPostsAuthenticatePersistDistinctPatientsAndAudit() {
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient-unscheduled")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "navigator")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/navigator");

        assertThat(auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.LOGIN_SUCCESS))
                .hasSize(4);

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
    void devPatientShellAndFragmentsRenderScheduledAndUnscheduledPersonasWithoutSurgeryCopy() throws Exception {
        // Elena Vance (2 scheduled Spine Visits)
        MvcTestResult elenaLogin = mockMvc.post()
                .uri("/dev/session")
                .param("persona", "patient")
                .with(csrf())
                .exchange();
        assertThat(elenaLogin).hasStatus3xxRedirection().hasRedirectedUrl("/patient");
        Cookie elenaSessionCookie = elenaLogin.getResponse().getCookie("JSESSIONID");
        assertThat(elenaSessionCookie).isNotNull();
        String elenaSetCookie = elenaLogin.getResponse().getHeader("Set-Cookie");
        assertThat(elenaSetCookie)
                .isNotNull()
                .contains("JSESSIONID=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .doesNotContain("; Secure");
        Integer persistedSessions = jdbcTemplate.queryForObject("SELECT count(*) FROM spring_session", Integer.class);
        assertThat(persistedSessions).isEqualTo(1);

        MvcTestResult elenaShell =
                mockMvc.get().uri("/patient").cookie(elenaSessionCookie).exchange();
        assertThat(elenaShell).hasStatusOk();
        String shellHtml = elenaShell.getResponse().getContentAsString();
        Document shellDoc = JsoupAssertions.parseHtml(shellHtml);
        assertThat(shellDoc.select("[data-sync-pill]").text()).isEqualTo("Demo Mode");
        assertThat(shellDoc.select("[data-demo-phase-switcher]")).hasSize(1);
        assertThat(shellDoc.select("[data-demo-phase-switcher]").text())
                .contains("Outpatient")
                .contains("Pre-Op")
                .contains("Post-Op")
                .contains("Soon")
                .doesNotContainIgnoringCase("surgery");
        assertThat(shellDoc.select("#patient-status-banner")).hasSize(1);
        assertThat(shellDoc.select("#spine-visits").attr("hx-get")).isEqualTo("/patient/spine-visits");
        assertThat(shellDoc.select("#spine-visits").attr("hx-trigger")).isEqualTo("load");
        assertThat(shellDoc.select("[data-coming-soon-card]")).hasSize(3);
        assertThat(shellDoc.select("[data-coming-soon-section]").text())
                .contains("Physical Therapy")
                .contains("Pain Management")
                .contains("Symptom & Pain Mapper")
                .contains("Coming Soon")
                .doesNotContainIgnoringCase("surgery");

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

        // Jordan Ellis (unscheduled active spine referral)
        MvcTestResult jordanLogin = mockMvc.post()
                .uri("/dev/session")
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
    }

    @Test
    void devProfileDisablesAssetFingerprinting() throws Exception {
        MvcTestResult result = mockMvc.get().uri("/login").exchange();
        assertThat(result).hasStatusOk();
        assertThat(result.getResponse().getContentAsString())
                .contains("href=\"/css/app.css\"")
                .contains("src=\"/js/app.js\"");

        assertThat(mockMvc.get().uri("/css/app.css"))
                .hasStatusOk()
                .bodyText()
                .contains("bg-light-primary")
                .contains("wix-madefor-display");

        assertThat(mockMvc.get().uri("/fonts/wix-madefor-display-600.woff2")).hasStatusOk();
    }
}
