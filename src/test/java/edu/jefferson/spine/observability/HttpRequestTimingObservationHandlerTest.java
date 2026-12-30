package edu.jefferson.spine.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.handler.TracingObservationHandler;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Unit tests for {@link HttpRequestTimingObservationHandler},
 * {@link PhiSafeServerRequestObservationConvention}, and {@link RedactedSpanException}.
 */
class HttpRequestTimingObservationHandlerTest {

    private Logger handlerLogger;
    private @Nullable Level previousLevel;
    private ListAppender<ILoggingEvent> appender;
    private HttpRequestTimingObservationHandler handler;

    @BeforeEach
    void setUp() {
        handlerLogger = (Logger) LoggerFactory.getLogger(HttpRequestTimingObservationHandler.class);
        previousLevel = handlerLogger.getLevel();
        appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        handlerLogger.setLevel(Level.DEBUG);
        handler = new HttpRequestTimingObservationHandler();
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
        handlerLogger.detachAppender(appender);
        handlerLogger.setLevel(previousLevel);
    }

    @Test
    void logsRailsStyleCompletionWithTemplatedUriAndSpanMdcAndOmitsConcreteUrlAndQuery() {
        String traceId = "11111111111111111111111111111111";
        String spanId = "2222222222222222";
        TraceContext traceContext = mock(TraceContext.class);
        when(traceContext.traceId()).thenReturn(traceId);
        when(traceContext.spanId()).thenReturn(spanId);
        Span span = mock(Span.class);
        when(span.context()).thenReturn(traceContext);

        MockHttpServletRequest request422 = new MockHttpServletRequest(
                "POST", "/patient/physical-therapy/sessions/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
        request422.setQueryString("secret=abc");
        MockHttpServletResponse response422 = new MockHttpServletResponse();
        response422.setStatus(422);

        ServerRequestObservationContext ctx422 = new ServerRequestObservationContext(request422, response422);
        ctx422.addLowCardinalityKeyValue(KeyValue.of("method", "POST"));
        ctx422.addLowCardinalityKeyValue(KeyValue.of("uri", "/patient/physical-therapy/sessions"));
        ctx422.addLowCardinalityKeyValue(KeyValue.of("status", "422"));
        ctx422.addHighCardinalityKeyValue(
                KeyValue.of("http.url", "/patient/physical-therapy/sessions/9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d"));
        TracingObservationHandler.TracingContext tracingContext = new TracingObservationHandler.TracingContext();
        tracingContext.setSpan(span);
        ctx422.put(TracingObservationHandler.TracingContext.class, tracingContext);

        handler.onStart(ctx422);
        handler.onStop(ctx422);

        MockHttpServletRequest request200 = new MockHttpServletRequest("GET", "/patient/spine-visits");
        MockHttpServletResponse response200 = new MockHttpServletResponse();
        response200.setStatus(200);

        ServerRequestObservationContext ctx200 = new ServerRequestObservationContext(request200, response200);
        ctx200.addLowCardinalityKeyValue(KeyValue.of("method", "GET"));
        ctx200.addLowCardinalityKeyValue(KeyValue.of("uri", "/patient/spine-visits"));
        ctx200.addLowCardinalityKeyValue(KeyValue.of("status", "200"));
        handler.onStart(ctx200);
        handler.onStop(ctx200);

        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("spanId")).isNull();

        assertThat(appender.list).hasSize(2);
        ILoggingEvent event422 = appender.list.get(0);
        assertThat(event422.getLevel()).isEqualTo(Level.DEBUG);
        assertThat(event422.getFormattedMessage())
                .matches("Completed 422 UNPROCESSABLE_CONTENT POST /patient/physical-therapy/sessions in \\d+ms")
                .doesNotContain("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d")
                .doesNotContain("secret=abc")
                .doesNotContain("http.url");
        assertThat(event422.getMDCPropertyMap())
                .containsEntry("traceId", traceId)
                .containsEntry("spanId", spanId);

        ILoggingEvent event200 = appender.list.get(1);
        assertThat(event200.getFormattedMessage()).matches("Completed 200 OK GET /patient/spine-visits in \\d+ms");
    }

    @Test
    void ignoresNonServerRequestObservationContexts() {
        Observation.Context nonHttp = new Observation.Context();
        nonHttp.setName("spine.outpatient.load-schedule");
        assertThat(handler.supportsContext(nonHttp)).isFalse();
        assertThat(appender.list).isEmpty();
    }

    @Test
    void phiSafeConventionOmitsHighCardinalityHttpUrlAndPreservesLowCardinalityTemplate() {
        PhiSafeServerRequestObservationConvention convention = new PhiSafeServerRequestObservationConvention();
        MockHttpServletRequest request =
                new MockHttpServletRequest("PUT", "/patient/physical-therapy/sessions/uuid-123/rating");
        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                "/patient/physical-therapy/sessions/{sessionId}/rating");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        ServerRequestObservationContext context = new ServerRequestObservationContext(request, response);
        context.setPathPattern("/patient/physical-therapy/sessions/{sessionId}/rating");

        assertThat(convention.getHighCardinalityKeyValues(context)).isEmpty();
        assertThat(convention.getLowCardinalityKeyValues(context))
                .contains(
                        KeyValue.of("method", "PUT"),
                        KeyValue.of("uri", "/patient/physical-therapy/sessions/{sessionId}/rating"),
                        KeyValue.of("status", "200"),
                        KeyValue.of("outcome", "SUCCESS"),
                        KeyValue.of("exception", "none"));
    }

    @Test
    void redactedSpanExceptionRetainsOnlySimpleClassNameWithNoCauseOrStackTrace() {
        IllegalArgumentException cause = new IllegalArgumentException("MRN=987654 bearer=secret-tok");
        IllegalStateException original = new IllegalStateException("OperationOutcome Elena Vance", cause);

        RedactedSpanException redacted = new RedactedSpanException(original);

        assertThat(redacted.getMessage()).isEqualTo("IllegalStateException");
        assertThat(redacted.getCause()).isNull();
        assertThat(redacted.getStackTrace()).isEmpty();
        assertThat(redacted.toString())
                .doesNotContain("MRN=987654")
                .doesNotContain("secret-tok")
                .doesNotContain("OperationOutcome")
                .doesNotContain("Elena Vance");
    }
}
