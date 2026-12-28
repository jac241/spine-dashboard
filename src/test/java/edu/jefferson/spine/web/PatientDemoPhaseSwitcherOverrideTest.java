package edu.jefferson.spine.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies {@code spine.ui.demo-phase-switcher-enabled=false} can independently hide the 3-tab
 * Demo Preview care-phase switcher while {@code spine.demo.enabled} remains {@code true}.
 */
@TestPropertySource(properties = "spine.ui.demo-phase-switcher-enabled=false")
class PatientDemoPhaseSwitcherOverrideTest extends AbstractWebIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @Test
    void hidesDemoPhaseSwitcherWhenExplicitlyOverriddenWhileDemoLoginRemainsAvailable() throws Exception {
        assertThat(mockMvc.get().uri("/demo/login")).hasStatusOk();

        String fhirId = "fhir-switcher-" + UUID.randomUUID();
        PatientEntity entity = patientRepository.saveAndFlush(
                new PatientEntity(fhirId, "urn:oid:test", "MRN-" + UUID.randomUUID(), "Elena Vance"));
        OidcIdToken idToken = OidcIdToken.withTokenValue("secret-raw-id-token")
                .subject("sub-" + entity.getId())
                .claim("iss", WIRE_MOCK.baseUrl() + "/oauth2")
                .build();
        SpineUserPrincipal patient = SpineUserPrincipal.forEpicPatient(
                entity.getId(),
                fhirId,
                WIRE_MOCK.baseUrl() + "/oauth2",
                "sub-" + entity.getId(),
                "Patient/" + fhirId,
                "Elena Vance",
                idToken,
                null,
                Map.of("sub", "sub-" + entity.getId()));

        MvcTestResult shell = mockMvc.get()
                .uri("/patient")
                .with(oidcLogin().oidcUser(patient))
                .exchange();
        assertThat(shell).hasStatusOk();
        Document doc = JsoupAssertions.parseHtml(shell.getResponse().getContentAsString());
        assertThat(doc.select("[data-demo-phase-switcher]")).isEmpty();
    }
}
