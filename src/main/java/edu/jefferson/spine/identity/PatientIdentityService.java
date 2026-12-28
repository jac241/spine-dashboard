package edu.jefferson.spine.identity;

import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirPatientGateway;
import edu.jefferson.spine.fhir.FhirPatientProfile;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves, links, and just-in-time provisions local {@code patients} rows during sign-in.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table {@code patients}.
 * On cache miss (or explicit refresh), fetches {@code GET /Patient/{id}} through the single
 * {@link FhirPatientGateway} routed by {@link FhirCallContext} (live Epic FHIR R4 for
 * {@link FhirDataSource#EPIC}, or the seeded loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}), and caches/refreshes
 * {@code mrn_system}, {@code mrn_value}, and {@code display_name} locally.
 */
@Service
public class PatientIdentityService {

    private final PatientRepository patientRepository;
    private final FhirPatientGateway fhirPatientGateway;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Creates the patient identity resolution service.
     *
     * @param patientRepository local PostgreSQL {@code patients} repository
     * @param fhirPatientGateway single FHIR R4 patient gateway routing Epic and Demo calls via
     *     {@link FhirCallContext}
     * @param eventPublisher Spring event publisher for {@link PatientProvisionedEvent}
     */
    public PatientIdentityService(
            PatientRepository patientRepository,
            FhirPatientGateway fhirPatientGateway,
            ApplicationEventPublisher eventPublisher) {
        this.patientRepository = patientRepository;
        this.fhirPatientGateway = fhirPatientGateway;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Resolves an existing local patient by {@code fhirPatientId} or provisions/links one from the
     * FHIR R4 server selected by {@code callContext}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must originate from the server-side
     * OAuth2 token response's top-level {@code "patient"} claim (for {@link FhirDataSource#EPIC})
     * or a server-defined demo persona (for {@link FhirDataSource#DEMO}), never from a
     * client-supplied URL parameter. {@code actorSubject} identifies the caller and may differ
     * from the patient during MyChart proxy logins.
     *
     * @param fhirPatientId Epic or synthetic FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param actorIssuer authentication issuer URI for provisioning audit events
     * @param actorSubject caller identifier (proxy-safe)
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role string
     * @return resolved or newly provisioned {@link PatientEntity}
     * @throws FhirUnauthorizedException if the upstream FHIR {@code Patient} read returns HTTP
     *     {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    @Transactional
    public PatientEntity resolveOrProvisionPatient(
            String fhirPatientId,
            FhirCallContext callContext,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            String actorRole) {
        Optional<PatientEntity> existingByFhirId = patientRepository.findByFhirPatientId(fhirPatientId);
        if (existingByFhirId.isPresent()) {
            PatientEntity patient = existingByFhirId.get();
            patient.recordLogin(Instant.now());
            return patientRepository.save(patient);
        }

        FhirPatientProfile profile = fhirPatientGateway.fetchPatient(fhirPatientId, callContext);
        PatientEntity patient = findByMrn(profile)
                .map(found -> {
                    found.linkFhirProfile(fhirPatientId, profile.displayName());
                    return found;
                })
                .orElseGet(() -> {
                    PatientEntity created = patientRepository.save(new PatientEntity(
                            fhirPatientId, profile.mrnSystem(), profile.mrnValue(), profile.displayName()));
                    eventPublisher.publishEvent(new PatientProvisionedEvent(
                            created.getId(), fhirPatientId, actorIssuer, actorSubject, actorFhirUser, actorRole));
                    return created;
                });

        patient.recordLogin(Instant.now());
        return patientRepository.save(patient);
    }

    /**
     * Fetches the latest FHIR R4 {@code Patient} profile and refreshes {@code display_name} on an
     * already linked local record while preserving its surrogate UUID.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must already exist in the local
     * {@code patients} table and {@code callContext} must be resolved from server-side state.
     *
     * @param fhirPatientId FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return updated {@link PatientEntity}
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws IllegalStateException if no local row exists for {@code fhirPatientId} or if
     *     {@link FhirDataSource#DEMO} is requested when {@code spine.demo.enabled=false}
     */
    @Transactional
    public PatientEntity refreshFromFhir(String fhirPatientId, FhirCallContext callContext) {
        PatientEntity patient = patientRepository
                .findByFhirPatientId(fhirPatientId)
                .orElseThrow(() -> new IllegalStateException("No local patient linked to supplied FHIR ID"));
        FhirPatientProfile profile = fhirPatientGateway.fetchPatient(fhirPatientId, callContext);
        patient.refreshDisplayName(profile.displayName());
        return patientRepository.save(patient);
    }

    private Optional<PatientEntity> findByMrn(FhirPatientProfile profile) {
        if (profile.mrnSystem() == null
                || profile.mrnSystem().isBlank()
                || profile.mrnValue() == null
                || profile.mrnValue().isBlank()) {
            return Optional.empty();
        }
        return patientRepository.findByMrnSystemAndMrnValue(profile.mrnSystem(), profile.mrnValue());
    }
}
