package edu.jefferson.spine.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * Append-only security and identity audit record.
 *
 * <p><strong>Data Provenance:</strong> Stored exclusively locally in PostgreSQL table
 * {@code audit_events}. {@code actorSubject} and {@code actorFhirUser} identify the caller
 * separately from {@code patientId} (chart owner) to preserve MyChart proxy traceability.
 * {@code details} must contain only allowlisted non-PHI identifiers and event codes — never OAuth
 * tokens, client secrets, or clinical payloads.
 */
@Entity
@Table(name = "audit_events")
public class AuditEventEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 64)
    private AuditEventType eventType;

    @Column(name = "actor_issuer", updatable = false, length = 255)
    private @Nullable String actorIssuer;

    @Column(name = "actor_subject", nullable = false, updatable = false, length = 255)
    private String actorSubject;

    @Column(name = "actor_fhir_user", updatable = false, length = 255)
    private @Nullable String actorFhirUser;

    @Column(name = "actor_role", updatable = false, length = 32)
    private @Nullable String actorRole;

    @Column(name = "patient_id", updatable = false)
    private @Nullable UUID patientId;

    @Column(name = "remote_ip", updatable = false, length = 64)
    private @Nullable String remoteIp;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb", updatable = false)
    private @Nullable Map<String, Object> details;

    /** Required by JPA; application code should use the parameterized constructor. */
    @SuppressWarnings("NullAway.Init")
    protected AuditEventEntity() {}

    /**
     * Constructs a new immutable audit event row.
     *
     * <p><strong>Preconditions:</strong> {@code details} must contain only allowlisted codes and
     * identifiers — never raw tokens, secrets, or clinical PHI.
     *
     * @param occurredAt UTC timestamp when the event occurred
     * @param eventType event category
     * @param actorIssuer issuer URI identifying the authentication authority, or {@code null}
     * @param actorSubject non-null caller identifier (proxy-safe, separate from {@code patientId})
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role string, or {@code null} if unauthenticated
     * @param patientId optional local {@code patients.id} foreign key for the chart subject
     * @param remoteIp optional client IP address
     * @param details optional allowlisted JSON metadata map
     */
    public AuditEventEntity(
            Instant occurredAt,
            AuditEventType eventType,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            @Nullable String actorRole,
            @Nullable UUID patientId,
            @Nullable String remoteIp,
            @Nullable Map<String, Object> details) {
        this.id = UUID.randomUUID();
        this.occurredAt = occurredAt;
        this.eventType = eventType;
        this.actorIssuer = actorIssuer;
        this.actorSubject = actorSubject;
        this.actorFhirUser = actorFhirUser;
        this.actorRole = actorRole;
        this.patientId = patientId;
        this.remoteIp = remoteIp;
        this.details = details == null ? null : Map.copyOf(details);
    }

    public UUID getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public AuditEventType getEventType() {
        return eventType;
    }

    public @Nullable String getActorIssuer() {
        return actorIssuer;
    }

    public String getActorSubject() {
        return actorSubject;
    }

    public @Nullable String getActorFhirUser() {
        return actorFhirUser;
    }

    public @Nullable String getActorRole() {
        return actorRole;
    }

    public @Nullable UUID getPatientId() {
        return patientId;
    }

    public @Nullable String getRemoteIp() {
        return remoteIp;
    }

    public @Nullable Map<String, Object> getDetails() {
        return details;
    }
}
