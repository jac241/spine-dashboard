package edu.jefferson.spine.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies calm waiting notice and lazy seeding behavior on {@code GET /demo/login} when
 * {@code spine.demo.auto-seed=true}.
 */
@TestPropertySource(properties = "spine.demo.auto-seed=true")
class DemoLoginWaitingNoticeTest extends AbstractWebIntegrationTest {

    @Test
    void showsCalmWaitingNoticeWhileDemoServerStartingAndClearsAfterSeeding() throws Exception {
        WIRE_MOCK.stubFor(
                post(urlEqualTo("/demo/FHIR/R4")).willReturn(aResponse().withStatus(503)));

        MvcTestResult waiting = mockMvc.get().uri("/demo/login").exchange();
        assertThat(waiting).hasStatusOk();
        String waitingHtml = waiting.getResponse().getContentAsString();
        Document waitingDoc = JsoupAssertions.parseHtml(waitingHtml);
        assertThat(waitingDoc.select("[data-demo-fhir-waiting]")).hasSize(1);
        assertThat(waitingHtml)
                .contains("Waiting for the demo FHIR server to start.")
                .doesNotContain("127.0.0.1:8088")
                .doesNotContain("Exception");

        // Clinician demos remain usable while HAPI is starting
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");

        // Once HAPI responds with 200, seeding succeeds once and waiting notice disappears
        WIRE_MOCK.resetAll();
        WIRE_MOCK.stubFor(post(urlEqualTo("/demo/FHIR/R4"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/fhir+json")
                        .withBody("{\"resourceType\":\"Bundle\",\"type\":\"transaction-response\",\"entry\":[]}")));

        MvcTestResult ready = mockMvc.get().uri("/demo/login").exchange();
        assertThat(ready).hasStatusOk();
        Document readyDoc = JsoupAssertions.parseHtml(ready.getResponse().getContentAsString());
        assertThat(readyDoc.select("[data-demo-fhir-waiting]")).isEmpty();

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo("/demo/FHIR/R4")).withHeader("Authorization", absent()));
    }
}
