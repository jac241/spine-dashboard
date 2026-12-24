package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code dev,epic} enables mock clinician personas while keeping patient logins on real
 * Epic OAuth2.
 */
@ActiveProfiles({"dev", "epic"})
class DevEpicProfileTest extends AbstractWebIntegrationTest {

    @Test
    void devEpicShowsCliniciansOnlyAndBlocksMockPatient() throws Exception {
        MvcTestResult page = mockMvc.get().uri("/dev/login").exchange();
        assertThat(page).hasStatusOk();
        assertThat(page.getResponse().getContentAsString())
                .doesNotContain("Elena Vance")
                .contains("Dr. Marcus Thorne")
                .contains("Spine Care Coordinator");

        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "patient")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/dev/login?error=invalid_persona");

        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
    }
}
