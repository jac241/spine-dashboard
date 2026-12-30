package edu.jefferson.spine.observability;

/**
 * Redacted exception wrapper passed to Micrometer tracing handlers so OpenTelemetry spans record
 * error status and exception simple class name only — never raw messages, upstream
 * {@code OperationOutcome} diagnostics, bearer tokens, PHI, or nested cause stack traces.
 *
 * <p><strong>Data Provenance:</strong> Derived solely from {@code original.getClass()} in memory;
 * never retains references to the original {@link Throwable}, its message, or its cause chain.
 */
final class RedactedSpanException extends RuntimeException {

    RedactedSpanException(Throwable original) {
        super(ObservationMdcSupport.simpleErrorType(original), null, false, false);
    }
}
