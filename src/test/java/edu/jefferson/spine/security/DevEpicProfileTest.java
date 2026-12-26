package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code dev,epic} enables mock clinician personas while excluding and rejecting both
 * mock patient personas so patient logins exercise real Epic OAuth2.
 */
@ActiveProfiles({"dev", "epic"})
class DevEpicProfileTest extends AbstractWebIntegrationTest {

    @Test
    void devEpicShowsCliniciansOnlyAndRejectsBothMockPatientPersonasWith403() throws Exception {
        MvcTestResult page = mockMvc.get().uri("/dev/login").exchange();
        assertThat(page).hasStatusOk();
        String html = page.getResponse().getContentAsString();
        assertThat(html)
                .doesNotContain("Elena Vance")
                .doesNotContain("Jordan Ellis")
                .contains("Dr. Marcus Thorne")
                .contains("Spine Care Coordinator");
        Document doc = JsoupAssertions.parseHtml(html);
        assertThat(doc.select("form[action=/dev/session] input[name=_csrf]")).hasSize(2);

        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient")
                        .with(csrf()))
                .hasStatus(403);

        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient-unscheduled")
                        .with(csrf()))
                .hasStatus(403);

        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
    }
}
