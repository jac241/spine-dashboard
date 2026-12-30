package edu.jefferson.spine.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Emits uniform, PHI-safe timing logs for {@code spine.*} Micrometer observations backed by
 * {@code @Observed} methods and {@code FhirCallScope} stages.
 *
 * <p><strong>Data Provenance:</strong> Consumes in-memory Micrometer {@link Observation.Context}
 * timing metadata and optional OpenTelemetry trace/span identifiers only. Owns no database state
 * and never accesses Epic FHIR R4 or PostgreSQL.
 *
 * <p><strong>PHI Safety:</strong> Logs strictly {@code span}, {@code durationMs}, {@code outcome}
 * ({@code ok} or {@code error}), allowlisted low-cardinality tags ({@code stage}), and the
 * exception simple class name on failure. Never reads high-cardinality key-values and never logs
 * method arguments, return values, tokens, patient identifiers, or raw exception messages.
 */
@Component
public class SpineTimingObservationHandler implements ObservationHandler<Observation.Context> {

    private static final Logger log = LoggerFactory.getLogger(SpineTimingObservationHandler.class);
    private static final String SPINE_OBSERVATION_PREFIX = "spine.";
    private static final String START_NANOS_KEY = SpineTimingObservationHandler.class.getName() + ".startNanos";
    private static final Set<String> ALLOWED_LOW_CARDINALITY_TAGS = Set.of("stage");

    /**
     * Claims only observations whose name starts with {@code spine.}.
     *
     * @param context observation context being evaluated
     * @return {@code true} when the observation name is non-null and starts with {@code spine.}
     */
    @Override
    public boolean supportsContext(Observation.Context context) {
        String name = context.getName();
        return name != null && name.startsWith(SPINE_OBSERVATION_PREFIX);
    }

    /**
     * Records the monotonic start timestamp in {@code context} without emitting a log line.
     *
     * <p><strong>Preconditions:</strong> {@code context} must match
     * {@link #supportsContext(Observation.Context)}.
     *
     * @param context starting observation context
     */
    @Override
    public void onStart(Observation.Context context) {
        context.put(START_NANOS_KEY, System.nanoTime());
    }

    /**
     * Logs completion timing for a {@code spine.*} observation at {@code DEBUG} on success or
     * {@code WARN} on error, temporarily binding the observation's own {@code traceId} and
     * {@code spanId} into SLF4J MDC so nested/parallel timings retain their distinct child span
     * identifiers even though Micrometer closes the observation scope before invoking
     * {@code onStop}.
     *
     * <p><strong>Preconditions:</strong> {@code context} must match
     * {@link #supportsContext(Observation.Context)}. Caller MDC {@code traceId}/{@code spanId}
     * values are unconditionally restored before returning.
     *
     * @param context stopping observation context
     */
    @Override
    public void onStop(Observation.Context context) {
        String rawName = context.getName();
        String spanName = rawName != null ? rawName : "spine.unknown";
        @Nullable Long startNanos = context.get(START_NANOS_KEY);
        long durationMs = startNanos != null ? TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos) : 0L;
        String allowlistedTags = formatAllowlistedTags(context);
        @Nullable Throwable error = context.getError();

        ObservationMdcSupport.withObservationSpanMdc(context, () -> {
            if (error != null) {
                log.warn(
                        "span={}, durationMs={}, outcome=error{}, error={}",
                        spanName,
                        durationMs,
                        allowlistedTags,
                        ObservationMdcSupport.simpleErrorType(error));
            } else {
                log.debug("span={}, durationMs={}, outcome=ok{}", spanName, durationMs, allowlistedTags);
            }
        });
    }

    private static String formatAllowlistedTags(Observation.Context context) {
        StringBuilder builder = new StringBuilder();
        for (KeyValue keyValue : context.getLowCardinalityKeyValues()) {
            String key = keyValue.getKey();
            String value = keyValue.getValue();
            if (ALLOWED_LOW_CARDINALITY_TAGS.contains(key) && !value.isBlank()) {
                builder.append(", ").append(key).append('=').append(value);
            }
        }
        return builder.toString();
    }
}
