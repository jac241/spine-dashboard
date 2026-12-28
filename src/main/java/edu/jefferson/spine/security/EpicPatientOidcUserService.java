package edu.jefferson.spine.security;

import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientIdentityService;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * Custom OIDC user service for Epic SMART Standalone Patient Launch that enforces the presence of
 * the top-level {@code "patient"} token claim, preserves MyChart proxy caller separation, and
 * just-in-time links/provisions the local {@code patients} record.
 *
 * <p><strong>Data Provenance:</strong> Reads {@code "patient"} and OIDC claims from Epic's
 * verified token response, invokes {@link PatientIdentityService} (which reads local PostgreSQL
 * {@code patients} and live Epic FHIR R4 {@code GET /Patient/{id}} on cache miss), and returns a
 * server-side {@link SpineUserPrincipal}.
 */
@Service
public class EpicPatientOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OAuth2UserService<OidcUserRequest, OidcUser> delegate;
    private final PatientIdentityService patientIdentityService;

    /**
     * Production constructor delegating ID token/user info loading to Spring Security's default
     * {@link OidcUserService}.
     *
     * @param patientIdentityService local patient identity linking service
     */
    @Autowired
    public EpicPatientOidcUserService(PatientIdentityService patientIdentityService) {
        this(new OidcUserService(), patientIdentityService);
    }

    /**
     * Package-accessible constructor allowing unit tests to supply a stubbed OIDC delegate.
     *
     * @param delegate underlying OIDC user service
     * @param patientIdentityService local patient identity linking service
     */
    public EpicPatientOidcUserService(
            OAuth2UserService<OidcUserRequest, OidcUser> delegate, PatientIdentityService patientIdentityService) {
        this.delegate = delegate;
        this.patientIdentityService = patientIdentityService;
    }

    /**
     * Loads the authenticated user from Epic's OIDC callback and links the local patient row.
     *
     * <p><strong>Preconditions:</strong> {@code userRequest.getAdditionalParameters()} must contain
     * a non-blank top-level {@code "patient"} string claim from Epic's token response.
     *
     * @param userRequest OIDC token exchange request
     * @return {@link SpineUserPrincipal} keyed on {@code "patient"} with proxy-safe actor fields
     * @throws OAuth2AuthenticationException with safe error code {@code missing_patient_context}
     *     when the {@code "patient"} claim is missing, or {@code fhir_unavailable} on FHIR errors
     */
    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        Object rawPatient = userRequest.getAdditionalParameters().get("patient");
        if (!(rawPatient instanceof String fhirPatientId) || fhirPatientId.isBlank()) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("missing_patient_context"), "Missing top-level patient claim");
        }

        OidcUser oidcUser = delegate.loadUser(userRequest);
        if (oidcUser == null) {
            throw new OAuth2AuthenticationException(new OAuth2Error("auth_failed"), "OIDC user service returned null");
        }
        OidcIdToken idToken = oidcUser.getIdToken();
        String actorIssuer = idToken.getIssuer() != null
                ? idToken.getIssuer().toString()
                : userRequest.getClientRegistration().getProviderDetails().getIssuerUri();
        String actorSubject =
                idToken.getSubject() != null && !idToken.getSubject().isBlank() ? idToken.getSubject() : fhirPatientId;
        String actorFhirUser = idToken.getClaimAsString("fhirUser");
        String bearerToken = userRequest.getAccessToken().getTokenValue();

        PatientEntity patient;
        try {
            patient = patientIdentityService.resolveOrProvisionPatient(
                    fhirPatientId,
                    bearerToken,
                    actorIssuer,
                    actorSubject,
                    actorFhirUser,
                    SpineUserPrincipal.ROLE_PATIENT,
                    FhirDataSource.EPIC);
        } catch (FhirUnauthorizedException ex) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("session_expired"), "FHIR authorization rejected", ex);
        } catch (RuntimeException ex) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("fhir_unavailable"), "FHIR patient lookup failed", ex);
        }

        String displayName = patient.getDisplayName() != null ? patient.getDisplayName() : "Patient";
        return SpineUserPrincipal.forEpicPatient(
                patient.getId(),
                fhirPatientId,
                actorIssuer != null ? actorIssuer : "urn:epic:unknown-issuer",
                actorSubject,
                actorFhirUser,
                displayName,
                idToken,
                oidcUser.getUserInfo(),
                oidcUser.getAttributes());
    }
}
