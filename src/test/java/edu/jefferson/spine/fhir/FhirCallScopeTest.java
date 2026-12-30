package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import edu.jefferson.spine.config.FhirProperties;
import edu.jefferson.spine.observability.SpineTimingObservationHandler;
import io.micrometer.context.ContextRegistry;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.Baggage;
import io.micrometer.tracing.CurrentTraceContext;
import io.micrometer.tracing.ScopedSpan;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.SpanCustomizer;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.contextpropagation.ObservationAwareSpanThreadLocalAccessor;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderThreadLocalAccessor;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * Unit tests for {@link FhirCallScope} verifying timeout-bounded {@code StructuredTaskScope}
 * execution, fail-fast HTTP {@code 401} sibling cancellation, exception propagation/wrapping,
 * thread interruption restoration, and {@code spine.fhir.stage} observation/MDC propagation into
 * forked virtual threads.
 */
class FhirCallScopeTest {

    @Test
    void runsParallelSubtasksAndSingleCall() {
        FhirCallScope callScope = createScope(Duration.ofSeconds(2));

        String combined = callScope.run("parallel-test", scope -> {
            var left = scope.fork(() -> "left");
            var right = scope.fork(() -> "right");
            scope.join();
            return left.get() + "+" + right.get();
        });
        assertThat(combined).isEqualTo("left+right");

        String single = callScope.runSingle("single-test", () -> "ok");
        assertThat(single).isEqualTo("ok");
    }

    @Test
    void cancelsInFlightSiblingAndPropagatesUnauthorizedUnwrapped() {
        FhirCallScope callScope = createScope(Duration.ofSeconds(2));
        CountDownLatch siblingStarted = new CountDownLatch(1);
        AtomicBoolean siblingInterrupted = new AtomicBoolean(false);
        FhirUnauthorizedException authError = new FhirUnauthorizedException("expired");

        assertThatThrownBy(() -> callScope.run("auth-test", scope -> {
                    scope.fork(() -> {
                        siblingStarted.countDown();
                        try {
                            Thread.sleep(5_000);
                        } catch (InterruptedException ex) {
                            siblingInterrupted.set(true);
                            Thread.currentThread().interrupt();
                        }
                        return "slow";
                    });
                    scope.fork(() -> {
                        siblingStarted.await(1, TimeUnit.SECONDS);
                        throw authError;
                    });
                    scope.join();
                    return "unreachable";
                }))
                .isSameAs(authError);

        assertThat(siblingInterrupted).isTrue();
    }

    @Test
    void propagatesIllegalStateAndExistingUnavailableExceptionUnwrapped() {
        FhirCallScope callScope = createScope(Duration.ofSeconds(2));
        IllegalStateException illegalState = new IllegalStateException("demo disabled");
        FhirDataUnavailableException unavailable = new FhirDataUnavailableException("already wrapped");

        assertThatThrownBy(() -> callScope.runSingle("demo-check", () -> {
                    throw illegalState;
                }))
                .isSameAs(illegalState);

        assertThatThrownBy(() -> callScope.runSingle("unavailable-check", () -> {
                    throw unavailable;
                }))
                .isSameAs(unavailable);
    }

    @Test
    void wrapsGenericFailuresAndTimeoutsIntoUnavailableException() {
        FhirCallScope fastScope = createScope(Duration.ofSeconds(2));

        assertThatThrownBy(() -> fastScope.runSingle("appointments", () -> {
                    throw new RuntimeException("upstream 503");
                }))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessage("FHIR stage 'appointments' unavailable")
                .hasCauseInstanceOf(RuntimeException.class);

        FhirCallScope shortTimeoutScope = createScope(Duration.ofMillis(120));
        long startNanos = System.nanoTime();
        assertThatThrownBy(() -> shortTimeoutScope.runSingle("locations", () -> {
                    try {
                        Thread.sleep(2_000);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return "late";
                }))
                .isInstanceOf(FhirDataUnavailableException.class)
                .hasMessage("FHIR stage 'locations' unavailable");
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .isLessThan(1_500);
    }

    @Test
    void restoresInterruptFlagWhenInterruptedDuringStage() {
        FhirCallScope callScope = createScope(Duration.ofSeconds(2));
        try {
            assertThatThrownBy(() -> callScope.run("interrupt-test", scope -> {
                        throw new InterruptedException("stop");
                    }))
                    .isInstanceOf(FhirDataUnavailableException.class)
                    .hasMessage("Interrupted during FHIR stage 'interrupt-test'")
                    .hasCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            // Clear interrupt status so subsequent tests on this worker thread start cleanly.
            Thread.interrupted();
        }
    }

    @Test
    void propagatesCallerTraceAndStageParentSpanIntoParallelVirtualThreadsWithoutLeaking() {
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(SpineTimingObservationHandler.class);
        @Nullable Level previousLevel = handlerLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        handlerLogger.setLevel(Level.DEBUG);
        MDC.clear();

        try {
            TracingFixture fixture = createTracingFixture(Duration.ofSeconds(2));
            Span outerSpan = fixture.tracer().nextSpan().name("http.request").start();
            String outerTraceId = outerSpan.context().traceId();
            String outerSpanId = outerSpan.context().spanId();
            assertThat(outerTraceId)
                    .isNotEqualTo("00000000000000000000000000000000")
                    .matches("[0-9a-f]{32}");
            assertThat(outerSpanId).isNotEqualTo("0000000000000000").matches("[0-9a-f]{16}");

            try (var outerScope = fixture.tracer().withSpan(outerSpan)) {
                record SubtaskObservation(
                        @Nullable String mdcTraceId,
                        @Nullable String stageSpanId,
                        @Nullable String childSpanId,
                        @Nullable String childParentSpanId,
                        @Nullable String childTraceId,
                        @Nullable String threadName) {}

                SubtaskObservation[] results = fixture.callScope().run("parallel-trace", scope -> {
                    var left = scope.fork(() -> {
                        String mdcTraceId = MDC.get("traceId");
                        String stageSpanId = MDC.get("spanId");
                        MDC.put("subtaskOnly", "left-secret");
                        AtomicReference<@Nullable String> childSpanId = new AtomicReference<>();
                        AtomicReference<@Nullable String> childParentSpanId = new AtomicReference<>();
                        AtomicReference<@Nullable String> childTraceId = new AtomicReference<>();
                        Observation.createNotStarted("spine.fhir.fetch-appointments", fixture.registry())
                                .observe(() -> {
                                    childTraceId.set(MDC.get("traceId"));
                                    childSpanId.set(MDC.get("spanId"));
                                    Span current = fixture.tracer().currentSpan();
                                    childParentSpanId.set(
                                            current != null ? current.context().parentId() : null);
                                });
                        return new SubtaskObservation(
                                mdcTraceId,
                                stageSpanId,
                                childSpanId.get(),
                                childParentSpanId.get(),
                                childTraceId.get(),
                                Thread.currentThread().getName());
                    });
                    var right = scope.fork(() -> {
                        String mdcTraceId = MDC.get("traceId");
                        String stageSpanId = MDC.get("spanId");
                        MDC.put("subtaskOnly", "right-secret");
                        AtomicReference<@Nullable String> childSpanId = new AtomicReference<>();
                        AtomicReference<@Nullable String> childParentSpanId = new AtomicReference<>();
                        AtomicReference<@Nullable String> childTraceId = new AtomicReference<>();
                        Observation.createNotStarted("spine.fhir.fetch-practitioner", fixture.registry())
                                .observe(() -> {
                                    childTraceId.set(MDC.get("traceId"));
                                    childSpanId.set(MDC.get("spanId"));
                                    Span current = fixture.tracer().currentSpan();
                                    childParentSpanId.set(
                                            current != null ? current.context().parentId() : null);
                                });
                        return new SubtaskObservation(
                                mdcTraceId,
                                stageSpanId,
                                childSpanId.get(),
                                childParentSpanId.get(),
                                childTraceId.get(),
                                Thread.currentThread().getName());
                    });
                    scope.join();
                    return new SubtaskObservation[] {left.get(), right.get()};
                });

                // Caller thread must return cleanly to outer span with no leaked subtask MDC or stage scope.
                assertThat(MDC.get("traceId")).isEqualTo(outerTraceId);
                assertThat(MDC.get("spanId")).isEqualTo(outerSpanId);
                assertThat(MDC.get("subtaskOnly")).isNull();
                assertThat(fixture.registry().getCurrentObservation()).isNull();

                SubtaskObservation left = results[0];
                SubtaskObservation right = results[1];
                assertThat(left.threadName()).startsWith("fhir-parallel-trace-");
                assertThat(right.threadName()).startsWith("fhir-parallel-trace-");
                assertThat(left.mdcTraceId()).isEqualTo(outerTraceId).matches("[0-9a-f]{32}");
                assertThat(right.mdcTraceId()).isEqualTo(outerTraceId).matches("[0-9a-f]{32}");
                assertThat(left.stageSpanId())
                        .isNotNull()
                        .isEqualTo(right.stageSpanId())
                        .isNotEqualTo(outerSpanId)
                        .matches("[0-9a-f]{16}");
                assertThat(left.childTraceId()).isEqualTo(outerTraceId);
                assertThat(right.childTraceId()).isEqualTo(outerTraceId);
                assertThat(left.childParentSpanId()).isEqualTo(left.stageSpanId());
                assertThat(right.childParentSpanId()).isEqualTo(right.stageSpanId());
                assertThat(left.childSpanId())
                        .isNotNull()
                        .isNotEqualTo(left.stageSpanId())
                        .isNotEqualTo(outerSpanId);
                assertThat(right.childSpanId())
                        .isNotNull()
                        .isNotEqualTo(right.stageSpanId())
                        .isNotEqualTo(left.childSpanId());

                assertThat(appender.list).anySatisfy(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                    assertThat(event.getFormattedMessage())
                            .contains("span=spine.fhir.stage")
                            .contains("outcome=ok")
                            .contains("stage=parallel-trace");
                    assertThat(event.getMDCPropertyMap())
                            .containsEntry("traceId", outerTraceId)
                            .containsEntry("spanId", left.stageSpanId());
                });
            } finally {
                outerSpan.end();
                MDC.clear();
            }

            // Stage invoked without an outer span must not leave stale MDC on caller thread.
            fixture.callScope().runSingle("standalone-stage", () -> MDC.get("traceId"));
            assertThat(MDC.get("traceId")).isNull();
            assertThat(MDC.get("spanId")).isNull();
            assertThat(fixture.registry().getCurrentObservation()).isNull();
        } finally {
            MDC.clear();
            handlerLogger.detachAppender(appender);
            handlerLogger.setLevel(previousLevel);
        }
    }

    @Test
    void recordsErrorOutcomeOnStageObservationForUnauthorizedGenericAndTimeoutFailures() {
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(SpineTimingObservationHandler.class);
        @Nullable Level previousLevel = handlerLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        handlerLogger.setLevel(Level.DEBUG);
        MDC.clear();

        try {
            TracingFixture fixture = createTracingFixture(Duration.ofMillis(120));

            assertThatThrownBy(() -> fixture.callScope().runSingle("auth-fail", () -> {
                        throw new FhirUnauthorizedException("secret-token-value");
                    }))
                    .isInstanceOf(FhirUnauthorizedException.class);

            assertThatThrownBy(() -> fixture.callScope().runSingle("generic-fail", () -> {
                        throw new RuntimeException("sensitive-upstream-body");
                    }))
                    .isInstanceOf(FhirDataUnavailableException.class);

            assertThatThrownBy(() -> fixture.callScope().runSingle("timeout-fail", () -> {
                        try {
                            Thread.sleep(2_000);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                        return "late";
                    }))
                    .isInstanceOf(FhirDataUnavailableException.class);

            List<String> warnMessages = appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(warnMessages)
                    .anyMatch(msg -> msg.contains("span=spine.fhir.stage")
                            && msg.contains("outcome=error")
                            && msg.contains("stage=auth-fail")
                            && msg.contains("error=FhirUnauthorizedException"))
                    .anyMatch(msg -> msg.contains("span=spine.fhir.stage")
                            && msg.contains("outcome=error")
                            && msg.contains("stage=generic-fail")
                            && msg.contains("error=FhirDataUnavailableException"))
                    .anyMatch(msg -> msg.contains("span=spine.fhir.stage")
                            && msg.contains("outcome=error")
                            && msg.contains("stage=timeout-fail")
                            && msg.contains("error=FhirDataUnavailableException"))
                    .noneMatch(msg -> msg.contains("secret-token-value") || msg.contains("sensitive-upstream-body"));
        } finally {
            MDC.clear();
            handlerLogger.detachAppender(appender);
            handlerLogger.setLevel(previousLevel);
        }
    }

    @Test
    void doesNotPropagateSecurityContextHolderIntoVirtualThreads() {
        TestMdcTracer testTracer = new TestMdcTracer();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new DefaultTracingObservationHandler(testTracer));

        ContextRegistry contextRegistry = new ContextRegistry();
        contextRegistry.registerThreadLocalAccessor(new ObservationThreadLocalAccessor(registry));
        contextRegistry.registerThreadLocalAccessor(new ObservationAwareSpanThreadLocalAccessor(registry, testTracer));
        contextRegistry.registerThreadLocalAccessor(new SecurityContextHolderThreadLocalAccessor());
        ContextSnapshotFactory allowlistedFactory = ContextSnapshotFactory.builder()
                .contextRegistry(contextRegistry)
                .captureKeyPredicate(FhirCallScope.PROPAGATED_CONTEXT_KEYS::contains)
                .build();
        FhirCallScope callScope = new FhirCallScope(
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), Duration.ofSeconds(2)),
                registry,
                allowlistedFactory);

        Authentication callerAuth =
                UsernamePasswordAuthenticationToken.authenticated("patient-subject", "n/a", List.of());
        SecurityContext callerContext = new SecurityContextImpl(callerAuth);
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(callerContext);
        try {
            record SubtaskSecurityState(
                    @Nullable Authentication auth, @Nullable String traceId) {}

            SubtaskSecurityState observed = callScope.runSingle("security-check", () -> {
                Authentication subtaskAuth = SecurityContextHolder.getContext().getAuthentication();
                return new SubtaskSecurityState(subtaskAuth, MDC.get("traceId"));
            });

            assertThat(observed.auth()).isNull();
            assertThat(observed.traceId()).isNotNull().matches("[0-9a-f]{32}");
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(callerAuth);
        } finally {
            SecurityContextHolder.setContext(previous);
            MDC.clear();
        }
    }

    private static FhirCallScope createScope(Duration socketTimeout) {
        return new FhirCallScope(
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout));
    }

    private static TracingFixture createTracingFixture(Duration socketTimeout) {
        TestMdcTracer testTracer = new TestMdcTracer();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig()
                .observationHandler(new SpineTimingObservationHandler())
                .observationHandler(new DefaultTracingObservationHandler(testTracer));
        ContextRegistry contextRegistry = new ContextRegistry();
        contextRegistry.registerThreadLocalAccessor(new ObservationThreadLocalAccessor(registry));
        contextRegistry.registerThreadLocalAccessor(new ObservationAwareSpanThreadLocalAccessor(registry, testTracer));
        ContextSnapshotFactory snapshotFactory = ContextSnapshotFactory.builder()
                .contextRegistry(contextRegistry)
                .build();
        FhirCallScope callScope = new FhirCallScope(
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout),
                registry,
                snapshotFactory);
        return new TracingFixture(testTracer, registry, callScope);
    }

    private record TracingFixture(TestMdcTracer tracer, ObservationRegistry registry, FhirCallScope callScope) {}

    /**
     * Isolated in-memory {@link Tracer} syncing {@code traceId}/{@code spanId} into SLF4J MDC
     * without touching OpenTelemetry's global {@code ContextStorage} singleton in unit tests.
     */
    private static final class TestMdcTracer implements Tracer, CurrentTraceContext {

        private static final ThreadLocal<@Nullable TraceContext> CURRENT_CONTEXT = new ThreadLocal<>();

        private final AtomicLong traceSequence = new AtomicLong(1);
        private final AtomicLong spanSequence = new AtomicLong(1);

        @Override
        public Span nextSpan() {
            return nextSpan(currentSpan());
        }

        @Override
        public Span nextSpan(@Nullable Span parent) {
            return createSpan(parent != null ? parent.context() : null);
        }

        @Override
        public SpanInScope withSpan(@Nullable Span span) {
            Scope scope = maybeScope(span != null ? span.context() : null);
            return scope::close;
        }

        @Override
        public ScopedSpan startScopedSpan(String name) {
            throw new UnsupportedOperationException("Not needed in test");
        }

        @Override
        public Span.Builder spanBuilder() {
            return new TestSpanBuilder(this);
        }

        @Override
        public TraceContext.Builder traceContextBuilder() {
            return TraceContext.Builder.NOOP;
        }

        @Override
        public CurrentTraceContext currentTraceContext() {
            return this;
        }

        @Override
        public SpanCustomizer currentSpanCustomizer() {
            return SpanCustomizer.NOOP;
        }

        @Override
        public @Nullable Span currentSpan() {
            TraceContext ctx = CURRENT_CONTEXT.get();
            return ctx != null ? new TestSpan(ctx) : null;
        }

        @Override
        public @Nullable TraceContext context() {
            return CURRENT_CONTEXT.get();
        }

        @Override
        public Scope newScope(@Nullable TraceContext context) {
            @Nullable TraceContext previousContext = CURRENT_CONTEXT.get();
            @Nullable String previousTraceId = MDC.get("traceId");
            @Nullable String previousSpanId = MDC.get("spanId");
            if (context == null) {
                CURRENT_CONTEXT.remove();
                MDC.remove("traceId");
                MDC.remove("spanId");
            } else {
                CURRENT_CONTEXT.set(context);
                MDC.put("traceId", context.traceId());
                MDC.put("spanId", context.spanId());
            }
            return () -> {
                if (previousContext == null) {
                    CURRENT_CONTEXT.remove();
                } else {
                    CURRENT_CONTEXT.set(previousContext);
                }
                restoreMdc("traceId", previousTraceId);
                restoreMdc("spanId", previousSpanId);
            };
        }

        @Override
        public Scope maybeScope(@Nullable TraceContext context) {
            return newScope(context);
        }

        @Override
        public <C> Callable<C> wrap(Callable<C> task) {
            return task;
        }

        @Override
        public Runnable wrap(Runnable task) {
            return task;
        }

        @Override
        public Executor wrap(Executor delegate) {
            return delegate;
        }

        @Override
        public ExecutorService wrap(ExecutorService delegate) {
            return delegate;
        }

        @Override
        public Map<String, String> getAllBaggage() {
            return Map.of();
        }

        @Override
        public Baggage getBaggage(String name) {
            return Baggage.NOOP;
        }

        @Override
        public Baggage getBaggage(TraceContext traceContext, String name) {
            return Baggage.NOOP;
        }

        @Override
        public Baggage createBaggage(String name) {
            return Baggage.NOOP;
        }

        @Override
        public Baggage createBaggage(String name, String value) {
            return Baggage.NOOP;
        }

        private Span createSpan(@Nullable TraceContext parent) {
            String traceId = parent != null ? parent.traceId() : formatHex32(traceSequence.getAndIncrement());
            String parentId = parent != null ? parent.spanId() : "";
            String spanId = formatHex16(spanSequence.getAndIncrement());
            return new TestSpan(new TestTraceContext(traceId, parentId, spanId));
        }

        private static String formatHex32(long value) {
            return "%032x".formatted(value);
        }

        private static String formatHex16(long value) {
            return "%016x".formatted(value);
        }

        private static void restoreMdc(String key, @Nullable String previousValue) {
            if (previousValue == null) {
                MDC.remove(key);
            } else {
                MDC.put(key, previousValue);
            }
        }
    }

    private record TestTraceContext(String traceId, String parentId, String spanId) implements TraceContext {
        @Override
        public Boolean sampled() {
            return Boolean.TRUE;
        }
    }

    private record TestSpan(TraceContext context) implements Span {

        @Override
        public boolean isNoop() {
            return false;
        }

        @Override
        public TraceContext context() {
            return context;
        }

        @Override
        public Span start() {
            return this;
        }

        @Override
        public Span name(String name) {
            return this;
        }

        @Override
        public Span event(String value) {
            return this;
        }

        @Override
        public Span event(String value, long time, TimeUnit timeUnit) {
            return this;
        }

        @Override
        public Span tag(String key, String value) {
            return this;
        }

        @Override
        public Span error(Throwable throwable) {
            return this;
        }

        @Override
        public void end() {}

        @Override
        public void end(long time, TimeUnit timeUnit) {}

        @Override
        public void abandon() {}

        @Override
        public Span remoteServiceName(String remoteServiceName) {
            return this;
        }

        @Override
        public Span remoteIpAndPort(String ip, int port) {
            return this;
        }
    }

    private static final class TestSpanBuilder implements Span.Builder {

        private final TestMdcTracer tracer;
        private @Nullable TraceContext parent;
        private boolean noParent;

        private TestSpanBuilder(TestMdcTracer tracer) {
            this.tracer = tracer;
        }

        @Override
        public Span.Builder setParent(TraceContext context) {
            this.parent = context;
            this.noParent = false;
            return this;
        }

        @Override
        public Span.Builder setNoParent() {
            this.parent = null;
            this.noParent = true;
            return this;
        }

        @Override
        public Span.Builder name(String name) {
            return this;
        }

        @Override
        public Span.Builder event(String value) {
            return this;
        }

        @Override
        public Span.Builder tag(String key, String value) {
            return this;
        }

        @Override
        public Span.Builder error(Throwable throwable) {
            return this;
        }

        @Override
        public Span.Builder kind(Span.Kind spanKind) {
            return this;
        }

        @Override
        public Span.Builder remoteServiceName(String remoteServiceName) {
            return this;
        }

        @Override
        public Span.Builder remoteIpAndPort(String ip, int port) {
            return this;
        }

        @Override
        public Span.Builder startTimestamp(long startTimestamp, TimeUnit unit) {
            return this;
        }

        @Override
        public Span start() {
            TraceContext resolvedParent = noParent ? null : (parent != null ? parent : tracer.context());
            return tracer.createSpan(resolvedParent);
        }
    }
}
