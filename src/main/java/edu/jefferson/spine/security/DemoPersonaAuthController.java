package edu.jefferson.spine.security;

import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Demo persona authentication controller running side-by-side with live Epic SMART OAuth2 and
 * populating the identical {@link SpineUserPrincipal} and security audit trail.
 *
 * <p><strong>Data Provenance:</strong> Active whenever {@code spine.demo.enabled=true} (default in
 * both {@code dev} and {@code prod}). Provisions synthetic patient records in local PostgreSQL
 * table {@code patients} strictly via {@link FhirDataSource#DEMO} ({@link MockFhirPatientGateway})
 * with zero outbound Epic HTTP calls, and audits sign-ins via {@code audit_events} with
 * {@code authMethod: "demo_persona"}.
 */
@Controller
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
@RequestMapping("/demo")
public class DemoPersonaAuthController {

    private static final String DEMO_ISSUER = "urn:spine:demo";

    private final PatientIdentityService patientIdentityService;
    private final ApplicationEventPublisher eventPublisher;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    /**
     * Creates the demo persona authentication controller.
     *
     * @param patientIdentityService local patient identity linking service
     * @param eventPublisher Spring event publisher emitting {@link InteractiveAuthenticationSuccessEvent}
     */
    public DemoPersonaAuthController(
            PatientIdentityService patientIdentityService, ApplicationEventPublisher eventPublisher) {
        this.patientIdentityService = patientIdentityService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Renders the demo persona selector displaying all four roles alongside a link back to
     * {@code /login}.
     *
     * @return JTE template name {@code demoLogin}
     */
    @GetMapping("/login")
    public String showDemoLogin() {
        return "demoLogin";
    }

    /**
     * Establishes a server-side session for the selected demo persona and emits a
     * {@code LOGIN_SUCCESS} audit event tagged with {@code authMethod: "demo_persona"}.
     *
     * <p><strong>Preconditions:</strong> Registered when {@code spine.demo.enabled=true} (default).
     * Requests must carry a valid CSRF token. Patient personas always resolve through
     * {@link FhirDataSource#DEMO}.
     *
     * @param persona persona identifier ({@code patient}, {@code patient-unscheduled},
     *     {@code surgeon}, or {@code navigator})
     * @param request current HTTP request
     * @param response current HTTP response
     * @return redirect to the persona's role home, or {@code /demo/login?error=invalid_persona}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} cannot resolve
     *     {@link MockFhirPatientGateway}
     */
    @PostMapping("/session")
    public String createPersonaSession(
            @RequestParam("persona") String persona, HttpServletRequest request, HttpServletResponse response) {
        SpineUserPrincipal principal;
        String redirectTarget;

        switch (persona) {
            case "patient" -> {
                PatientEntity patient = patientIdentityService.resolveOrProvisionPatient(
                        MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID,
                        "",
                        DEMO_ISSUER,
                        "mock-patient-elena",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT,
                        FhirDataSource.DEMO);
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-elena",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : MockFhirPatientGateway.MOCK_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "patient-unscheduled" -> {
                PatientEntity patient = patientIdentityService.resolveOrProvisionPatient(
                        MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        "",
                        DEMO_ISSUER,
                        "mock-patient-jordan",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT,
                        FhirDataSource.DEMO);
                principal = SpineUserPrincipal.forMockPersona(
                        patient.getId(),
                        patient.getFhirPatientId(),
                        "mock-patient-jordan",
                        SpineUserPrincipal.ROLE_PATIENT,
                        patient.getDisplayName() != null
                                ? patient.getDisplayName()
                                : MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_NAME);
                redirectTarget = "/patient";
            }
            case "surgeon" -> {
                principal = SpineUserPrincipal.forMockPersona(
                        null,
                        null,
                        "mock-surgeon-thorne",
                        SpineUserPrincipal.ROLE_SURGEON,
                        MockFhirPatientGateway.MOCK_SURGEON_NAME);
                redirectTarget = "/surgeon";
            }
            case "navigator" -> {
                principal = SpineUserPrincipal.forMockPersona(
                        null,
                        null,
                        "mock-navigator-spine",
                        SpineUserPrincipal.ROLE_NAVIGATOR,
                        MockFhirPatientGateway.MOCK_NAVIGATOR_NAME);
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
}
