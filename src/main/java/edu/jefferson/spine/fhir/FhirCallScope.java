package edu.jefferson.spine.fhir;

import edu.jefferson.spine.config.FhirProperties;
import io.micrometer.context.ContextSnapshot;
import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import io.micrometer.tracing.contextpropagation.ObservationAwareSpanThreadLocalAccessor;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.ThreadFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Runs timeout-bounded outbound FHIR R4 stages inside JDK 27 {@link StructuredTaskScope} (JEP 533)
 * with fail-fast HTTP {@code 401} sibling cancellation, uniform error translation, a
 * {@code spine.fhir.stage} Micrometer observation, and virtual-thread tracing/MDC context
 * propagation.
 *
 * <p><strong>Data Provenance:</strong> Executes caller-supplied outbound FHIR R4 operations (live
 * Epic FHIR R4 or the loopback HAPI FHIR R4 demo server, routed per subtask via explicit
 * {@link FhirCallContext}). Owns no database state and persists no clinical data locally.
 */
@Component
public class FhirCallScope {

    private static final Logger log = LoggerFactory.getLogger(FhirCallScope.class);
    static final Set<Object> PROPAGATED_CONTEXT_KEYS =
            Set.of(ObservationThreadLocalAccessor.KEY, ObservationAwareSpanThreadLocalAccessor.KEY);
    private static final ContextSnapshotFactory CONTEXT_SNAPSHOT_FACTORY = ContextSnapshotFactory.builder()
            .captureKeyPredicate(PROPAGATED_CONTEXT_KEYS::contains)
            .build();

    private final FhirProperties fhirProperties;
    private final ObservationRegistry observationRegistry;
    private final ContextSnapshotFactory contextSnapshotFactory;

    /**
     * Creates a FHIR call scope runner backed by the application's {@link ObservationRegistry}.
     *
     * @param fhirProperties FHIR client configuration providing the per-stage socket timeout
     * @param observationRegistry Micrometer registry recording {@code spine.fhir.stage} spans
     */
    @Autowired
    public FhirCallScope(FhirProperties fhirProperties, ObservationRegistry observationRegistry) {
        this(fhirProperties, observationRegistry, CONTEXT_SNAPSHOT_FACTORY);
    }

    /**
     * Compatibility constructor using {@link ObservationRegistry#NOOP} for callers and unit tests
     * that do not wire observability infrastructure.
     *
     * @param fhirProperties FHIR client configuration providing the per-stage socket timeout
     */
    public FhirCallScope(FhirProperties fhirProperties) {
        this(fhirProperties, ObservationRegistry.NOOP, CONTEXT_SNAPSHOT_FACTORY);
    }

    FhirCallScope(
            FhirProperties fhirProperties,
            ObservationRegistry observationRegistry,
            ContextSnapshotFactory contextSnapshotFactory) {
        this.fhirProperties = fhirProperties;
        this.observationRegistry = observationRegistry;
        this.contextSnapshotFactory = contextSnapshotFactory;
    }

    /**
     * Callback executing one or more forked subtasks inside an open {@link StructuredTaskScope}.
     *
     * @param <T> result type produced after joining the scope
     */
    @FunctionalInterface
    public interface ScopedOperation<T> {

        /**
         * Forks subtasks against {@code scope}, calls {@link StructuredTaskScope#join()}, and
         * returns the aggregated result.
         *
         * <p><strong>Preconditions:</strong> Subtasks must receive an explicit
         * {@link FhirCallContext} rather than reading thread-local {@code SecurityContextHolder}.
         *
         * @param scope open timeout-bounded {@link StructuredTaskScope}
         * @return aggregated stage result
         * @throws InterruptedException if the calling thread is interrupted while joining subtasks
         */
        T execute(StructuredTaskScope<Object, Void, RuntimeException> scope) throws InterruptedException;
    }

    /**
     * Executes a multi-subtask FHIR stage inside a timeout-bounded {@link StructuredTaskScope},
     * cancelling in-flight siblings immediately on the first failure. Wraps the stage in a
     * {@code spine.fhir.stage} observation tagged with low-cardinality {@code stage=<stageName>},
     * captures only allowlisted Micrometer observation and tracing context keys
     * ({@link ObservationThreadLocalAccessor#KEY} and
     * {@link ObservationAwareSpanThreadLocalAccessor#KEY}) inside that stage scope — never
     * {@code SecurityContextHolder} — and attaches the snapshot to every forked virtual thread.
     * The tracing bridge syncs {@code traceId}/{@code spanId} into SLF4J MDC automatically.
     *
     * <p><strong>Preconditions:</strong> {@code stageName} must be a stable, non-PHI identifier
     * safe for diagnostic logs, observation tags, and exception messages. Subtasks must accept
     * explicit {@link FhirCallContext} values instead of relying on thread-local security state
     * (never {@code SecurityContextHolder}).
     *
     * @param <T> result type produced by {@code operation}
     * @param stageName non-PHI stage label used in observation tags, thread names, debug logs, and
     *     wrapped exception messages
     * @param operation scoped callback that forks subtasks, joins, and collects results
     * @return stage result returned by {@code operation}
     * @throws FhirUnauthorizedException if any subtask fails with HTTP {@code 401} (cancelling
     *     in-flight sibling subtasks)
     * @throws IllegalStateException if any subtask throws {@link IllegalStateException} (for
     *     example, requesting {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=false})
     * @throws FhirDataUnavailableException if any subtask fails with another error, the stage
     *     exceeds {@link FhirProperties#socketTimeout()}, or the calling thread is interrupted
     */
    public <T> T run(String stageName, ScopedOperation<T> operation) {
        var joiner = StructuredTaskScope.Joiner.awaitAllSuccessfulOrThrow(ex -> switch (ex) {
            case FhirUnauthorizedException auth -> auth;
            case IllegalStateException illegalState -> illegalState;
            case FhirDataUnavailableException unavailable -> unavailable;
            default -> {
                log.debug("FHIR stage '{}' failed: {}", stageName, ex.getClass().getSimpleName());
                yield new FhirDataUnavailableException("FHIR stage '" + stageName + "' unavailable", ex);
            }
        });

        Observation observation = Observation.createNotStarted("spine.fhir.stage", observationRegistry)
                .lowCardinalityKeyValue("stage", stageName)
                .start();
        try (Observation.Scope ignored = observation.openScope()) {
            // Capture inside the stage scope so forked virtual threads inherit spine.fhir.stage as parent.
            ContextSnapshot snapshot = contextSnapshotFactory.captureAll();
            ThreadFactory virtualThreads =
                    Thread.ofVirtual().name("fhir-" + stageName + "-", 0).factory();
            ThreadFactory propagatingFactory = runnable -> virtualThreads.newThread(snapshot.wrap(runnable));
            try (var scope = StructuredTaskScope.open(
                    joiner,
                    cfg -> cfg.withName("fhir-" + stageName)
                            .withTimeout(fhirProperties.socketTimeout())
                            .withThreadFactory(propagatingFactory))) {
                return operation.execute(scope);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            FhirDataUnavailableException unavailable =
                    new FhirDataUnavailableException("Interrupted during FHIR stage '" + stageName + "'", ex);
            observation.error(unavailable);
            throw unavailable;
        } catch (RuntimeException | Error ex) {
            observation.error(ex);
            throw ex;
        } finally {
            observation.stop();
        }
    }

    /**
     * Convenience wrapper running a single outbound FHIR call inside a timeout-bounded
     * {@link StructuredTaskScope} with identical exception translation as
     * {@link #run(String, ScopedOperation)}.
     *
     * <p><strong>Preconditions:</strong> {@code stageName} must be a stable, non-PHI identifier
     * safe for diagnostic logs and exception messages. {@code call} must receive an explicit
     * {@link FhirCallContext} rather than reading thread-local security state.
     *
     * @param <T> result type returned by {@code call}
     * @param stageName non-PHI stage label used in debug logs and wrapped exception messages
     * @param call single outbound FHIR operation to execute
     * @return result returned by {@code call}
     * @throws FhirUnauthorizedException if {@code call} fails with HTTP {@code 401}
     * @throws IllegalStateException if {@code call} throws {@link IllegalStateException}
     * @throws FhirDataUnavailableException if {@code call} fails with another error, times out, or
     *     is interrupted
     */
    public <T> T runSingle(String stageName, Callable<T> call) {
        return run(stageName, scope -> {
            var subtask = scope.fork(call);
            scope.join();
            return subtask.get();
        });
    }
}
