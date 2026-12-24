package edu.jefferson.spine.identity;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Domain event published when a new local patient identity row is created during sign-in.
 *
 * <p><strong>Data Provenance:</strong> Local application event carrying only non-PHI identifiers
 * suitable for append-only recording in PostgreSQL table {@code audit_events}.
 *
 * @param patientId newly provisioned local surrogate UUID ({@code patients.id})
 * @param fhirPatientId Epic FHIR {@code Patient.id} linked to this record
 * @param actorIssuer OIDC issuer URI if known
 * @param actorSubject authenticated caller subject (may be a MyChart proxy)
 * @param actorFhirUser optional OIDC {@code fhirUser} claim
 * @param actorRole granted role string
 */
public record PatientProvisionedEvent(
        UUID patientId,
        String fhirPatientId,
        @Nullable String actorIssuer,
        String actorSubject,
        @Nullable String actorFhirUser,
        String actorRole) {}
