# observability-and-tracing Specification

## Purpose

Provides request-correlated OpenTelemetry `traceId`/`spanId` logging in Logback MDC, PHI-safe AOP timing observations for domain services and FHIR gateways, and tracing context propagation across `FhirCallScope` virtual threads without requiring an external collector.

## Requirements

### Requirement: OpenTelemetry Trace Correlation in Logback MDC Without External Collector
The application SHALL emit OpenTelemetry `traceId` and `spanId` values into Logback MDC for incoming HTTP requests with default sampling probability `1.0` (overridable via `SPINE_TRACING_SAMPLING_PROBABILITY`). Startup and request handling SHALL succeed with zero OTLP connection errors when no external collector is configured, and Actuator web exposure SHALL remain limited to `health`.

#### Scenario: Authenticated HTTP request logs share trace and span identifiers
- **WHEN** an authenticated patient requests a dashboard endpoint
- **THEN** log lines emitted on the request thread share a non-blank 32-character hexadecimal `traceId` and carry a non-blank 16-character hexadecimal `spanId`

#### Scenario: Startup and requests succeed without an OTLP collector
- **WHEN** the application starts and serves HTTP requests with no OTLP collector listening on the host or network
- **THEN** startup completes normally, requests return their normal HTTP responses, and no OTLP export connection errors are logged

#### Scenario: Actuator endpoint exposure stays minimal
- **WHEN** Actuator web endpoints are queried
- **THEN** `GET /actuator/health` remains accessible while tracing/metrics endpoints are not exposed over HTTP

### Requirement: Aspect-Oriented `@Observed` Timing and PHI-Safe Logging
The application SHALL intercept `@Observed` methods on Spring-managed domain services and FHIR gateways and log `spine.*` observations via a PHI-safe handler. On completion, it SHALL log `span`, `durationMs`, `outcome` (`ok` or `error`), allowlisted low-cardinality tags, and exception simple class name on failure (`DEBUG` for `ok`, `WARN` for `error`), never logging high-cardinality tags, arguments, return values, tokens, patient identifiers, or raw exception messages.

#### Scenario: Nested observed service and gateway calls emit distinct child spans
- **WHEN** an observed domain service method invokes an observed FHIR gateway method through Spring proxies during an HTTP request
- **THEN** the timing handler logs separate `spine.*` entries for each method with distinct child `spanId` values sharing the HTTP request's `traceId`

#### Scenario: Failing observed method logs error outcome without PHI or raw message
- **WHEN** an observed method throws an exception carrying sensitive text in its message
- **THEN** the timing handler logs at `WARN` level with `outcome=error`, `durationMs`, and the exception's simple class name, omitting the raw exception message, method arguments, and return values

#### Scenario: Non-spine observations are ignored by the timing handler
- **WHEN** an observation whose name does not start with `spine.` starts and stops
- **THEN** the spine timing handler does not claim the context or emit a timing log line

### Requirement: Virtual-Thread Tracing Context Propagation and Stage Spans in `FhirCallScope`
`FhirCallScope#run` SHALL wrap each stage in a `spine.fhir.stage` observation tagged with low-cardinality `stage=<stageName>`, capture the active tracing/MDC context snapshot inside that stage scope, and attach it to every virtual thread forked by the stage. Existing timeout, fail-fast HTTP `401` sibling cancellation, exception propagation/wrapping, interrupt restoration, explicit `FhirCallContext` routing, and 1-arg constructor compatibility SHALL remain intact.

#### Scenario: Parallel subtasks inherit caller trace ID and stage parent span
- **WHEN** `FhirCallScope#run` forks parallel virtual-thread subtasks under an active request trace
- **THEN** logs emitted inside each subtask carry the caller's `traceId`, run under the `spine.fhir.stage` parent span (tagged with `stage=<stageName>`), and any observed gateway call inside a subtask creates a nested child span under that same `traceId`

#### Scenario: Stage failures record error outcome while preserving cancellation and wrapping
- **WHEN** a subtask fails with HTTP `401`, throws a generic runtime error, or exceeds the stage socket timeout
- **THEN** `FhirCallScope#run` cancels in-flight siblings, propagates `FhirUnauthorizedException` unwrapped (or wraps generic errors/timeouts in `FhirDataUnavailableException`), and records `outcome=error` on the `spine.fhir.stage` observation

#### Scenario: Subtask thread-local MDC does not leak after stage exit
- **WHEN** a `FhirCallScope#run` stage finishes and the caller or subsequent work runs after exiting the scope
- **THEN** no stale `spine.fhir.stage` observation scope or subtask MDC keys remain active on the caller thread

### Requirement: Uniform Observation Timing Replacing Manual Stopwatches
Domain orchestration services (`OutpatientCareService`, `PhysicalTherapyService`, `PainVisitService`, `PainProcedureService`, `PainMedicationService`) and FHIR gateways (`HapiFhirOutpatientGateway`, `HapiFhirPatientGateway`) SHALL use `@Observed` and `FhirCallScope` stage observations instead of manual `System.nanoTime()` stopwatches, while preserving existing non-PHI structural count and HTTP-status diagnostics.

#### Scenario: Observed service and gateway methods operate without manual nanoTime timers
- **WHEN** the instrumented domain services and FHIR gateways execute
- **THEN** timing is recorded by `@Observed` and `FhirCallScope` stage observations without manual `System.nanoTime()` stopwatches in those classes, while non-PHI count, data-source, and HTTP-status log fields continue to be emitted
