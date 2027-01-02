package edu.jefferson.spine.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import edu.jefferson.spine.fhir.DemoFhirSeeder;
import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirClientFactory;
import edu.jefferson.spine.fhir.HapiFhirOutpatientGateway;
import edu.jefferson.spine.fhir.HapiFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitRepository;
import edu.jefferson.spine.painmanagement.PainProcedureService;
import edu.jefferson.spine.painmanagement.PainVisitService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Verifies strict Epic-only deployments when {@code spine.demo.enabled=false}: demo endpoints,
 * login link, demo phase switcher, and {@link DemoFhirSeeder} are all absent,
 * {@link FhirClientFactory} rejects {@link FhirCallContext#demo()}, and single HAPI gateways plus
 * live Epic OAuth2 remain active.
 */
@TestPropertySource(properties = "spine.demo.enabled=false")
class DemoModeDisabledTest extends AbstractWebIntegrationTest {

    @Autowired
    private ObjectProvider<DemoFhirSeeder> demoFhirSeederProvider;

    @Autowired
    private ObjectProvider<HapiFhirPatientGateway> patientGatewayProvider;

    @Autowired
    private ObjectProvider<HapiFhirOutpatientGateway> outpatientGatewayProvider;

    @Autowired
    private FhirClientFactory fhirClientFactory;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PatientIdentityService patientIdentityService;

    @Autowired
    private OutpatientCareService outpatientCareService;

    @Autowired
    private PhysicalTherapyService physicalTherapyService;

    @Autowired
    private PainVisitService painVisitService;

    @Autowired
    private PainProcedureService painProcedureService;

    @Autowired
    private PainManagementManualVisitRepository painManualVisitRepository;

    @Test
    void disablesDemoSeederEndpointsLoginLinkAndDemoRoutingWhileKeepingEpicActive() throws Exception {
        assertThat(demoFhirSeederProvider.getIfAvailable()).isNull();
        assertThat(patientGatewayProvider.getIfAvailable()).isNotNull();
        assertThat(outpatientGatewayProvider.getIfAvailable()).isNotNull();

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

        assertThatThrownBy(() -> fhirClientFactory.newClient(FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> patientIdentityService.resolveOrProvisionPatient(
                        DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                        FhirCallContext.demo(),
                        "urn:spine:demo",
                        "mock-patient-elena",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> outpatientCareService.loadSchedule(
                        DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> physicalTherapyService.loadSummary(
                        entity.getId(), DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> painVisitService.loadVisits(
                        entity.getId(), DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        assertThatThrownBy(() -> painProcedureService.loadProcedures(
                        entity.getId(), DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, FhirCallContext.demo()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spine.demo.enabled=false");

        // Surviving demo session principal is rejected BEFORE reading edit forms or writing manual visits
        LocalDate clinicToday = LocalDate.now(ZoneId.of("America/New_York"));
        PainManagementManualVisitEntity existingVisit =
                painManualVisitRepository.saveAndFlush(new PainManagementManualVisitEntity(
                        entity.getId(), clinicToday.plusDays(2), null, "Existing Clinic", null, null));
        SpineUserPrincipal survivingDemo = SpineUserPrincipal.forMockPersona(
                entity.getId(), fhirId, "demo-patient", SpineUserPrincipal.ROLE_PATIENT, "Elena Vance");
        var survivingDemoAuth =
                UsernamePasswordAuthenticationToken.authenticated(survivingDemo, null, survivingDemo.getAuthorities());

        assertThat(mockMvc.get()
                        .uri("/patient/pain-management/visits/{id}/edit", existingVisit.getId())
                        .header("HX-Request", "true")
                        .with(authentication(survivingDemoAuth)))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(mockMvc.post()
                        .uri("/patient/pain-management/visits")
                        .header("HX-Request", "true")
                        .with(authentication(survivingDemoAuth))
                        .with(csrf())
                        .param("visitDate", clinicToday.plusDays(3).toString())
                        .param("clinicName", "Must Not Persist"))
                .hasStatus(401)
                .headers()
                .hasValue("HX-Redirect", "/login?error=session_expired");
        assertThat(painManualVisitRepository.findByPatientIdOrderByVisitDateDescCreatedAtDesc(entity.getId()))
                .extracting(PainManagementManualVisitEntity::getClinicName)
                .containsExactly("Existing Clinic");
    }
}
