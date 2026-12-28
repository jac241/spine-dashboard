package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.config.FhirProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FhirCallScope} verifying timeout-bounded {@code StructuredTaskScope}
 * execution, fail-fast HTTP {@code 401} sibling cancellation, exception propagation/wrapping, and
 * thread interruption restoration.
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

    private static FhirCallScope createScope(Duration socketTimeout) {
        return new FhirCallScope(
                new FhirProperties("https://fhir.example/R4", null, Duration.ofSeconds(2), socketTimeout));
    }
}
