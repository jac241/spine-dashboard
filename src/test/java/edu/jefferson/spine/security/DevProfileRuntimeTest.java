package edu.jefferson.spine.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.nio.charset.StandardCharsets;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code dev} runtime settings (session timeout, insecure localhost cookie, unhashed
 * static assets) while confirming Epic OAuth2 and {@code /demo/login} coexist on the same server.
 */
@ActiveProfiles("dev")
class DevProfileRuntimeTest extends AbstractWebIntegrationTest {

    @Autowired
    private Environment environment;

    @Test
    void devRuntimeOverridesAndSideBySideLoginAreActive() throws Exception {
        assertThat(environment.getProperty("server.servlet.session.timeout")).isEqualTo("30m");
        assertThat(environment.getProperty("spring.session.timeout")).isEqualTo("30m");
        assertThat(environment.getProperty("server.servlet.session.cookie.secure"))
                .isEqualTo("false");

        MvcTestResult login = mockMvc.get().uri("/login").exchange();
        assertThat(login).hasStatusOk();
        String loginHtml = login.getResponse().getContentAsString();
        assertThat(loginHtml).contains("href=\"/css/app.css\"").contains("src=\"/js/app.js\"");
        Document loginDoc = JsoupAssertions.parseHtml(loginHtml);
        assertThat(loginDoc.select("a[href=/oauth2/authorization/epic-patient]"))
                .isNotEmpty();
        assertThat(loginDoc.select("a[href=/demo/login]")).isNotEmpty();

        assertThat(mockMvc.get().uri("/css/app.css"))
                .hasStatusOk()
                .bodyText()
                .contains("bg-light-primary")
                .contains("wix-madefor-display");

        assertThat(mockMvc.get().uri("/fonts/wix-madefor-display-600.woff2")).hasStatusOk();

        String patientJson =
                new ClassPathResource("fhir/patient-with-mrn.json").getContentAsString(StandardCharsets.UTF_8);
        WIRE_MOCK.stubFor(get(urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody(patientJson)));

        MvcTestResult demoLogin = mockMvc.post()
                .uri("/demo/session")
                .param("persona", "patient")
                .with(csrf())
                .exchange();
        assertThat(demoLogin).hasStatus3xxRedirection().hasRedirectedUrl("/patient");
        String setCookie = demoLogin.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie)
                .isNotNull()
                .contains("JSESSIONID=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .doesNotContain("; Secure");
    }
}
