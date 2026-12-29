package edu.jefferson.spine.physicaltherapy;

import org.jspecify.annotations.Nullable;

/**
 * Immutable actor metadata passed from authenticated web controllers to
 * {@link PhysicalTherapyService} for append-only {@code audit_events} recording without coupling
 * the domain package to servlet types.
 *
 * <p><strong>Data Provenance:</strong> Populated strictly from server-side
 * {@code SpineUserPrincipal} and request remote IP; {@code subject} and {@code fhirUser} are kept
 * separate from {@code patient_id} in {@code audit_events} to preserve MyChart proxy traceability.
 *
 * @param issuer authentication issuer URI, or {@code null}
 * @param subject non-null caller identifier recorded as {@code actor_subject}
 * @param fhirUser optional OIDC {@code fhirUser} claim
 * @param role granted role name, or {@code null}
 * @param remoteIp optional client IP address
 */
public record PhysicalTherapyAuditActor(
        @Nullable String issuer,
        String subject,
        @Nullable String fhirUser,
        @Nullable String role,
        @Nullable String remoteIp) {}
