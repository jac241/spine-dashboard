package edu.jefferson.spine.identity;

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
 * When {@code fhir_patient_id} is not yet linked locally (or when an explicit refresh is
 * requested), calls {@link FhirPatientGateway#fetchPatient(String, String)} against live Epic FHIR
 * R4 ({@code GET /Patient/{id}}) and caches/refreshes {@code mrn_system}, {@code mrn_value}, and
 * {@code display_name} locally.
 */
@Service
public class PatientIdentityService {

    private final PatientRepository patientRepository;
    private final FhirPatientGateway fhirPatientGateway;
    private final ApplicationEventPublisher eventPublisher;

    public PatientIdentityService(
            PatientRepository patientRepository,
            FhirPatientGateway fhirPatientGateway,
            ApplicationEventPublisher eventPublisher) {
        this.patientRepository = patientRepository;
        this.fhirPatientGateway = fhirPatientGateway;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Resolves an existing local patient by {@code fhirPatientId} or provisions/links one from FHIR.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must originate from the server-side
     * OAuth2 token response's top-level {@code "patient"} claim (or a {@code dev} mock persona),
     * never from a client-supplied URL parameter. {@code actorSubject} identifies the caller and may
     * differ from the patient during MyChart proxy logins.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token used only on cache miss
     * @param actorIssuer authentication issuer URI for provisioning audit events
     * @param actorSubject caller identifier (proxy-safe)
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role string
     * @return resolved or newly provisioned {@link PatientEntity}
     * @throws FhirUnauthorizedException if the FHIR {@code Patient} read returns HTTP {@code 401}
     */
    @Transactional
    public PatientEntity resolveOrProvisionPatient(
            String fhirPatientId,
            String bearerToken,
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

        FhirPatientProfile profile = fhirPatientGateway.fetchPatient(fhirPatientId, bearerToken);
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
     * Fetches the latest Epic FHIR {@code Patient} profile and refreshes {@code display_name} on
     * an already linked local record while preserving its surrogate UUID.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token
     * @return updated {@link PatientEntity}
     * @throws FhirUnauthorizedException if Epic returns HTTP {@code 401}
     * @throws IllegalStateException if no local row exists for {@code fhirPatientId}
     */
    @Transactional
    public PatientEntity refreshFromFhir(String fhirPatientId, String bearerToken) {
        PatientEntity patient = patientRepository
                .findByFhirPatientId(fhirPatientId)
                .orElseThrow(() -> new IllegalStateException("No local patient linked to supplied FHIR ID"));
        FhirPatientProfile profile = fhirPatientGateway.fetchPatient(fhirPatientId, bearerToken);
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
