package edu.jefferson.spine.fhir;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.AuthenticationException;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import edu.jefferson.spine.config.FhirProperties;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Single HAPI FHIR R4 client implementation reading {@code Patient} resources from either live Epic
 * or the loopback demo HAPI FHIR R4 server via {@link FhirClientFactory}.
 *
 * <p><strong>Data Provenance:</strong> Live read via {@code GET /Patient/{id}} against
 * {@code spine.fhir.base-url} (with bearer token) for {@link FhirDataSource#EPIC} or
 * {@code spine.demo.fhir-base-url} (with no {@code Authorization} header) for
 * {@link FhirDataSource#DEMO}. Logs contain structural status codes, source enum, boolean flags,
 * and timings only — never bearer tokens, patient IDs, names, MRNs, or raw payloads.
 */
@Component
public class HapiFhirPatientGateway implements FhirPatientGateway {

    private static final Logger log = LoggerFactory.getLogger(HapiFhirPatientGateway.class);

    private final FhirClientFactory clientFactory;
    private final FhirProperties fhirProperties;

    /**
     * Creates the HAPI FHIR R4 patient gateway.
     *
     * @param clientFactory factory constructing per-call clients routed by {@link FhirCallContext}
     * @param fhirProperties FHIR configuration supplying preferred {@code mrnSystem}
     */
    public HapiFhirPatientGateway(FhirClientFactory clientFactory, FhirProperties fhirProperties) {
        this.clientFactory = clientFactory;
        this.fhirProperties = fhirProperties;
    }

    /**
     * Fetches {@code GET /Patient/{id}} from the FHIR R4 server selected by {@code callContext} and
     * extracts MRN and display name.
     *
     * <p><strong>MRN Resolution:</strong> Matches {@code Patient.identifier} entries carrying
     * {@code type.coding.code == "MR"}, preferring {@code spine.fhir.mrn-system} when configured;
     * otherwise falls back to the first {@code MR} identifier. Returns {@code null} MRN fields if
     * none is present (common on some public sandbox test patients).
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank and
     * {@code callContext} must be resolved from server-side session state.
     *
     * @param fhirPatientId FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return extracted {@link FhirPatientProfile}
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    @Override
    public FhirPatientProfile fetchPatient(String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Patient patient;
        try {
            patient =
                    client.read().resource(Patient.class).withId(fhirPatientId).execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR Patient read failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR returned 401 Unauthorized", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR Patient read failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        Identifier mrn = selectMrnIdentifier(patient.getIdentifier(), fhirProperties.mrnSystem());
        String mrnSystem = mrn != null && mrn.hasSystem() ? mrn.getSystem() : null;
        String mrnValue = mrn != null && mrn.hasValue() ? mrn.getValue() : null;
        String displayName = extractDisplayName(patient.getName());
        log.debug(
                "FHIR Patient read completed: source={}, status=200, mrnFound={}, durationMs={}",
                callContext.dataSource(),
                mrnValue != null,
                elapsedMs(startNanos));
        return new FhirPatientProfile(fhirPatientId, mrnSystem, mrnValue, displayName);
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private static String failureSummary(RuntimeException ex) {
        if (ex instanceof BaseServerResponseException serverEx) {
            return "status=" + serverEx.getStatusCode();
        }
        return "error=" + ex.getClass().getSimpleName();
    }

    private static @Nullable Identifier selectMrnIdentifier(
            List<Identifier> identifiers, @Nullable String preferredSystem) {
        Identifier firstMr = null;
        for (Identifier identifier : identifiers) {
            if (!isMrCoding(identifier) || !identifier.hasValue()) {
                continue;
            }
            if (preferredSystem != null
                    && !preferredSystem.isBlank()
                    && preferredSystem.equals(identifier.getSystem())) {
                return identifier;
            }
            if (firstMr == null) {
                firstMr = identifier;
            }
        }
        return firstMr;
    }

    private static boolean isMrCoding(Identifier identifier) {
        if (!identifier.hasType()) {
            return false;
        }
        for (Coding coding : identifier.getType().getCoding()) {
            if ("MR".equalsIgnoreCase(coding.getCode())) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String extractDisplayName(List<HumanName> names) {
        if (names.isEmpty()) {
            return null;
        }
        HumanName chosen = names.stream()
                .filter(n -> n.getUse() == HumanName.NameUse.OFFICIAL)
                .findFirst()
                .orElse(names.getFirst());
        if (chosen.hasText() && !chosen.getText().isBlank()) {
            return chosen.getText().trim();
        }
        String single = chosen.getNameAsSingleString();
        return single == null || single.isBlank() ? null : single.trim();
    }
}
