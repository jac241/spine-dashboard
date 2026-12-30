package edu.jefferson.spine.observability;

import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.handler.TracingObservationHandler;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

/**
 * Shared SLF4J MDC span binding and exception-type formatting helpers used by the package's
 * PHI-safe observation handlers.
 *
 * <p><strong>Data Provenance:</strong> Operates strictly on in-memory Micrometer
 * {@link Observation.Context} metadata and SLF4J MDC {@code traceId}/{@code spanId} keys; stores
 * no state and never accesses clinical data, PostgreSQL, or Epic FHIR R4.
 */
final class ObservationMdcSupport {

    private static final String MDC_TRACE_ID = "traceId";
    private static final String MDC_SPAN_ID = "spanId";

    private ObservationMdcSupport() {}

    static void withObservationSpanMdc(Observation.Context context, Runnable loggingAction) {
        TracingObservationHandler.@Nullable TracingContext tracingContext =
                context.get(TracingObservationHandler.TracingContext.class);
        @Nullable Span span = tracingContext != null ? tracingContext.getSpan() : null;
        @Nullable TraceContext traceContext = span != null ? span.context() : null;
        @Nullable String traceId = traceContext != null ? traceContext.traceId() : null;
        @Nullable String spanId = traceContext != null ? traceContext.spanId() : null;

        if (traceId == null || traceId.isBlank() || spanId == null || spanId.isBlank()) {
            loggingAction.run();
            return;
        }

        @Nullable String previousTraceId = MDC.get(MDC_TRACE_ID);
        @Nullable String previousSpanId = MDC.get(MDC_SPAN_ID);
        MDC.put(MDC_TRACE_ID, traceId);
        MDC.put(MDC_SPAN_ID, spanId);
        try {
            loggingAction.run();
        } finally {
            restoreMdcKey(MDC_TRACE_ID, previousTraceId);
            restoreMdcKey(MDC_SPAN_ID, previousSpanId);
        }
    }

    static String simpleErrorType(Throwable error) {
        String simpleName = error.getClass().getSimpleName();
        return simpleName.isBlank() ? error.getClass().getName() : simpleName;
    }

    private static void restoreMdcKey(String key, @Nullable String previousValue) {
        if (previousValue == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previousValue);
        }
    }
}
