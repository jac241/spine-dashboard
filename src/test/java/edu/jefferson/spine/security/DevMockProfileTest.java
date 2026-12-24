package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code dev,mock} exposes all three mock personas and emits {@code LOGIN_SUCCESS} audits.
 */
@ActiveProfiles({"dev", "mock"})
class DevMockProfileTest extends AbstractWebIntegrationTest {

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private Environment environment;

    @Test
    void devSessionTimeoutAndCookieSecureOverridesAreActive() {
        assertThat(environment.getProperty("server.servlet.session.timeout")).isEqualTo("30m");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure"))
                .isEqualTo("false");
    }

    @Test
    void devLoginShowsAllThreePersonas() throws Exception {
        MvcTestResult result = mockMvc.get().uri("/dev/login").exchange();
        assertThat(result).hasStatusOk();
        String html = result.getResponse().getContentAsString();
        assertThat(html).contains("Elena Vance").contains("Dr. Marcus Thorne").contains("Spine Care Coordinator");
        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("form[action=/dev/session] input[name=_csrf]")).hasSize(3);
    }

    @Test
    void personaPostsAuthenticateAndAudit() {
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient")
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
                .hasSize(3);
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
