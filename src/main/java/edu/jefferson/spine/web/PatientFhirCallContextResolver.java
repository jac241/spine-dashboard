package edu.jefferson.spine.web;

import edu.jefferson.spine.config.DemoProperties;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.stereotype.Component;

/**
 * Shared server-side resolver constructing the patient FHIR patient identifier and
 * {@link FhirCallContext} from the authenticated {@link SpineUserPrincipal} and session-backed
 * {@link OAuth2AuthorizedClientRepository}.
 *
 * <p><strong>Data Provenance:</strong> Reads strictly from server-side Spring Security principal
 * state and Spring Session JDBC-backed {@link OAuth2AuthorizedClientRepository}. Never reads
 * client-supplied query or path parameters and never persists or logs OAuth2 bearer tokens.
 */
@Component
public class PatientFhirCallContextResolver {

    private final ObjectProvider<OAuth2AuthorizedClientRepository> authorizedClientRepositoryProvider;
    private final DemoProperties demoProperties;
    private final Clock clock;

    /**
     * Creates the resolver.
     *
     * @param authorizedClientRepositoryProvider optional server-side OAuth2 token repository
     * @param demoProperties demo-mode configuration gating whether demo principals remain valid
     * @param clock injectable UTC clock for validating access-token expiration
     */
    public PatientFhirCallContextResolver(
            ObjectProvider<OAuth2AuthorizedClientRepository> authorizedClientRepositoryProvider,
            DemoProperties demoProperties,
            Clock clock) {
        this.authorizedClientRepositoryProvider = authorizedClientRepositoryProvider;
        this.demoProperties = demoProperties;
        this.clock = clock;
    }

    /**
     * Validates the authenticated patient session and builds its immutable per-call FHIR routing
     * context.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * backed by the server session. For Epic-authenticated sessions, an unexpired
     * {@link OAuth2AccessToken} must be present in {@link OAuth2AuthorizedClientRepository}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param request current HTTP request used to load the session-backed OAuth2 client
     * @return validated {@link ResolvedPatientContext}
     * @throws FhirUnauthorizedException if the principal lacks a local patient UUID or FHIR patient
     *     ID, if a surviving demo session is used when {@code spine.demo.enabled=false}, if the
     *     Epic token store or client is unavailable, or if the Epic access token is missing or
     *     expired
     */
    public ResolvedPatientContext resolve(
            SpineUserPrincipal principal, Authentication authentication, HttpServletRequest request) {
        UUID patientUuid = principal.patientUuid();
        if (patientUuid == null) {
            throw new FhirUnauthorizedException("Authenticated patient session lacks local patient UUID");
        }
        String fhirPatientId = principal.fhirPatientId();
        if (fhirPatientId == null || fhirPatientId.isBlank()) {
            throw new FhirUnauthorizedException("Authenticated patient session lacks patient identifier");
        }

        FhirCallContext callContext;
        if (principal.isEpicAuthenticated()) {
            callContext = FhirCallContext.epic(resolveEpicBearerToken(authentication, request));
        } else {
            if (!demoProperties.enabled()) {
                throw new FhirUnauthorizedException("Demo mode is disabled");
            }
            callContext = FhirCallContext.demo();
        }
        return new ResolvedPatientContext(patientUuid, fhirPatientId, callContext);
    }

    private String resolveEpicBearerToken(Authentication authentication, HttpServletRequest request) {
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

    /**
     * Immutable tuple holding the server-resolved local {@code patients.id} UUID, FHIR
     * {@code Patient.id}, and per-call FHIR routing context.
     *
     * <p><strong>Data Provenance:</strong> Derived solely from server-side session state (never
     * from client input).
     *
     * @param patientUuid non-null server-resolved local {@code patients.id} UUID
     * @param fhirPatientId non-blank server-resolved FHIR {@code Patient.id}
     * @param callContext immutable Epic or Demo {@link FhirCallContext}
     */
    public record ResolvedPatientContext(UUID patientUuid, String fhirPatientId, FhirCallContext callContext) {}
}
