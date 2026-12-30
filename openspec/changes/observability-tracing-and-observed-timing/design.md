# Design

## Context

See [proposal.md](proposal.md) for motivation and scope.

The application runs on Spring Boot `4.2.1` and Java `27` with `--enable-preview` (JEP 533 `StructuredTaskScope`). `spring-boot-starter-actuator` is already on the classpath with only `/actuator/health` exposed (`management.endpoints.web.exposure.include=health`), and `FhirCallScope` already isolates outbound FHIR R4 fan-out onto JDK 27 virtual threads with explicit `FhirCallContext` routing (never reading thread-local `SecurityContextHolder`).

Constraints shaping this design (per `AGENTS.md` and `openspec/config.yaml`):
- Every package under `edu.jefferson.spine` must declare `@org.jspecify.annotations.NullMarked` in `package-info.java` and use `org.jspecify.annotations.Nullable` exclusively under Error Prone + NullAway (`JSpecifyMode=true`).
- Logs, spans, and tags must never carry PHI, OAuth tokens, secrets, patient IDs, MRNs, names, method arguments, return values, or raw exception messages.
- Existing `FhirCallScope(FhirProperties)` callers/tests must remain compatible when adding `ObservationRegistry` DI.
- Runtime observability settings (`application.properties` / `application-dev.properties`) stay orthogonal to `spine.demo.enabled`.

## Goals / Non-Goals

**Goals:**
- Uniform, request-correlated `traceId`/`spanId` Logback MDC output across HTTP requests, domain services, `FhirCallScope` virtual threads, and FHIR gateways.
- Zero external infrastructure required for local dev, tests, or stakeholder demos (no OTLP collector running by default).
- PHI-safe timing logs emitted from a single `ObservationHandler` rather than duplicated `System.nanoTime()` stopwatches across 7 classes.
- Full preservation of `FhirCallScope` timeout, HTTP `401` fail-fast cancellation, exception wrapping, and interrupt restoration semantics.

**Non-Goals:**
- Shipping a tracing backend (Tempo/Jaeger/Grafana) in `compose.yaml` or exposing Prometheus/OTLP/tracing Actuator endpoints over HTTP.
- Propagating `SecurityContextHolder` into virtual threads (`FhirCallContext` remains passed explicitly).
- Instrumenting `DemoFhirSeeder` startup seeding or adding database migrations.

## Decisions

### 1. Spring Boot 4 Modular Observability Starters and Quiet OTLP Defaults
- Add `spring-boot-starter-aspectj` (Spring Boot 4's replacement for the legacy `spring-boot-starter-aop`) to enable Spring AOP proxying for `@Observed`.
- Add `spring-boot-starter-opentelemetry` to provide OpenTelemetry tracing, the Micrometer-to-OTel bridge, and automatic `traceId`/`spanId` population in Logback MDC.
- Configure `management.tracing.sampling.probability=${SPINE_TRACING_SAMPLING_PROBABILITY:1.0}` in `application.properties` (100% sampling fits low-traffic internal demos and local debugging while remaining env-overridable for higher traffic).
- Keep OTLP export inactive by default (`management.otlp.tracing.export.enabled=false` or leaving/disabling the Boot 4.2.1 auto-configured exporter properties explicitly — confirm exact property keys during implementation so zero warnings or connection errors occur when no collector listens on `localhost:4318`). Keep `management.endpoints.web.exposure.include=health` unchanged.
- **Alternative considered:** Adding `micrometer-tracing-bridge-otel` + `opentelemetry-sdk` manually. Rejected because Spring Boot 4 provides the unified `spring-boot-starter-opentelemetry` starter.

### 2. New `edu.jefferson.spine.observability` Package (`ObservabilityConfig` & `SpineTimingObservationHandler`)
- Create `package-info.java` annotated with `@NullMarked` (enforced by `ArchitectureRulesTest`).
- `ObservabilityConfig` registers `@Bean ObservedAspect observedAspect(ObservationRegistry observationRegistry)`. Spring Boot intentionally does not auto-register `ObservedAspect` to avoid unwanted AOP proxying overhead.
- `SpineTimingObservationHandler` implements `ObservationHandler<Observation.Context>` and is registered as a Spring `@Component` (auto-attached to `ObservationRegistry` by Spring Boot 4):
  - `supportsContext(Observation.Context context)`: returns `true` only when `context.getName() != null && context.getName().startsWith("spine.")`.
  - `onStart(Observation.Context context)`: stores `System.nanoTime()` in the context via a private key (e.g., `START_NANOS_KEY`).
  - `onStop(Observation.Context context)`: reads `START_NANOS_KEY` and `context.getError()` with inline null checks for NullAway, computes `durationMs`, filters `context.getLowCardinalityKeyValues()` through an explicit allowlist (e.g., `stage`), and logs:
    - `DEBUG` on success: `span={}, durationMs={}, outcome=ok` (plus allowlisted tags when present).
    - `WARN` on error: `span={}, durationMs={}, outcome=error, error={}` using `error.getClass().getSimpleName()` only (never `error.getMessage()`).
  - Never reads `context.getHighCardinalityKeyValues()`.
- **Alternative considered:** Built-in `ObservationTextPublisher` or `CustomizableTraceInterceptor`. Rejected because `ObservationTextPublisher` dumps all key-values (risking high-cardinality or future PHI leakage) and `CustomizableTraceInterceptor` risks logging arguments/return values.

### 3. `FhirCallScope#run` Stage Span and Virtual-Thread Context Propagation
- Cache `private static final ContextSnapshotFactory CONTEXT_SNAPSHOT_FACTORY = ContextSnapshotFactory.builder().build();` on `FhirCallScope`.
- Keep constructor compatibility:
  - Preserve `public FhirCallScope(FhirProperties fhirProperties)` delegating to `this(fhirProperties, ObservationRegistry.NOOP)`.
  - Annotate `@Autowired public FhirCallScope(FhirProperties fhirProperties, ObservationRegistry observationRegistry)` as the primary DI constructor.
- Inside `run(String stageName, ScopedOperation<T> operation)`:
  1. Create and start the stage observation:
     `Observation observation = Observation.createNotStarted("spine.fhir.stage", observationRegistry).lowCardinalityKeyValue("stage", stageName).start();`
  2. Enter `try (Observation.Scope observationScope = observation.openScope())`.
  3. **Critical ordering:** Capture `ContextSnapshot snapshot = CONTEXT_SNAPSHOT_FACTORY.captureAll();` **inside** `observation.openScope()` so forked virtual threads inherit the `spine.fhir.stage` span as their parent (not just the outer service span) along with Logback MDC.
  4. Build virtual-thread factories:
     ```java
     ThreadFactory virtualThreads = Thread.ofVirtual().name("fhir-" + stageName + "-", 0).factory();
     ThreadFactory propagatingFactory = runnable -> virtualThreads.newThread(snapshot.wrap(runnable));
     ```
  5. Open the JDK 27 scope with `cfg.withName("fhir-" + stageName).withTimeout(fhirProperties.socketTimeout()).withThreadFactory(propagatingFactory)`.
  6. On any thrown `RuntimeException` (including `FhirUnauthorizedException`, `IllegalStateException`, `FhirDataUnavailableException`), call `observation.error(ex)` before rethrowing, and always call `observation.stop()` in `finally` (with `observationScope.close()` happening before `observation.stop()` via try-with-resources nesting).
- `runSingle(stageName, call)` delegates directly to `run(...)`, so every single and parallel FHIR stage gets propagation and a stage span automatically with zero caller changes in `FhirAppointmentLoader`, `PainProcedureService`, or `PainMedicationService`.
- **Alternative considered:** Wrapping each `scope.fork(...)` lambda at every call site. Rejected because centralizing in `FhirCallScope#run` prevents missed sites and avoids caller churn.

### 4. `@Observed` Naming Convention and Proxy Self-Invocation Handling
- Use consistent low-cardinality `spine.<area>.<action>` names:
  - Services:
    - `OutpatientCareService#loadSchedule` -> `spine.outpatient.load-schedule`
    - `PhysicalTherapyService#loadSummary` -> `spine.physical-therapy.load-summary`
    - `PhysicalTherapyService#loadUpcoming` -> `spine.physical-therapy.load-upcoming`
    - `PhysicalTherapyService#loadHistory` -> `spine.physical-therapy.load-history`
    - `PainVisitService#loadVisits` -> `spine.pain-management.load-visits`
    - `PainVisitService#loadSummary` -> `spine.pain-management.load-summary`
    - `PainProcedureService#loadProcedures` -> `spine.pain-management.load-procedures`
    - `PainMedicationService#loadMedications` -> `spine.pain-management.load-medications`
  - Gateways:
    - `HapiFhirPatientGateway#fetchPatient` -> `spine.fhir.fetch-patient`
    - `HapiFhirOutpatientGateway#fetchAppointments` -> `spine.fhir.fetch-appointments`
    - `HapiFhirOutpatientGateway#fetchPractitioner` -> `spine.fhir.fetch-practitioner`
    - `HapiFhirOutpatientGateway#fetchPractitionerRoles` -> `spine.fhir.fetch-practitioner-roles`
    - `HapiFhirOutpatientGateway#fetchLocation` -> `spine.fhir.fetch-location`
    - `HapiFhirOutpatientGateway#fetchServiceRequests` -> `spine.fhir.fetch-service-requests`
    - `HapiFhirOutpatientGateway#fetchProcedures` -> `spine.fhir.fetch-procedures`
    - `HapiFhirOutpatientGateway#fetchMedicationRequests` -> `spine.fhir.fetch-medication-requests`
- **Spring AOP self-invocation handling:**
  - `FhirOutpatientGateway` defines a 4-arg `default fetchAppointments(...)` that calls `this.fetchAppointments(5-arg)`. When a caller invokes the 4-arg overload through the Spring proxy, calling `this.fetchAppointments(5-arg)` bypasses the proxy! Therefore, `HapiFhirOutpatientGateway` MUST explicitly override the 4-arg `fetchAppointments(...)` with `@Observed(name = "spine.fhir.fetch-appointments")` (or delegate cleanly so both 4-arg and 5-arg entry points are intercepted when invoked through the proxy, without double-wrapping).
  - Similarly, check whether `PainVisitService#loadSummary` calls `this.loadVisits(...)`: if it does, only the entry point invoked by the caller (`loadSummary`) is intercepted by AOP; do not expect a nested `loadVisits` span from self-invocation (and document that clearly).
- Remove manual `System.nanoTime()` variables and `elapsedMs(...)` helpers from the 7 classes while keeping their existing non-PHI structural count, `dataSource`, and HTTP-status `log.debug`/`log.warn` lines.

### 5. Dev Log Visibility and Console Pattern
- Verify Spring Boot 4's default Logback console pattern automatically renders `[spine-dashboard,<traceId>,<spanId>]` when `spring-boot-starter-opentelemetry` is present (avoiding custom `logback-spring.xml` unless needed).
- Add `logging.level.edu.jefferson.spine.observability=DEBUG` in `src/main/resources/application-dev.properties` so timing logs show up automatically during local dev without spamming default `prod` `INFO` logs.

## Risks / Trade-offs

- **[Risk] Spring Boot 4.2.1 OTLP auto-configuration attempts to push to `localhost:4318` when no collector runs** → Explicitly disable OTLP trace/metric/log export properties in `application.properties` (verified during implementation via startup/request log assertions in `ObservabilityTracingIntegrationTest`).
- **[Risk] Spring AOP self-invocation silently skips `@Observed` on overloaded/delegated methods** → Override and annotate the 4-arg `fetchAppointments(...)` in `HapiFhirOutpatientGateway` directly (without double-annotating a self-call target unless calling via proxy), and verify in `ObservabilityTracingIntegrationTest` that both 4-arg and 5-arg appointment calls emit spans.
- **[Risk] Capturing `ContextSnapshot` outside `observation.openScope()` links forked gateway spans to the outer service span instead of `spine.fhir.stage`** → Capture strictly inside `observation.openScope()` and assert the parent-child span relationship in `FhirCallScopeTest` / `ObservabilityTracingIntegrationTest`.
- **[Risk] JDK 27 `--enable-preview` + `ObservedAspect` + NullAway interactions** → `ObservedAspect` uses standard Spring AOP and requires no custom `@Around` advice returning `@Nullable Object` in our code; verify compilation under Error Prone + NullAway (`JSpecifyMode=true`), ArchUnit, and Javadoc doclint during `./mvnw verify`.
- **[Risk] Slight overhead from `ContextSnapshotFactory.captureAll()` per FHIR stage** → Negligible relative to network I/O and tailored to a low-concurrency internal demo; `ObservationRegistry.NOOP` remains zero-overhead in unit tests using the 1-arg `FhirCallScope` constructor.
