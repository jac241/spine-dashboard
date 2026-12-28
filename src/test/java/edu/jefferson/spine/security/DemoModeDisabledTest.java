package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.fhir.EpicFhirOutpatientGateway;
import edu.jefferson.spine.fhir.EpicFhirPatientGateway;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.MockFhirOutpatientGateway;
import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies strict Epic-only deployments when {@code spine.demo.enabled=false}: demo endpoints,
 * login link, demo phase switcher, and mock FHIR gateways are all absent while live Epic OAuth2
 * remains active.
 */
@TestPropertySource(properties = "spine.demo.enabled=false")
class DemoModeDisabledTest extends AbstractWebIntegrationTest {

    @Autowired
    private ObjectProvider<MockFhirPatientGateway> mockPatientGatewayProvider;

    @Autowired
    private ObjectProvider<MockFhirOutpatientGateway> mockOutpatientGatewayProvider;

    @Autowired
    private ObjectProvider<EpicFhirPatientGateway> epicPatientGatewayProvider;

    @Autowired
    private ObjectProvider<EpicFhirOutpatientGateway> epicOutpatientGatewayProvider;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PatientIdentityService patientIdentityService;

    @Autowired
    private OutpatientCareService outpatientCareService;

    @Test
    void disablesMockGatewaysDemoEndpointsLoginLinkAndPhaseSwitcherWhileKeepingEpicActive() throws Exception {
        assertThat(mockPatientGatewayProvider.getIfAvailable()).isNull();
        assertThat(mockOutpatientGatewayProvider.getIfAvailable()).isNull();
        assertThat(epicPatientGatewayProvider.getIfAvailable()).isNotNull();
        assertThat(epicOutpatientGatewayProvider.getIfAvailable()).isNotNull();

        MvcTestResult login = mockMvc.get().uri("/login").exchange();
        assertThat(login).hasStatusOk();
        Document loginDoc = JsoupAssertions.parseHtml(login.getResponse().getContentAsString());
        assertThat(loginDoc.select("a[href=/oauth2/authorization/epic-patient]"))
                .isNotEmpty();
        assertThat(loginDoc.select("a[href=/demo/login]")).isEmpty();
        assertThat(loginDoc.select("a[href=/dev/login]")).isEmpty();

        assertThat(mockMvc.get().uri("/demo/login")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login");

        MvcTestResult oauthRedirect =
                mockMvc.get().uri("/oauth2/authorization/epic-patient").exchange();
        assertThat(oauthRedirect).hasStatus3xxRedirection();
        assertThat(oauthRedirect.getResponse().getRedirectedUrl())
                .contains("/oauth2/authorize")
                .contains("aud=")
                .contains("code_challenge_method=S256")
                .contains("code_challenge=")
                .doesNotContain("offline_access");

        String fhirId = "fhir-strict-" + UUID.randomUUID();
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
        Document shellDoc = JsoupAssertions.parseHtml(shell.getResponse().getContentAsString());
        assertThat(shellDoc.select("[data-demo-phase-switcher]")).isEmpty();
        assertThat(shellDoc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");

        assertThatThrownBy(() -> patientIdentityService.resolveOrProvisionPatient(
                        MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID,
                        "",
                        "urn:spine:demo",
                        "mock-patient-elena",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT,
                        FhirDataSource.DEMO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> outpatientCareService.loadOutpatientDashboard(
                        MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID, "Elena Vance", "", FhirDataSource.DEMO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");
    }
}
