package edu.jefferson.spine.observability;

import io.micrometer.common.KeyValues;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Server HTTP observation convention that omits concrete high-cardinality {@code http.url} values
 * (which may include FHIR appointment IDs, session UUIDs, query parameters, or unmapped 404 paths)
 * while retaining low-cardinality route templates ({@code method}, {@code uri}, {@code status},
 * {@code outcome}, and {@code exception}).
 *
 * <p><strong>Data Provenance:</strong> Pure HTTP observation metadata filter; stores and transmits
 * no clinical data, PostgreSQL rows, or Epic FHIR R4 payloads.
 */
final class PhiSafeServerRequestObservationConvention extends DefaultServerRequestObservationConvention {

    @Override
    public KeyValues getHighCardinalityKeyValues(ServerRequestObservationContext context) {
        return KeyValues.empty();
    }
}
