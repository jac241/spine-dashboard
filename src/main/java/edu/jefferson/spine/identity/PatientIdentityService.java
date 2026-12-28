package edu.jefferson.spine.identity;

import edu.jefferson.spine.fhir.EpicFhirPatientGateway;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirPatientGateway;
import edu.jefferson.spine.fhir.FhirPatientProfile;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.MockFhirPatientGateway;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves, links, and just-in-time provisions local {@code patients} rows during sign-in.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table {@code patients}.
 * Routes patient lookups per session via explicit {@link FhirDataSource}: {@link FhirDataSource#EPIC}
 * reads live from Epic FHIR R4 ({@code GET /Patient/{id}}) via {@link EpicFhirPatientGateway}, and
 * {@link FhirDataSource#DEMO} reads synthetic fixtures via {@link MockFhirPatientGateway} when
 * {@code spine.demo.enabled=true}. On cache miss (or explicit refresh), caches/refreshes
 * {@code mrn_system}, {@code mrn_value}, and {@code display_name} locally.
 */
@Service
public class PatientIdentityService {

    private final PatientRepository patientRepository;
    private final EpicFhirPatientGateway epicFhirPatientGateway;
    private final ObjectProvider<MockFhirPatientGateway> mockFhirPatientGatewayProvider;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Creates the patient identity resolution service with explicit live and optional demo gateways.
     *
     * @param patientRepository local PostgreSQL {@code patients} repository
     * @param epicFhirPatientGateway live Epic FHIR R4 patient gateway (always active)
     * @param mockFhirPatientGatewayProvider optional seeded demo patient gateway (absent when
     *     {@code spine.demo.enabled=false})
     * @param eventPublisher Spring event publisher for {@link PatientProvisionedEvent}
     */
    public PatientIdentityService(
            PatientRepository patientRepository,
            EpicFhirPatientGateway epicFhirPatientGateway,
            ObjectProvider<MockFhirPatientGateway> mockFhirPatientGatewayProvider,
            ApplicationEventPublisher eventPublisher) {
        this.patientRepository = patientRepository;
        this.epicFhirPatientGateway = epicFhirPatientGateway;
        this.mockFhirPatientGatewayProvider = mockFhirPatientGatewayProvider;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Resolves an existing local patient by {@code fhirPatientId} or provisions/links one from the
     * explicitly requested {@link FhirDataSource}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must originate from the server-side
     * OAuth2 token response's top-level {@code "patient"} claim (for {@link FhirDataSource#EPIC})
     * or a server-defined demo persona (for {@link FhirDataSource#DEMO}), never from a
     * client-supplied URL parameter. {@code actorSubject} identifies the caller and may differ
     * from the patient during MyChart proxy logins.
     *
     * @param fhirPatientId Epic or synthetic FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token used only on {@link FhirDataSource#EPIC}
     *     cache miss (empty string for {@link FhirDataSource#DEMO})
     * @param actorIssuer authentication issuer URI for provisioning audit events
     * @param actorSubject caller identifier (proxy-safe)
     * @param actorFhirUser optional OIDC {@code fhirUser} claim
     * @param actorRole granted role string
     * @param dataSource explicit per-session FHIR gateway source ({@link FhirDataSource#EPIC} or
     *     {@link FhirDataSource#DEMO})
     * @return resolved or newly provisioned {@link PatientEntity}
     * @throws FhirUnauthorizedException if the live Epic FHIR {@code Patient} read returns HTTP
     *     {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    @Transactional
    public PatientEntity resolveOrProvisionPatient(
            String fhirPatientId,
            String bearerToken,
            @Nullable String actorIssuer,
            String actorSubject,
            @Nullable String actorFhirUser,
            String actorRole,
            FhirDataSource dataSource) {
        FhirPatientGateway gateway = resolveGateway(dataSource);
        Optional<PatientEntity> existingByFhirId = patientRepository.findByFhirPatientId(fhirPatientId);
        if (existingByFhirId.isPresent()) {
            PatientEntity patient = existingByFhirId.get();
            patient.recordLogin(Instant.now());
            return patientRepository.save(patient);
        }

        FhirPatientProfile profile = gateway.fetchPatient(fhirPatientId, bearerToken);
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
        FhirPatientProfile profile = resolveGateway(FhirDataSource.EPIC).fetchPatient(fhirPatientId, bearerToken);
        patient.refreshDisplayName(profile.displayName());
        return patientRepository.save(patient);
    }

    private FhirPatientGateway resolveGateway(FhirDataSource dataSource) {
        return switch (dataSource) {
            case EPIC -> epicFhirPatientGateway;
            case DEMO -> {
                MockFhirPatientGateway mockGateway = mockFhirPatientGatewayProvider.getIfAvailable();
                if (mockGateway == null) {
                    throw new IllegalStateException(
                            "Demo FHIR patient gateway is unavailable when spine.demo.enabled=false");
                }
                yield mockGateway;
            }
        };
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
