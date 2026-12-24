package edu.jefferson.spine.audit;

import edu.jefferson.spine.identity.PatientProvisionedEvent;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens for Spring Security lifecycle events and identity domain events, recording them to the
 * append-only {@code audit_events} table via {@link AuditService}.
 *
 * <p><strong>Data Provenance:</strong> Reads metadata from in-memory security/domain events and
 * writes to local PostgreSQL table {@code audit_events}. Never serializes raw OAuth tokens,
 * {@code OAuth2User} maps, or {@code OidcIdToken} values.
 */
@Component
public class SecurityAuditListener {

    private final AuditService auditService;

    public SecurityAuditListener(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * Audits interactive logins (both Epic OAuth2 callbacks and {@code dev} mock persona sign-ins).
     *
     * @param event Spring Security interactive login success event
     */
    @EventListener
    public void onLoginSuccess(InteractiveAuthenticationSuccessEvent event) {
        Authentication auth = event.getAuthentication();
        String remoteIp = extractRemoteIp(auth);
        if (auth.getPrincipal() instanceof SpineUserPrincipal principal) {
            auditService.record(
                    AuditEventType.LOGIN_SUCCESS,
                    principal.actorIssuer(),
                    principal.actorSubject(),
                    principal.actorFhirUser(),
                    principal.role(),
                    principal.patientUuid(),
                    remoteIp,
                    Map.of("authMethod", principal.isEpicAuthenticated() ? "epic_oidc" : "dev_mock"));
        } else {
            auditService.record(
                    AuditEventType.LOGIN_SUCCESS,
                    null,
                    safeName(auth),
                    null,
                    null,
                    null,
                    remoteIp,
                    Map.of("authMethod", "other"));
        }
    }

    /**
     * Audits failed authentication attempts without recording raw credentials or tokens.
     *
     * @param event Spring Security authentication failure event
     */
    @EventListener
    public void onLoginFailure(AbstractAuthenticationFailureEvent event) {
        Authentication auth = event.getAuthentication();
        auditService.record(
                AuditEventType.LOGIN_FAILURE,
                null,
                safeName(auth),
                null,
                null,
                null,
                extractRemoteIp(auth),
                Map.of("reasonCode", event.getException().getClass().getSimpleName()));
    }

    /**
     * Audits explicit user logouts.
     *
     * @param event Spring Security logout success event
     */
    @EventListener
    public void onLogoutSuccess(LogoutSuccessEvent event) {
        Authentication auth = event.getAuthentication();
        if (auth.getPrincipal() instanceof SpineUserPrincipal principal) {
            auditService.record(
                    AuditEventType.LOGOUT,
                    principal.actorIssuer(),
                    principal.actorSubject(),
                    principal.actorFhirUser(),
                    principal.role(),
                    principal.patientUuid(),
                    extractRemoteIp(auth),
                    null);
        } else {
            auditService.record(
                    AuditEventType.LOGOUT, null, safeName(auth), null, null, null, extractRemoteIp(auth), null);
        }
    }

    /**
     * Audits authorization denials (HTTP {@code 403}).
     *
     * @param event Spring Security authorization denied event
     */
    @EventListener
    public void onAccessDenied(AuthorizationDeniedEvent<?> event) {
        Authentication auth = event.getAuthentication().get();
        if (auth != null && auth.getPrincipal() instanceof SpineUserPrincipal principal) {
            auditService.record(
                    AuditEventType.ACCESS_DENIED,
                    principal.actorIssuer(),
                    principal.actorSubject(),
                    principal.actorFhirUser(),
                    principal.role(),
                    principal.patientUuid(),
                    extractRemoteIp(auth),
                    Map.of("reasonCode", "access_denied"));
        } else {
            auditService.record(
                    AuditEventType.ACCESS_DENIED,
                    null,
                    auth != null ? safeName(auth) : "anonymous",
                    null,
                    null,
                    null,
                    auth != null ? extractRemoteIp(auth) : null,
                    Map.of("reasonCode", "access_denied"));
        }
    }

    /**
     * Audits first-time local provisioning of a patient identity record.
     *
     * <p>Executes in {@link TransactionPhase#AFTER_COMMIT} so the newly inserted {@code patients}
     * row is visible to {@link AuditService}'s {@code REQUIRES_NEW} transaction, with
     * {@code fallbackExecution = true} to allow direct invocations outside a transaction.
     *
     * @param event domain event emitted when a new {@code patients} row is inserted
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPatientProvisioned(PatientProvisionedEvent event) {
        auditService.record(
                AuditEventType.PATIENT_PROVISIONED,
                event.actorIssuer(),
                event.actorSubject(),
                event.actorFhirUser(),
                event.actorRole(),
                event.patientId(),
                null,
                Map.of("provisioned", true));
    }

    private static @Nullable String extractRemoteIp(@Nullable Authentication auth) {
        if (auth != null && auth.getDetails() instanceof WebAuthenticationDetails details) {
            return details.getRemoteAddress();
        }
        return null;
    }

    private static String safeName(@Nullable Authentication auth) {
        if (auth == null) {
            return "unknown";
        }
        String name = auth.getName();
        return (name == null || name.isBlank()) ? "unknown" : name;
    }
}
