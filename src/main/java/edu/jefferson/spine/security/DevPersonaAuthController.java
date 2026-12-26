package edu.jefferson.spine.security;

import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;

/**
 * Dev-only persona authentication controller populating the identical {@link SpineUserPrincipal}
 * and security audit trail as production Epic login.
 *
 * <p><strong>Data Provenance:</strong> Active strictly under {@code @Profile("dev")}. Under
 * {@code dev,mock}, enables scheduled Patient ({@code Elena Vance}), unscheduled referral Patient
 * ({@code Jordan Ellis}), Surgeon, and Navigator personas. Under {@code dev,epic}, enables only
 * Surgeon and Navigator personas so patient logins exercise real Epic OAuth2.
 */
@Controller
@Profile("dev")
@RequestMapping("/dev")
public class DevPersonaAuthController {

    private final Environment environment;
    private final PatientIdentityService patientIdentityService;
    private final ApplicationEventPublisher eventPublisher;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public DevPersonaAuthController(
            Environment environment,
            PatientIdentityService patientIdentityService,
            ApplicationEventPublisher eventPublisher) {
        this.environment = environment;
        this.patientIdentityService = patientIdentityService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Renders the local developer persona selector.
     *
     * @param model view model receiving whether the mock patient persona is permitted
     * @return JTE template name {@code devLogin}
     */
    @GetMapping("/login")
    public String showDevLogin(Model model) {
        boolean mockPatientEnabled = environment.acceptsProfiles(Profiles.of("mock"));
        model.addAttribute("mockPatientEnabled", mockPatientEnabled);
        return "devLogin";
    }

    /**
     * Establishes a server-side session for the selected mock persona and emits an audit event.
     *
     * <p><strong>Preconditions:</strong> Only active under {@code dev}; the {@code patient} and
     * {@code patient-unscheduled} personas are accepted only when {@code mock} is also active.
     *
     * @param persona persona identifier ({@code patient}, {@code patient-unscheduled},
     *     {@code surgeon}, or {@code navigator})
     * @param request current HTTP request
     * @param response current HTTP response
     * @return redirect to the persona's role home, or {@code /dev/login?error=invalid_persona}
     * @throws ResponseStatusException with HTTP {@code 403 Forbidden} when a mock patient persona
     *     is requested outside the {@code mock} profile
     */
    @PostMapping("/session")
    public String createPersonaSession(
            @RequestParam("persona") String persona, HttpServletRequest request, HttpServletResponse response) {
        boolean mockPatientEnabled = environment.acceptsProfiles(Profiles.of("mock"));
        SpineUserPrincipal principal;
        String redirectTarget;

        switch (persona) {
            case "patient" -> {
                if (!mockPatientEnabled) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN, "Mock patient personas are unavailable outside mock profile");
                }
                PatientEntity patient = patientIdentityService.resolveOrProvisionPatient(
                        MockFhirPatientGateway.MOCK_PATIENT_FHIR_ID,
                        "dev-mock-token",
                        "urn:spine:dev-mock",
                        "mock-patient-elena",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT);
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
                if (!mockPatientEnabled) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN, "Mock patient personas are unavailable outside mock profile");
                }
                PatientEntity patient = patientIdentityService.resolveOrProvisionPatient(
                        MockFhirPatientGateway.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        "dev-mock-token",
                        "urn:spine:dev-mock",
                        "mock-patient-jordan",
                        null,
                        SpineUserPrincipal.ROLE_PATIENT);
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
                return "redirect:/dev/login?error=invalid_persona";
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
