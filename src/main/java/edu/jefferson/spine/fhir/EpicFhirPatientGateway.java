package edu.jefferson.spine.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.interceptor.BearerTokenAuthInterceptor;
import ca.uhn.fhir.rest.server.exceptions.AuthenticationException;
import edu.jefferson.spine.config.FhirProperties;
import java.util.List;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * HAPI FHIR R4 client implementation reading {@code Patient} resources live from Epic.
 *
 * <p><strong>Data Provenance:</strong> Live read from Epic FHIR R4 API
 * ({@code GET {spine.fhir.base-url}/Patient/{id}}) using a lightweight per-request
 * {@link IGenericClient} bound to the user's server-side bearer token.
 */
@Component
@Profile("!mock")
public class EpicFhirPatientGateway implements FhirPatientGateway {

    private final FhirContext fhirContext;
    private final FhirProperties fhirProperties;

    public EpicFhirPatientGateway(FhirContext fhirContext, FhirProperties fhirProperties) {
        this.fhirContext = fhirContext;
        this.fhirProperties = fhirProperties;
    }

    /**
     * Fetches {@code GET /Patient/{id}} from Epic FHIR R4 and extracts MRN and display name.
     *
     * <p><strong>MRN Resolution:</strong> Matches {@code Patient.identifier} entries carrying
     * {@code type.coding.code == "MR"}, preferring {@code spine.fhir.mrn-system} when configured;
     * otherwise falls back to the first {@code MR} identifier. Returns {@code null} MRN fields if
     * none is present (common on some public sandbox test patients).
     *
     * <p><strong>Preconditions:</strong> Active profile must not be {@code mock}; caller must pass
     * a valid Epic OAuth2 access token scoped for {@code patient/Patient.read}.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token
     * @return extracted {@link FhirPatientProfile}
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    @Override
    public FhirPatientProfile fetchPatient(String fhirPatientId, String bearerToken) {
        IGenericClient client = fhirContext.newRestfulGenericClient(fhirProperties.baseUrl());
        client.registerInterceptor(new BearerTokenAuthInterceptor(bearerToken));
        Patient patient;
        try {
            patient =
                    client.read().resource(Patient.class).withId(fhirPatientId).execute();
        } catch (AuthenticationException ex) {
            throw new FhirUnauthorizedException("Upstream Epic FHIR returned 401 Unauthorized", ex);
        }

        Identifier mrn = selectMrnIdentifier(patient.getIdentifier(), fhirProperties.mrnSystem());
        String mrnSystem = mrn != null && mrn.hasSystem() ? mrn.getSystem() : null;
        String mrnValue = mrn != null && mrn.hasValue() ? mrn.getValue() : null;
        String displayName = extractDisplayName(patient.getName());
        return new FhirPatientProfile(fhirPatientId, mrnSystem, mrnValue, displayName);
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
