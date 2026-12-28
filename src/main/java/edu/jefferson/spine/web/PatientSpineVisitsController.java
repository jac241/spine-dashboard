package edu.jefferson.spine.web;

import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.UiProperties;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.outpatient.OutpatientCareService;
import edu.jefferson.spine.outpatient.OutpatientDashboardView;
import edu.jefferson.spine.outpatient.OutpatientDataUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * RESTful collection controller for the authenticated patient's upcoming Spine Visits resource
 * ({@code GET /patient/spine-visits}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity strictly from the server-side
 * {@link SpineUserPrincipal} (never from client-supplied query or path parameters). Derives
 * {@link FhirDataSource} strictly from {@link SpineUserPrincipal#isEpicAuthenticated()} and reads
 * live Epic FHIR R4 (or seeded demo fixtures when {@code spine.demo.enabled=true}) via
 * {@link OutpatientCareService}. Returns the HTMX fragment (with an out-of-band
 * {@code #patient-status-banner} swap) when {@code HX-Request: true} is present, or a full
 * progressively enhanced page inside {@code layout/patient.jte} for direct browser and
 * {@code <noscript>} navigation.
 */
@Controller
@RequestMapping("/patient/spine-visits")
public class PatientSpineVisitsController {

    private final OutpatientCareService outpatientCareService;
    private final UiProperties uiProperties;
    private final ObjectProvider<OAuth2AuthorizedClientRepository> authorizedClientRepositoryProvider;
    private final Clock clock;

    /**
     * Creates the patient Spine Visits controller.
     *
     * @param outpatientCareService outpatient orchestration service
     * @param uiProperties UI feature flags (e.g., demo care-phase switcher visibility)
     * @param authorizedClientRepositoryProvider optional server-side OAuth2 token repository
     * @param clock injectable UTC clock for validating access-token expiration
     */
    public PatientSpineVisitsController(
            OutpatientCareService outpatientCareService,
            UiProperties uiProperties,
            ObjectProvider<OAuth2AuthorizedClientRepository> authorizedClientRepositoryProvider,
            Clock clock) {
        this.outpatientCareService = outpatientCareService;
        this.uiProperties = uiProperties;
        this.authorizedClientRepositoryProvider = authorizedClientRepositoryProvider;
        this.clock = clock;
    }

    /**
     * Loads and renders the authenticated patient's Spine Visits collection and derived scheduling
     * status banner.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * For Epic-authenticated sessions, a valid, unexpired server-side {@link OAuth2AuthorizedClient}
     * access token must exist in {@link OAuth2AuthorizedClientRepository}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/spineVisits/fragment} for HTMX requests, or
     *     {@code patient/spineVisits/index} for full-page requests
     * @throws FhirUnauthorizedException when an Epic session has a missing or expired access token,
     *     or when any upstream Epic FHIR call returns HTTP {@code 401}
     */
    @GetMapping
    public String index(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            HttpServletRequest request,
            Model model) {
        model.addAttribute("displayName", principal.displayName());
        model.addAttribute("demoPhaseSwitcherEnabled", uiProperties.demoPhaseSwitcherEnabled());

        String fhirPatientId = principal.fhirPatientId();
        if (fhirPatientId == null || fhirPatientId.isBlank()) {
            throw new FhirUnauthorizedException("Authenticated patient session lacks patient identifier");
        }

        FhirDataSource dataSource = principal.isEpicAuthenticated() ? FhirDataSource.EPIC : FhirDataSource.DEMO;
        String bearerToken = resolveBearerToken(dataSource, authentication, request);
        try {
            OutpatientDashboardView dashboard = outpatientCareService.loadOutpatientDashboard(
                    fhirPatientId, principal.displayName(), bearerToken, dataSource);
            model.addAttribute("dashboard", dashboard);
            model.addAttribute("loadError", false);
        } catch (OutpatientDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }

        return htmxRequest ? "patient/spineVisits/fragment" : "patient/spineVisits/index";
    }

    private String resolveBearerToken(
            FhirDataSource dataSource, Authentication authentication, HttpServletRequest request) {
        if (dataSource == FhirDataSource.DEMO) {
            return "";
        }

        OAuth2AuthorizedClientRepository clientRepository = authorizedClientRepositoryProvider.getIfAvailable();
        if (clientRepository == null) {
            throw new FhirUnauthorizedException("Server-side OAuth2 token store unavailable");
        }

        String registrationId = authentication instanceof OAuth2AuthenticationToken oauthToken
                ? oauthToken.getAuthorizedClientRegistrationId()
                : EpicOAuth2Config.EPIC_REGISTRATION_ID;

        OAuth2AuthorizedClient authorizedClient =
                clientRepository.loadAuthorizedClient(registrationId, authentication, request);
        if (authorizedClient == null) {
            throw new FhirUnauthorizedException("Server-side Epic OAuth2 client not found");
        }

        OAuth2AccessToken accessToken = authorizedClient.getAccessToken();
        if (accessToken == null || accessToken.getTokenValue().isBlank()) {
            throw new FhirUnauthorizedException("Server-side Epic OAuth2 access token missing");
        }

        @Nullable Instant expiresAt = accessToken.getExpiresAt();
        if (expiresAt != null && !expiresAt.isAfter(clock.instant())) {
            throw new FhirUnauthorizedException("Server-side Epic OAuth2 access token expired");
        }

        return accessToken.getTokenValue();
    }
}
