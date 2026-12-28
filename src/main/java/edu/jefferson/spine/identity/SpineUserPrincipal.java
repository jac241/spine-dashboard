package edu.jefferson.spine.identity;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Server-side authenticated principal shared identically across Epic SMART OAuth2 patient logins
 * and demo persona logins (when {@code spine.demo.enabled=true}).
 *
 * <p><strong>Data Provenance:</strong> Stored strictly inside the server-side {@code HttpSession}
 * persisted in PostgreSQL ({@code spring_session} / {@code spring_session_attributes}) via Spring
 * Session JDBC; never serialized to browser cookies or HTML. For Epic logins, {@code patientUuid}
 * maps to local PostgreSQL {@code patients.id} resolved from the OAuth2 token response's top-level
 * {@code "patient"} claim (not {@code id_token.sub}) to preserve MyChart proxy isolation.
 * {@code actorIssuer}, {@code actorSubject}, and {@code actorFhirUser} identify the caller from
 * the OIDC {@code id_token} (or synthetic values for demo persona logins).
 */
public final class SpineUserPrincipal implements OidcUser, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final String ROLE_PATIENT = "ROLE_PATIENT";
    public static final String ROLE_SURGEON = "ROLE_SURGEON";
    public static final String ROLE_NAVIGATOR = "ROLE_NAVIGATOR";

    private final @Nullable UUID patientUuid;
    private final @Nullable String fhirPatientId;
    private final String actorIssuer;
    private final String actorSubject;
    private final @Nullable String actorFhirUser;
    private final String role;
    private final String displayName;
    private final boolean epicAuthenticated;
    private final OidcIdToken idToken;
    private final @Nullable OidcUserInfo userInfo;
    private final Map<String, Object> attributes;
    private final List<GrantedAuthority> authorities;

    /**
     * Constructs a principal for an Epic SMART OAuth2 patient session.
     *
     * <p><strong>Preconditions:</strong> {@code patientUuid}, {@code fhirPatientId},
     * {@code actorIssuer}, {@code actorSubject}, and {@code idToken} must come from a verified
     * OAuth2 token exchange with a present top-level {@code "patient"} claim.
     *
     * @param patientUuid local surrogate UUID in {@code patients.id}
     * @param fhirPatientId Epic FHIR {@code Patient.id} from the top-level {@code "patient"} claim
     * @param actorIssuer OIDC {@code id_token} {@code iss} claim
     * @param actorSubject OIDC {@code id_token} {@code sub} claim (caller, which may be a proxy)
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param displayName patient display name refreshed from FHIR
     * @param idToken verified OIDC ID token retained server-side
     * @param userInfo optional OIDC user info
     * @param attributes additional OIDC claims (never exposed to browser)
     * @return authenticated {@link SpineUserPrincipal} with {@value #ROLE_PATIENT}
     */
    public static SpineUserPrincipal forEpicPatient(
            UUID patientUuid,
            String fhirPatientId,
            String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            String displayName,
            OidcIdToken idToken,
            @Nullable OidcUserInfo userInfo,
            Map<String, Object> attributes) {
        return new SpineUserPrincipal(
                patientUuid,
                fhirPatientId,
                actorIssuer,
                actorSubject,
                actorFhirUser,
                ROLE_PATIENT,
                displayName,
                true,
                idToken,
                userInfo,
                Map.copyOf(attributes));
    }

    /**
     * Constructs a principal for a demo persona session when {@code spine.demo.enabled=true}.
     *
     * <p><strong>Preconditions:</strong> May only be invoked from demo authentication handlers
     * gated on {@code spine.demo.enabled=true}; {@code role} must be one of {@value #ROLE_PATIENT},
     * {@value #ROLE_SURGEON}, or {@value #ROLE_NAVIGATOR}.
     *
     * @param patientUuid local {@code patients.id} UUID for patient personas, or {@code null} for clinicians
     * @param fhirPatientId synthetic FHIR patient ID for patient personas, or {@code null} for clinicians
     * @param actorSubject synthetic actor identifier recorded in {@code audit_events}
     * @param role granted Spring Security role name
     * @param displayName persona display name for UI headers
     * @return authenticated {@link SpineUserPrincipal}
     */
    public static SpineUserPrincipal forMockPersona(
            @Nullable UUID patientUuid,
            @Nullable String fhirPatientId,
            String actorSubject,
            String role,
            String displayName) {
        OidcIdToken syntheticToken = OidcIdToken.withTokenValue("demo-no-token")
                .subject(actorSubject)
                .claim("iss", "urn:spine:demo")
                .claim("role", role)
                .build();
        return new SpineUserPrincipal(
                patientUuid,
                fhirPatientId,
                "urn:spine:demo",
                actorSubject,
                null,
                role,
                displayName,
                false,
                syntheticToken,
                null,
                Map.of("sub", actorSubject, "role", role));
    }

    private SpineUserPrincipal(
            @Nullable UUID patientUuid,
            @Nullable String fhirPatientId,
            String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            String role,
            String displayName,
            boolean epicAuthenticated,
            OidcIdToken idToken,
            @Nullable OidcUserInfo userInfo,
            Map<String, Object> attributes) {
        this.patientUuid = patientUuid;
        this.fhirPatientId = fhirPatientId;
        this.actorIssuer = actorIssuer;
        this.actorSubject = actorSubject;
        this.actorFhirUser = actorFhirUser;
        this.role = role;
        this.displayName = displayName;
        this.epicAuthenticated = epicAuthenticated;
        this.idToken = idToken;
        this.userInfo = userInfo;
        this.attributes = attributes;
        this.authorities = List.of(new SimpleGrantedAuthority(role));
    }

    public @Nullable UUID patientUuid() {
        return patientUuid;
    }

    public @Nullable String fhirPatientId() {
        return fhirPatientId;
    }

    public String actorIssuer() {
        return actorIssuer;
    }

    public String actorSubject() {
        return actorSubject;
    }

    public @Nullable String actorFhirUser() {
        return actorFhirUser;
    }

    public String role() {
        return role;
    }

    public String displayName() {
        return displayName;
    }

    /**
     * Returns whether this session was established via real Epic OIDC rather than a demo persona.
     *
     * @return {@code true} for Epic OIDC sessions, {@code false} for demo persona sessions
     */
    public boolean isEpicAuthenticated() {
        return epicAuthenticated;
    }

    @Override
    public String getName() {
        return actorSubject;
    }

    @Override
    public Map<String, Object> getClaims() {
        return idToken.getClaims();
    }

    @Override
    public @Nullable OidcUserInfo getUserInfo() {
        return userInfo;
    }

    @Override
    public OidcIdToken getIdToken() {
        return idToken;
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }
}
