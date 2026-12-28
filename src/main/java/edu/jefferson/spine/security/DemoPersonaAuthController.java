package edu.jefferson.spine.security;

import edu.jefferson.spine.fhir.DemoFhirSeeder;
import edu.jefferson.spine.fhir.DemoPersonaFixtures;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Demo persona authentication controller running side-by-side with live Epic SMART OAuth2 and
 * populating the identical {@link SpineUserPrincipal} and security audit trail.
 *
 * <p><strong>Data Provenance:</strong> Active whenever {@code spine.demo.enabled=true} (default in
 * both {@code dev} and {@code prod}). Lazily seeds the loopback HAPI FHIR R4 demo server via
 * {@link DemoFhirSeeder}, provisions synthetic patient records in local PostgreSQL table
 * {@code patients} strictly through {@link FhirCallContext#demo()} (never sending an
 * {@code Authorization} header), and audits sign-ins via {@code audit_events} with
 * {@code authMethod: "demo_persona"}.
 */
@Controller
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
@RequestMapping("/demo")
public class DemoPersonaAuthController {

    private static final Logger log = LoggerFactory.getLogger(DemoPersonaAuthController.class);
    private static final String DEMO_ISSUER = "urn:spine:demo";
    private static final Set<String> SAFE_ERROR_CODES = Set.of("demo_fhir_unavailable", "invalid_persona");

    private final PatientIdentityService patientIdentityService;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectProvider<DemoFhirSeeder> demoFhirSeederProvider;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    /**
     * Creates the demo persona authentication controller.
     *
     * @param patientIdentityService local patient identity linking service
     * @param eventPublisher Spring event publisher emitting
     *     {@link InteractiveAuthenticationSuccessEvent}
     * @param demoFhirSeederProvider optional lazy demo FHIR seeder (absent when
     *     {@code spine.demo.enabled=false})
     */
    public DemoPersonaAuthController(
            PatientIdentityService patientIdentityService,
            ApplicationEventPublisher eventPublisher,
            ObjectProvider<DemoFhirSeeder> demoFhirSeederProvider) {
        this.patientIdentityService = patientIdentityService;
        this.eventPublisher = eventPublisher;
        this.demoFhirSeederProvider = demoFhirSeederProvider;
    }

    /**
     * Renders the demo persona selector displaying all six roles, a calm waiting notice when the
     * loopback HAPI FHIR R4 server is still starting, and optional safe error alerts.
     *
     * @param error optional safe error code from {@code /demo/login?error=<code>}
     * @param model view model populated with {@code demoFhirReady} and {@code errorKey}
     * @return JTE template name {@code demoLogin}
     */
    @GetMapping("/login")
    public String showDemoLogin(@RequestParam(name = "error", required = false) @Nullable String error, Model model) {
        DemoFhirSeeder seeder = demoFhirSeederProvider.getIfAvailable();
        boolean demoFhirReady = seeder == null || seeder.ensureSeeded();
        String safeErrorKey = null;
        if (error != null) {
            safeErrorKey =
                    SAFE_ERROR_CODES.contains(error) ? "demo.login.error." + error : "demo.login.error.invalid_persona";
        }
        model.addAttribute("demoFhirReady", demoFhirReady);
        model.addAttribute("errorKey", safeErrorKey);
        return "demoLogin";
    }

    /**
     * Establishes a server-side session for the selected demo persona and emits a
     * {@code LOGIN_SUCCESS} audit event tagged with {@code authMethod: "demo_persona"}.
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     * Requests must carry a valid CSRF token. Patient personas always resolve through
     * {@link FhirCallContext#demo()} ({@link FhirDataSource#DEMO}).
     *
     * @param persona persona identifier ({@code patient}, {@code patient-unscheduled},
     *     {@code patient-surgery}, {@code patient-no-pt}, {@code surgeon}, or {@code navigator})
     * @param request current HTTP request
     * @param response current HTTP response
     * @return redirect to the persona's role home,
     *     {@code /demo/login?error=demo_fhir_unavailable}, or
     *     {@code /demo/login?error=invalid_persona}
     */
    @PostMapping("/session")
    public String createPersonaSession(
            @RequestParam("persona") String persona, HttpServletRequest request, HttpServletResponse response) {
        SpineUserPrincipal principal;
        String redirectTarget;

        switch (persona) {
            case "patient" -> {
                PatientEntity patient =
                        provisionDemoPatient(DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID, "mock-patient-elena");
                if (patient == null) {
                    return "redirect:/demo/login?error=demo_fhir_unavailable";
                }
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-elena",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : DemoPersonaFixtures.MOCK_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "patient-unscheduled" -> {
                PatientEntity patient = provisionDemoPatient(
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID, "mock-patient-jordan");
                if (patient == null) {
                    return "redirect:/demo/login?error=demo_fhir_unavailable";
                }
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-jordan",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "patient-surgery" -> {
                PatientEntity patient =
                        provisionDemoPatient(DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID, "mock-patient-robert");
                if (patient == null) {
                    return "redirect:/demo/login?error=demo_fhir_unavailable";
                }
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-robert",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : DemoPersonaFixtures.MOCK_SURGERY_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "patient-no-pt" -> {
                PatientEntity patient =
                        provisionDemoPatient(DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID, "mock-patient-maya");
                if (patient == null) {
                    return "redirect:/demo/login?error=demo_fhir_unavailable";
                }
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-maya",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : DemoPersonaFixtures.MOCK_NO_PT_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "surgeon" -> {
                principal = SpineUserPrincipal.forMockPersona(
                        null,
                        null,
                        "mock-surgeon-thorne",
                        SpineUserPrincipal.ROLE_SURGEON,
                        DemoPersonaFixtures.MOCK_SURGEON_NAME);
                redirectTarget = "/surgeon";
            }
            case "navigator" -> {
                principal = SpineUserPrincipal.forMockPersona(
                        null,
                        null,
                        "mock-navigator-spine",
                        SpineUserPrincipal.ROLE_NAVIGATOR,
                        DemoPersonaFixtures.MOCK_NAVIGATOR_NAME);
                redirectTarget = "/navigator";
            }
            default -> {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return "redirect:/demo/login?error=invalid_persona";
            }
        }

        UsernamePasswordAuthenticationToken auth =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        eventPublisher.publishEvent(new InteractiveAuthenticationSuccessEvent((Authentication) auth, getClass()));
        return "redirect:" + redirectTarget;
    }

    private @Nullable PatientEntity provisionDemoPatient(String fhirPatientId, String actorSubject) {
        DemoFhirSeeder seeder = demoFhirSeederProvider.getIfAvailable();
        if (seeder != null && !seeder.ensureSeeded()) {
            return null;
        }
        try {
            return patientIdentityService.resolveOrProvisionPatient(
                    fhirPatientId,
                    FhirCallContext.demo(),
                    DEMO_ISSUER,
                    actorSubject,
                    null,
                    SpineUserPrincipal.ROLE_PATIENT);
        } catch (RuntimeException ex) {
            log.warn("Demo patient provisioning failed: error={}", ex.getClass().getSimpleName());
            if (seeder != null) {
                seeder.markUnseeded();
            }
            return null;
        }
    }
}
