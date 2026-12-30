package edu.jefferson.spine.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.handler.TracingObservationHandler;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * Unit tests for {@link SpineTimingObservationHandler} verifying {@code spine.*} prefix scoping,
 * {@code DEBUG}/{@code WARN} log levels, allowlisted low-cardinality tags, high-cardinality tag and
 * exception-message omission, and per-observation MDC {@code traceId}/{@code spanId} restoration.
 */
class SpineTimingObservationHandlerTest {

    private Logger handlerLogger;
    private @Nullable Level previousLevel;
    private ListAppender<ILoggingEvent> appender;
    private ObservationRegistry registry;
    private SpineTimingObservationHandler handler;

    @BeforeEach
    void setUp() {
        handlerLogger = (Logger) LoggerFactory.getLogger(SpineTimingObservationHandler.class);
        previousLevel = handlerLogger.getLevel();
        appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        handlerLogger.setLevel(Level.DEBUG);

        handler = new SpineTimingObservationHandler();
        registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(handler);
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        handlerLogger.detachAppender(appender);
        handlerLogger.setLevel(previousLevel);
    }

    @Test
    void logsSuccessAtDebugWithAllowlistedTagsAndOmitsOtherTags() {
        Observation.createNotStarted("spine.fhir.stage", registry)
                .lowCardinalityKeyValue("stage", "outpatient-appointments")
                .lowCardinalityKeyValue("internalFlag", "should-not-log")
                .highCardinalityKeyValue("patientId", "pat-secret-123")
                .highCardinalityKeyValue("mrn", "MRN-999999")
                .observe(() -> {});

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
        assertThat(event.getFormattedMessage())
                .contains("span=spine.fhir.stage")
                .contains("durationMs=")
                .contains("outcome=ok")
                .contains("stage=outpatient-appointments")
                .doesNotContain("internalFlag")
                .doesNotContain("should-not-log")
                .doesNotContain("patientId")
                .doesNotContain("pat-secret-123")
                .doesNotContain("mrn")
                .doesNotContain("MRN-999999");
    }

    @Test
    void logsFailureAtWarnWithSimpleClassNameOnlyAndOmitsRawExceptionMessage() {
        assertThatThrownBy(() -> Observation.createNotStarted("spine.outpatient.load-schedule", registry)
                        .highCardinalityKeyValue("token", "bearer-super-secret")
                        .observe(() -> {
                            throw new IllegalStateException("PHI patient=Elena Vance MRN=12345 token=abc");
                        }))
                .isInstanceOf(IllegalStateException.class);

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .contains("span=spine.outpatient.load-schedule")
                .contains("durationMs=")
                .contains("outcome=error")
                .contains("error=IllegalStateException")
                .doesNotContain("Elena Vance")
                .doesNotContain("12345")
                .doesNotContain("bearer-super-secret")
                .doesNotContain("token=abc");
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    void ignoresObservationsWithoutSpinePrefix() {
        Observation.Context nonSpine = new Observation.Context();
        nonSpine.setName("http.server.requests");
        assertThat(handler.supportsContext(nonSpine)).isFalse();

        Observation.createNotStarted("http.server.requests", registry).observe(() -> {});
        Observation.createNotStarted("spring.security.filterchains", registry).observe(() -> {});

        assertThat(appender.list).isEmpty();
    }

    @Test
    void bindsObservationSpanMdcDuringStopAndRestoresCallerMdc() {
        String expectedTraceId = "0123456789abcdef0123456789abcdef";
        String expectedSpanId = "fedcba9876543210";

        TraceContext traceContext = mock(TraceContext.class);
        when(traceContext.traceId()).thenReturn(expectedTraceId);
        when(traceContext.spanId()).thenReturn(expectedSpanId);
        Span span = mock(Span.class);
        when(span.context()).thenReturn(traceContext);

        Observation.Context context = new Observation.Context();
        context.setName("spine.test.span");
        TracingObservationHandler.TracingContext tracingContext = new TracingObservationHandler.TracingContext();
        tracingContext.setSpan(span);
        context.put(TracingObservationHandler.TracingContext.class, tracingContext);

        // Case 1: Caller MDC already populated with parent span identifiers.
        MDC.put("traceId", expectedTraceId);
        MDC.put("spanId", "0000000000000001");
        handler.onStart(context);
        handler.onStop(context);

        assertThat(MDC.get("traceId")).isEqualTo(expectedTraceId);
        assertThat(MDC.get("spanId")).isEqualTo("0000000000000001");

        // Case 2: Caller MDC empty before stop.
        MDC.clear();
        handler.onStart(context);
        handler.onStop(context);

        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("spanId")).isNull();

        assertThat(appender.list).hasSize(2);
        for (ILoggingEvent event : appender.list) {
            assertThat(event.getMDCPropertyMap())
                    .containsEntry("traceId", expectedTraceId)
                    .containsEntry("spanId", expectedSpanId);
        }
    }
}
