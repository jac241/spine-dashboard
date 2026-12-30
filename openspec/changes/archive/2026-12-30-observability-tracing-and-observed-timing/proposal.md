# Proposal

## Why

Manual `System.nanoTime()` stopwatches are currently duplicated across 7 classes (`OutpatientCareService`, `PhysicalTherapyService`, `PainVisitService`, `PainProcedureService`, `PainMedicationService`, `HapiFhirOutpatientGateway`, and `HapiFhirPatientGateway`), and log lines have no request-level `traceId`/`spanId` correlation across HTTP requests, domain services, and `FhirCallScope` virtual threads. Introducing Spring Boot 4 OpenTelemetry tracing (Logback MDC correlation), Micrometer `@Observed` AOP instrumentation with a PHI-safe timing `ObservationHandler`, and virtual-thread context propagation plus stage spans in `FhirCallScope#run` replaces ad-hoc stopwatches with uniform, correlated, zero-PHI observability.

## What Changes

- Add `spring-boot-starter-aspectj` (Spring Boot 4's AOP starter) and `spring-boot-starter-opentelemetry` to `pom.xml`, configure `management.tracing.sampling.probability=${SPINE_TRACING_SAMPLING_PROBABILITY:1.0}`, keep OTLP export inactive by default (no external collector required and no OTLP connection errors), and keep `/actuator/health` as the only exposed Actuator endpoint.
- Add a new `@NullMarked` package `edu.jefferson.spine.observability` containing:
  - `ObservabilityConfig` registering `@Bean ObservedAspect` so `@Observed` methods on Spring beans are intercepted.
  - `SpineTimingObservationHandler`, an auto-registered `ObservationHandler<Observation.Context>` scoped to `spine.*` observations that logs strictly non-PHI timing output (`span`, `durationMs`, `outcome`, allowlisted low-cardinality tags, and exception simple class name on error).
- Enhance `FhirCallScope#run(String stageName, ScopedOperation<T> operation)` to:
  - Wrap each stage in a Micrometer `Observation` named `spine.fhir.stage` (low-cardinality tag `stage=<stageName>`) using an injected `ObservationRegistry`, while preserving the existing 1-arg `FhirCallScope(FhirProperties)` constructor (defaulting to `ObservationRegistry.NOOP`) and annotating the 2-arg DI constructor with `@Autowired`.
  - Capture a Micrometer `ContextSnapshot` inside the active stage observation scope on the caller thread and pass a context-propagating virtual-thread `ThreadFactory` via JDK 27 `StructuredTaskScope.Configuration#withThreadFactory(...)` (alongside `withName("fhir-" + stageName)`), propagating `Observation`, OpenTelemetry `Context`, and Logback MDC into every forked subtask with zero caller changes in `FhirAppointmentLoader` or services while keeping `FhirCallContext` passed explicitly (never relying on `SecurityContextHolder` thread-locals).
- Annotate key domain service methods (`OutpatientCareService#loadSchedule`, `PhysicalTherapyService#loadSummary`/`#loadUpcoming`/`#loadHistory`, `PainVisitService#loadVisits`/`#loadSummary`, `PainProcedureService#loadProcedures`, `PainMedicationService#loadMedications`) and FHIR gateway methods (`HapiFhirOutpatientGateway`'s 7 operations and `HapiFhirPatientGateway#fetchPatient`) with `@Observed(name = "spine.*")`, removing redundant manual `System.nanoTime()` stopwatches while retaining existing non-PHI structural count and HTTP-status diagnostic logs.
- Add unit and Spring integration tests verifying MDC `traceId`/`spanId` correlation across HTTP requests, services, `FhirCallScope` virtual threads, and gateways; nested child spans; PHI-safe log formatting; `ObservedAspect` interception; and clean startup/requests without an external OTLP collector.

## Capabilities

### New Capabilities
- `observability-and-tracing`: Correlated OpenTelemetry `traceId`/`spanId` Logback MDC logging, AOP `@Observed` method timing via a PHI-safe `ObservationHandler`, and `FhirCallScope` virtual-thread tracing context propagation with stage spans.

### Modified Capabilities

_(none)_

## Impact

- **Build & configuration:** `pom.xml`, `src/main/resources/application.properties`, `src/main/resources/application-dev.properties`.
- **New package (`edu.jefferson.spine.observability`):** `package-info.java` (`@NullMarked`), `ObservabilityConfig`, `SpineTimingObservationHandler`.
- **FHIR infrastructure (`edu.jefferson.spine.fhir`):** Updated `FhirCallScope`, `HapiFhirOutpatientGateway`, and `HapiFhirPatientGateway`.
- **Domain services:** Updated `OutpatientCareService`, `PhysicalTherapyService`, `PainVisitService`, `PainProcedureService`, and `PainMedicationService`.
- **Tests:** New `SpineTimingObservationHandlerTest`, expanded `FhirCallScopeTest`, and new `ObservabilityTracingIntegrationTest`.
- **Database:** Zero Flyway migrations and zero schema changes.
- **Out of scope:** Running an external OTLP collector or tracing UI (Grafana/Tempo/Jaeger) in `compose.yaml`, exposing additional Actuator endpoints, `DemoFhirSeeder` startup timing, and logging method arguments, return values, or any PHI.
