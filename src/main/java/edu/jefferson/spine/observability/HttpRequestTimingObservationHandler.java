package edu.jefferson.spine.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.stereotype.Component;

/**
 * Emits a concise, Rails-style HTTP completion line ({@code Completed <status> <method> <uri> in
 * <N>ms}) for {@link ServerRequestObservationContext} observations at {@code DEBUG} level.
 *
 * <p><strong>Data Provenance:</strong> Reads only in-memory HTTP server observation metadata
 * (response status and low-cardinality {@code method}, {@code uri}, and {@code status} tags); owns
 * no database state and never accesses Epic FHIR R4 or PostgreSQL.
 *
 * <p><strong>PHI Safety:</strong> Logs only the HTTP status code/phrase, HTTP method, templated
 * low-cardinality {@code uri}, and elapsed milliseconds. Never reads
 * {@code HttpServletRequest#getRequestURI()}, concrete path parameters, query strings, request
 * headers, or high-cardinality observation key-values.
 */
@Component
public class HttpRequestTimingObservationHandler implements ObservationHandler<ServerRequestObservationContext> {

    private static final Logger log = LoggerFactory.getLogger(HttpRequestTimingObservationHandler.class);
    private static final String START_NANOS_KEY = HttpRequestTimingObservationHandler.class.getName() + ".startNanos";

    /**
     * Claims only HTTP server request observations.
     *
     * @param context observation context being evaluated
     * @return {@code true} when {@code context} is a {@link ServerRequestObservationContext}
     */
    @Override
    public boolean supportsContext(Observation.Context context) {
        return context instanceof ServerRequestObservationContext;
    }

    /**
     * Records the monotonic request start timestamp in {@code context}.
     *
     * @param context starting HTTP server observation context
     */
    @Override
    public void onStart(ServerRequestObservationContext context) {
        context.put(START_NANOS_KEY, System.nanoTime());
    }

    /**
     * Logs request completion timing aligned with the HTTP server span's {@code traceId} and
     * {@code spanId} in SLF4J MDC, restoring caller MDC values unconditionally before returning.
     *
     * @param context stopping HTTP server observation context
     */
    @Override
    public void onStop(ServerRequestObservationContext context) {
        @Nullable Long startNanos = context.get(START_NANOS_KEY);
        long durationMs = startNanos != null ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos) : 0L;
        String method = lowCardinalityValue(context, "method", "UNKNOWN");
        String uri = lowCardinalityValue(context, "uri", "UNKNOWN");
        String statusLabel = resolveStatusLabel(context);

        ObservationMdcSupport.withObservationSpanMdc(
                context, () -> log.debug("Completed {} {} {} in {}ms", statusLabel, method, uri, durationMs));
    }

    private static String resolveStatusLabel(ServerRequestObservationContext context) {
        int statusCode = 0;
        @Nullable HttpServletResponse response = context.getResponse();
        if (response != null && response.getStatus() > 0) {
            statusCode = response.getStatus();
        } else {
            String statusTag = lowCardinalityValue(context, "status", "");
            if (!statusTag.isBlank()) {
                try {
                    statusCode = Integer.parseInt(statusTag);
                } catch (NumberFormatException ignored) {
                    statusCode = 0;
                }
            }
        }
        if (statusCode <= 0) {
            return "UNKNOWN";
        }
        @Nullable HttpStatus resolved = HttpStatus.resolve(statusCode);
        return resolved != null ? resolved.toString() : String.valueOf(statusCode);
    }

    private static String lowCardinalityValue(Observation.Context context, String key, String fallback) {
        for (KeyValue keyValue : context.getLowCardinalityKeyValues()) {
            if (key.equals(keyValue.getKey())) {
                String value = keyValue.getValue();
                if (!value.isBlank()) {
                    return value;
                }
            }
        }
        return fallback;
    }
}
