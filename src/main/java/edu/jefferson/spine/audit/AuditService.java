package edu.jefferson.spine.audit;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists append-only security and identity audit records in an isolated {@code REQUIRES_NEW}
 * transaction so events commit even when the outer request or transaction fails.
 *
 * <p><strong>Data Provenance:</strong> Writes exclusively to local PostgreSQL table
 * {@code audit_events}. Callers may pass arbitrary metadata maps, which are filtered to an
 * explicit non-PHI/non-secret allowlist before storage.
 */
@Service
public class AuditService {

    private static final Set<String> ALLOWED_DETAIL_KEYS = Set.of(
            "registrationId",
            "authMethod",
            "reasonCode",
            "requestMethod",
            "requestPath",
            "provisioned",
            "persona",
            "sessionId",
            "fhirAppointmentId",
            "reliefOutcome",
            "sessionSource",
            "visitId",
            "visitTiming",
            "visitSource",
            "procedureId",
            "procedureSource",
            "reliefLevel");

    private final AuditEventRepository auditEventRepository;

    public AuditService(AuditEventRepository auditEventRepository) {
        this.auditEventRepository = auditEventRepository;
    }

    /**
     * Records an immutable audit event in its own {@code REQUIRES_NEW} transaction.
     *
     * <p><strong>Preconditions:</strong> Keys outside the non-PHI allowlist ({@code registrationId},
     * {@code authMethod}, {@code reasonCode}, {@code requestMethod}, {@code requestPath},
     * {@code provisioned}, {@code persona}, {@code sessionId}, {@code fhirAppointmentId},
     * {@code reliefOutcome}, {@code sessionSource}, {@code visitId}, {@code visitTiming},
     * {@code visitSource}, {@code procedureId}, {@code procedureSource}, {@code reliefLevel}) are
     * dropped automatically to prevent accidental token or PHI leakage.
     *
     * @param eventType event category
     * @param actorIssuer authentication issuer URI, or {@code null}
     * @param actorSubject non-null caller identifier (kept separate from {@code patientId})
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role name, or {@code null} if unauthenticated
     * @param patientId optional local {@code patients.id} surrogate UUID
     * @param remoteIp optional client IP address
     * @param details optional metadata map filtered through the allowlist
     * @return persisted {@link AuditEventEntity}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditEventEntity record(
            AuditEventType eventType,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            @Nullable String actorRole,
            @Nullable UUID patientId,
            @Nullable String remoteIp,
            @Nullable Map<String, Object> details) {
        return saveFilteredEvent(
                eventType, actorIssuer, actorSubject, actorFhirUser, actorRole, patientId, remoteIp, details);
    }

    /**
     * Records an immutable audit event participating in the caller's active transaction
     * ({@code Propagation.REQUIRED}) so domain row mutations and their non-PHI audit records commit
     * or roll back atomically on a single database connection.
     *
     * <p><strong>Preconditions:</strong> Keys outside the non-PHI allowlist are dropped
     * automatically. Use {@link #record} ({@code REQUIRES_NEW}) instead for security/failure events
     * that must survive an outer transaction rollback.
     *
     * @param eventType event category
     * @param actorIssuer authentication issuer URI, or {@code null}
     * @param actorSubject non-null caller identifier (kept separate from {@code patientId})
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role name, or {@code null} if unauthenticated
     * @param patientId optional local {@code patients.id} surrogate UUID
     * @param remoteIp optional client IP address
     * @param details optional metadata map filtered through the allowlist
     * @return persisted {@link AuditEventEntity}
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public AuditEventEntity recordInCurrentTransaction(
            AuditEventType eventType,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            @Nullable String actorRole,
            @Nullable UUID patientId,
            @Nullable String remoteIp,
            @Nullable Map<String, Object> details) {
        return saveFilteredEvent(
                eventType, actorIssuer, actorSubject, actorFhirUser, actorRole, patientId, remoteIp, details);
    }

    /**
     * Convenience overload of {@link #recordInCurrentTransaction(AuditEventType, String, String,
     * String, String, UUID, String, Map)} accepting a structured {@link AuditActor} so callers
     * cannot accidentally omit or transpose proxy actor attributes.
     *
     * <p><strong>Preconditions:</strong> {@code actor} must come from server-side authenticated
     * session state ({@link AuditActor#fromPrincipal}); keys outside the non-PHI allowlist are
     * dropped automatically.
     *
     * @param eventType event category
     * @param actor server-side caller identity (kept separate from {@code patientId})
     * @param patientId optional local {@code patients.id} surrogate UUID
     * @param details optional metadata map filtered through the allowlist
     * @return persisted {@link AuditEventEntity}
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public AuditEventEntity recordInCurrentTransaction(
            AuditEventType eventType,
            AuditActor actor,
            @Nullable UUID patientId,
            @Nullable Map<String, Object> details) {
        return saveFilteredEvent(
                eventType,
                actor.issuer(),
                actor.subject(),
                actor.fhirUser(),
                actor.role(),
                patientId,
                actor.remoteIp(),
                details);
    }

    private AuditEventEntity saveFilteredEvent(
            AuditEventType eventType,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            @Nullable String actorRole,
            @Nullable UUID patientId,
            @Nullable String remoteIp,
            @Nullable Map<String, Object> details) {
        Map<String, Object> filtered = filterDetails(details);
        AuditEventEntity entity = new AuditEventEntity(
                Instant.now(),
                eventType,
                actorIssuer,
                actorSubject,
                actorFhirUser,
                actorRole,
                patientId,
                remoteIp,
                filtered);
        return auditEventRepository.save(entity);
    }

    private static @Nullable Map<String, Object> filterDetails(@Nullable Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            if (ALLOWED_DETAIL_KEYS.contains(entry.getKey()) && entry.getValue() != null) {
                safe.put(entry.getKey(), entry.getValue());
            }
        }
        return safe.isEmpty() ? null : safe;
    }
}
