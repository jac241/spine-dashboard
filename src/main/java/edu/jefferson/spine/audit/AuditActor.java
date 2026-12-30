package edu.jefferson.spine.audit;

import edu.jefferson.spine.identity.SpineUserPrincipal;
import org.jspecify.annotations.Nullable;

/**
 * Immutable actor metadata passed from authenticated web controllers to domain services for
 * append-only {@code audit_events} recording without coupling domain packages to servlet types.
 *
 * <p><strong>Data Provenance:</strong> Populated strictly from server-side
 * {@link SpineUserPrincipal} and request remote IP; {@code subject} and {@code fhirUser} are kept
 * separate from {@code patient_id} in {@code audit_events} to preserve MyChart proxy traceability.
 *
 * @param issuer authentication issuer URI, or {@code null}
 * @param subject non-null caller identifier recorded as {@code actor_subject}
 * @param fhirUser optional OIDC {@code fhirUser} claim
 * @param role granted role name, or {@code null}
 * @param remoteIp optional client IP address
 */
public record AuditActor(
        @Nullable String issuer,
        String subject,
        @Nullable String fhirUser,
        @Nullable String role,
        @Nullable String remoteIp) {

    /**
     * Builds an {@link AuditActor} from the server-side authenticated {@link SpineUserPrincipal}
     * and the HTTP request remote address.
     *
     * <p><strong>Preconditions:</strong> {@code principal} must come from server-side Spring
     * Security session state.
     *
     * @param principal authenticated session principal
     * @param remoteIp optional client IP address from the HTTP request
     * @return immutable {@link AuditActor}
     */
    public static AuditActor fromPrincipal(SpineUserPrincipal principal, @Nullable String remoteIp) {
        return new AuditActor(
                principal.actorIssuer(),
                principal.actorSubject(),
                principal.actorFhirUser(),
                principal.role(),
                remoteIp);
    }
}
