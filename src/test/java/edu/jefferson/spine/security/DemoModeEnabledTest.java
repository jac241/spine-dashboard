package edu.jefferson.spine.security;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import ca.uhn.fhir.context.FhirContext;
import edu.jefferson.spine.audit.AuditEventEntity;
import edu.jefferson.spine.audit.AuditEventRepository;
import edu.jefferson.spine.audit.AuditEventType;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import edu.jefferson.spine.support.JsoupAssertions;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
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
 * Verifies default {@code prod} deployment with {@code spine.demo.enabled=true} runs live Epic
 * SMART OAuth2 and all six demo personas side-by-side on the same server instance with dual-path
 * routing ({@code /epic/FHIR/R4} with bearer token vs. {@code /demo/FHIR/R4} with zero
 * {@code Authorization} header) and calm outage redirects.
 */
class DemoModeEnabledTest extends AbstractWebIntegrationTest {

    private static final Pattern STANDALONE_SURGERY = Pattern.compile("\\bsurgery\\b", Pattern.CASE_INSENSITIVE);
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private FhirContext fhirContext;

    @Test
    void loginLinksToDemoLoginAndDemoLoginShowsAllSixPersonas() throws Exception {
        MvcTestResult login = mockMvc.get().uri("/login").exchange();
        assertThat(login).hasStatusOk();
        Document loginDoc = JsoupAssertions.parseHtml(login.getResponse().getContentAsString());
        assertThat(loginDoc.select("a[href=/oauth2/authorization/epic-patient]"))
                .isNotEmpty();
        assertThat(loginDoc.select("a[href=/demo/login]")).isNotEmpty();
        assertThat(loginDoc.select("a[href=/dev/login]")).isEmpty();

        MvcTestResult demoLogin = mockMvc.get().uri("/demo/login").exchange();
        assertThat(demoLogin).hasStatusOk();
        String html = demoLogin.getResponse().getContentAsString();
        assertThat(html)
                .contains("Elena Vance")
                .contains("Jordan Ellis")
                .contains("Robert Chen")
                .contains("Maya Brooks")
                .contains("Dr. Marcus Thorne")
                .contains("Spine Care Coordinator");
        Document demoDoc = JsoupAssertions.parseHtml(html);
        assertThat(demoDoc.select("form[action=/demo/session] input[name=_csrf]"))
                .hasSize(6);
        assertThat(demoDoc.select("form[action=/demo/session] input[name=persona][value=patient-surgery]"))
                .hasSize(1);
        assertThat(demoDoc.select("form[action=/demo/session] input[name=persona][value=patient-no-pt]"))
                .hasSize(1);
    }

    @Test
    void allSixPersonasSignInWithCsrfPersistDistinctPatientsAndAuditDemoPersona() {
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_PATIENT_NAME);
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME);
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME);
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_NO_PT_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME);

        assertThat(mockMvc.post().uri("/demo/session").param("persona", "patient"))
                .hasStatus(403);

        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient-unscheduled")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient-surgery")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient-no-pt")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/patient");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/surgeon");
        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "navigator")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/navigator");

        List<AuditEventEntity> loginEvents =
                auditEventRepository.findByEventTypeOrderByOccurredAtDesc(AuditEventType.LOGIN_SUCCESS);
        assertThat(loginEvents).hasSize(6);
        assertThat(loginEvents).allSatisfy(event -> {
            Map<String, Object> details = event.getDetails();
            assertThat(details).isNotNull().containsEntry("authMethod", "demo_persona");
        });

        List<PatientEntity> patients = patientRepository.findAll();
        assertThat(patients).hasSize(4);
        assertThat(patients)
                .extracting(PatientEntity::getFhirPatientId)
                .containsExactlyInAnyOrder(
                        DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID);
        assertThat(patients)
                .extracting(PatientEntity::getMrnValue)
                .containsExactlyInAnyOrder(
                        DemoPersonaFixtures.MOCK_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_MRN);

        WIRE_MOCK.verify(
                getRequestedFor(urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                        .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(getRequestedFor(
                        urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID))
                .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(
                getRequestedFor(urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                        .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(
                getRequestedFor(urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID))
                        .withHeader("Authorization", absent()));
    }

    @Test
    void demoPatientSessionRedirectsCalmlyWhenDemoFhirServerUnavailable() throws Exception {
        WIRE_MOCK.stubFor(get(urlEqualTo("/demo/FHIR/R4/Patient/" + DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                .willReturn(aResponse().withStatus(503).withBody("RAW_INTERNAL_ERROR")));

        assertThat(mockMvc.post()
                        .uri("/demo/session")
                        .param("persona", "patient-surgery")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/demo/login?error=demo_fhir_unavailable");

        MvcTestResult errorPage =
                mockMvc.get().uri("/demo/login?error=demo_fhir_unavailable").exchange();
        assertThat(errorPage).hasStatusOk();
        assertThat(errorPage.getResponse().getContentAsString())
                .contains("The demo FHIR server is still starting or temporarily unreachable.")
                .doesNotContain("RAW_INTERNAL_ERROR")
                .doesNotContain("127.0.0.1:8088");
    }

    @Test
    void legacyDevRoutesAreUnmapped() {
        assertThat(mockMvc.get().uri("/dev/login")).hasStatus3xxRedirection().hasRedirectedUrl("/login");
        assertThat(mockMvc.post()
                        .uri("/dev/session")
                        .param("persona", "surgeon")
                        .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/login");
    }

    @Test
    void sameServerRoutesEpicWithBearerTokenAndDemoPersonasWithoutAuthorizationHeader() throws Exception {
        // 1. Live Epic session routes to /epic/FHIR/R4 with Bearer token
        SpineUserPrincipal epicPatient = persistedEpicPatient("Elena Epic");
        Cookie epicCookie = persistEpicSessionCookie(
                epicPatient, "epic-live-token", Instant.now().plusSeconds(600));
        stubOutpatientFixtures("/epic/FHIR/R4");

        MvcTestResult epicShell =
                mockMvc.get().uri("/patient").cookie(epicCookie).exchange();
        assertThat(epicShell).hasStatusOk();
        Document epicShellDoc =
                JsoupAssertions.parseHtml(epicShell.getResponse().getContentAsString());
        assertThat(epicShellDoc.select("[data-sync-pill]").text()).isEqualTo("MyChart Synced");
        assertThat(epicShellDoc.select("[data-demo-phase-switcher]")).hasSize(1);

        MvcTestResult epicFragment = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(epicCookie)
                .exchange();
        assertThat(epicFragment).hasStatusOk();
        Document epicDoc = JsoupAssertions.parseHtml(epicFragment.getResponse().getContentAsString());
        assertThat(epicDoc.select("[data-visit-card]")).hasSize(3);
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withHeader("Authorization", equalTo("Bearer epic-live-token"))
                .withQueryParam("patient", equalTo(epicPatient.fhirPatientId()))
                .withQueryParam("service-category", equalTo("appointment")));

        // 2. Demo sessions on the exact same running server route strictly to /demo/FHIR/R4 with ZERO Authorization
        WIRE_MOCK.resetAll();
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_PATIENT_NAME);
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME);
        stubDemoPatient(
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN,
                DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME);
        stubElenaDemoVisits();
        stubJordanDemoReferral();
        stubRobertDemoSurgery();

        // Elena Vance -> Visit Scheduled (zero surgery copy)
        Cookie elenaSessionCookie = loginDemoPersona("patient");
        MvcTestResult elenaShell =
                mockMvc.get().uri("/patient").cookie(elenaSessionCookie).exchange();
        assertThat(elenaShell).hasStatusOk();
        Document shellDoc = JsoupAssertions.parseHtml(elenaShell.getResponse().getContentAsString());
        assertThat(shellDoc.select("[data-sync-pill]").text()).isEqualTo("Demo Mode");
        assertThat(shellDoc.select("#pt-summary").attr("hx-get")).isEqualTo("/patient/physical-therapy/summary");
        assertThat(shellDoc.select("#pain-management-summary").attr("hx-get"))
                .isEqualTo("/patient/pain-management/summary");
        assertThat(shellDoc.select("[data-coming-soon-card]")).hasSize(1);
        assertThat(shellDoc.select("[data-coming-soon-card=physical-therapy]")).isEmpty();
        assertThat(shellDoc.select("[data-coming-soon-card=pain-management]")).isEmpty();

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

        // Jordan Ellis -> Ready to Schedule
        Cookie jordanSessionCookie = loginDemoPersona("patient-unscheduled");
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
        assertThat(jordanDoc.select("[data-status-banner]").text()).doesNotContainIgnoringCase("surgery");
        assertThat(jordanHtml)
                .contains("Ready to Schedule")
                .contains("Active Spine Referral on File")
                .contains("Neurosurgery Spine Consultation")
                .contains("Call to Schedule")
                .contains("1-800-JEFF-NOW")
                .contains("tel:18005333669")
                .doesNotContain("Moss-Magee")
                .doesNotContainPattern(STANDALONE_SURGERY);

        // Robert Chen -> Surgery Scheduled
        Cookie robertSessionCookie = loginDemoPersona("patient-surgery");
        MvcTestResult robertFragment = mockMvc.get()
                .uri("/patient/spine-visits")
                .header("HX-Request", "true")
                .cookie(robertSessionCookie)
                .exchange();
        assertThat(robertFragment).hasStatusOk();
        String robertHtml = robertFragment.getResponse().getContentAsString();
        assertThat(robertHtml).contains("Surgery Scheduled");

        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID))
                .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(getRequestedFor(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("surgery"))
                .withHeader("Authorization", absent()));
        WIRE_MOCK.verify(0, getRequestedFor(urlPathEqualTo("/epic/FHIR/R4/Appointment")));
    }

    private Cookie loginDemoPersona(String persona) {
        MvcTestResult login = mockMvc.post()
                .uri("/demo/session")
                .param("persona", persona)
                .with(csrf())
                .exchange();
        assertThat(login).hasStatus3xxRedirection().hasRedirectedUrl("/patient");
        Cookie cookie = login.getResponse().getCookie("JSESSIONID");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private void stubDemoPatient(String id, String mrn, String displayName) {
        Patient patient = new Patient();
        patient.setId(id);
        patient.addIdentifier(new Identifier()
                .setSystem(DemoPersonaFixtures.MOCK_MRN_SYSTEM)
                .setValue(mrn)
                .setType(new CodeableConcept()
                        .addCoding(new Coding(
                                "http://terminology.hl7.org/CodeSystem/v2-0203", "MR", "Medical Record Number"))));
        patient.addName(new HumanName().setUse(HumanName.NameUse.OFFICIAL).setText(displayName));
        WIRE_MOCK.stubFor(get(urlEqualTo("/demo/FHIR/R4/Patient/" + id))
                .willReturn(jsonOk(fhirContext.newJsonParser().encodeResourceToString(patient))));
    }

    private void stubElenaDemoVisits() throws IOException {
        LocalDate base = LocalDate.now(ZoneId.of("America/New_York"));
        String d1 = ZonedDateTime.of(base.plusDays(5), java.time.LocalTime.of(10, 30), ZoneId.of("America/New_York"))
                .toInstant()
                .toString();
        String d1End = ZonedDateTime.of(base.plusDays(5), java.time.LocalTime.of(11, 0), ZoneId.of("America/New_York"))
                .toInstant()
                .toString();
        String d2 = ZonedDateTime.of(base.plusDays(14), java.time.LocalTime.of(14, 0), ZoneId.of("America/New_York"))
                .toInstant()
                .toString();
        String d2End =
                ZonedDateTime.of(base.plusDays(14), java.time.LocalTime.of(14, 30), ZoneId.of("America/New_York"))
                        .toInstant()
                        .toString();

        String clinicBundle = """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "Appointment",
                        "id": "mock-appt-elena-md",
                        "status": "booked",
                        "serviceCategory": [{"coding": [{"system": "http://terminology.hl7.org/CodeSystem/service-category", "code": "appointment"}]}],
                        "serviceType": [{"text": "Spine Consultation"}],
                        "specialty": [{"text": "Orthopedic Spine"}],
                        "description": "Follow-up & imaging review",
                        "start": "%s",
                        "end": "%s",
                        "participant": [
                          {"actor": {"reference": "Patient/mock-elena-vance"}, "status": "accepted"},
                          {"actor": {"reference": "Practitioner/mock-prac-thorne", "display": "Dr. Marcus Thorne, MD"}, "status": "accepted"},
                          {"actor": {"reference": "Location/mock-loc-jefferson-spine", "display": "Jefferson Spine Clinic"}, "status": "accepted"}
                        ]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Appointment",
                        "id": "mock-appt-elena-pa",
                        "status": "booked",
                        "serviceCategory": [{"coding": [{"system": "http://terminology.hl7.org/CodeSystem/service-category", "code": "appointment"}]}],
                        "serviceType": [{"text": "Spine Telehealth Follow-Up"}],
                        "specialty": [{"text": "Orthopedic Spine"}],
                        "appointmentType": {"coding": [{"system": "http://terminology.hl7.org/CodeSystem/v2-0276", "code": "VIDEO", "display": "Video Visit"}]},
                        "description": "Care plan & recovery check-in",
                        "start": "%s",
                        "end": "%s",
                        "participant": [
                          {"actor": {"reference": "Patient/mock-elena-vance"}, "status": "accepted"},
                          {"actor": {"reference": "Practitioner/mock-prac-patel", "display": "Maya Patel, PA-C"}, "status": "accepted"},
                          {"actor": {"reference": "Location/mock-loc-jefferson-video", "display": "Jefferson Video Visit — Spine"}, "status": "accepted"}
                        ]
                      }
                    }
                  ]
                }
                """.formatted(d1, d1End, d2, d2End);

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(clinicBundle)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Practitioner/mock-prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("mock-prac-thorne"))
                .willReturn(jsonOk("""
                        {
                          "resourceType": "Bundle",
                          "type": "searchset",
                          "entry": [
                            {
                              "resource": {
                                "resourceType": "PractitionerRole",
                                "id": "mock-role-thorne",
                                "practitioner": {"reference": "Practitioner/mock-prac-thorne"},
                                "code": [{"text": "Attending Spine Surgeon"}],
                                "specialty": [{"text": "Orthopedic Spine"}],
                                "location": [{"reference": "Location/mock-loc-jefferson-spine", "display": "Jefferson Spine Clinic"}]
                              }
                            }
                          ]
                        }
                        """)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Practitioner/mock-prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("mock-prac-patel"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Location/mock-loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Location/mock-loc-jefferson-video"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));
    }

    private void stubJordanDemoReferral() throws IOException {
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID))
                .willReturn(jsonOk(loadFixture("fhir/service-requests-bundle.json"))));
    }

    private void stubRobertDemoSurgery() throws IOException {
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Appointment"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-surgery-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/Practitioner/prac-eye"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-eye"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/demo/FHIR/R4/ServiceRequest"))
                .withQueryParam("patient", equalTo(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
    }

    private void stubOutpatientFixtures(String basePath) throws IOException {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(loadFixture("fhir/appointments-clinic-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Practitioner/prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-patel"))
                .willReturn(jsonOk("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}")));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(basePath + "/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-epic-" + UUID.randomUUID();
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

    private Cookie persistEpicSessionCookie(SpineUserPrincipal patient, String tokenValue, Instant expiresAt) {
        ClientRegistration reg =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(reg).isNotNull();
        OAuth2AuthenticationToken authToken =
                new OAuth2AuthenticationToken(patient, patient.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, tokenValue, expiresAt.minusSeconds(300), expiresAt);
        Map<String, OAuth2AuthorizedClient> authorizedClients = new HashMap<>();
        authorizedClients.put(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, new OAuth2AuthorizedClient(reg, patient.getName(), accessToken));

        String sessionId = saveSession(sessionRepository, authToken, authorizedClients);
        return new Cookie("JSESSIONID", Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8)));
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

    private static String loadFixture(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }
}
