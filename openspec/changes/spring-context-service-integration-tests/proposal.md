# Proposal

## Why

Five of the eight Spring `@Service` test suites (`OutpatientCareServiceTest`, `PainVisitServiceTest`, `PainProcedureServiceTest`, `PainMedicationServiceTest`, and `PhysicalTherapyServiceTest`) still instantiate services directly via `new` with bespoke `StubGateway` fakes and mocked Spring Data repositories, `EpicPatientOidcUserServiceTest` still calls a test-only 2-arg constructor instead of autowiring the Spring bean, and `HapiFhirContainerIT` wires services and `HapiFhirOutpatientGateway` manually with mocked repositories. That forced production classes (`PainVisitService`, `PhysicalTherapyService`, `EpicPatientOidcUserService`, and `HapiFhirOutpatientGateway`) to carry test-only compatibility constructors, `@Nullable TransactionTemplate` fields, and non-transactional fallback branches—hiding real Spring proxy, JPA locking (`PESSIMISTIC_WRITE`), transaction rollback, HAPI FHIR parsing, and `audit_events` commit behavior from service tests.

## What Changes

- **Add `MutableTestClock` to the shared cached test context**: Register a thread-safe `@Primary` `MutableTestClock` bean in `TestcontainersConfiguration`, expose it on `AbstractWebIntegrationTest`, and reset it to `Clock.systemUTC()` before and after every test so deterministic time-window tests reuse the single cached Spring context without `@MockitoBean` or context splits.
- **Add shared WireMock FHIR R4 stubbing utilities**: Introduce a reusable test support helper (`FhirWireMockStubs`) under `edu.jefferson.spine.support` to stub valid FHIR R4 `Bundle`, `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `Procedure`, and `MedicationRequest` payloads on `WIRE_MOCK` across service and request integration tests.
- **Migrate all remaining `@Service` test suites to Spring-injected integration tests**: Convert `OutpatientCareServiceTest`, `PainVisitServiceTest`, `PainProcedureServiceTest`, `PainMedicationServiceTest`, and `PhysicalTherapyServiceTest` to extend `AbstractWebIntegrationTest`, injecting real Spring `@Service` beans, real PostgreSQL repositories, real `AuditEventRepository`, and WireMock-backed `HapiFhirOutpatientGateway` (removing per-test `StubGateway` implementations and mocked repositories); also autowire the real `EpicPatientOidcUserService` bean in `EpicPatientOidcUserServiceTest` instead of constructing it manually with a lambda delegate.
- **Preserve full edge-case coverage without splitting the Spring context**:
  - Add a pure unit test `PainVisitAggregatorTest` (mirroring `PhysicalTherapyHistoryAggregatorTest`) for pure in-memory classification, sorting, deduplication, and empty `suggested-clinics` edge cases.
  - Keep fast 120ms stage-timeout and low-level `StructuredTaskScope` virtual-thread tests in `FhirCallScopeTest` / `FhirAppointmentLoaderTest`, while verifying HTTP `401` fail-fast cancellation and HTTP `500`/`503` outages over WireMock in the Spring service tests.
  - Verify `spine.demo.enabled=false` rejection for `PhysicalTherapyService` and `PainVisitService` alongside `OutpatientCareService` in `DemoModeDisabledTest`.
- **Wire `HapiFhirContainerIT` through Spring Boot**: Convert `HapiFhirContainerIT` (`@Tag("hapi-container")`) to `@SpringBootTest` with `@Import(TestcontainersConfiguration.class)` and `@DynamicPropertySource` pointing `spine.demo.fhir-base-url` at the HAPI Testcontainers container, exercising real Spring-wired services, `DemoFhirSeeder`, and PostgreSQL repositories instead of manual `new` construction and mocked repos.
- **Remove test-only constructors and defensive test fallbacks**:
  - Simplify `PainVisitService` to a single public constructor with non-null `PainManagementManualVisitRepository`, `AuditService`, and `TransactionTemplate`, removing its 4-arg and 7-arg compatibility constructors, `requireManualVisitRepository()`, and null-template/null-repo fallback branches.
  - Simplify `PhysicalTherapyService` to a single public constructor with non-null `TransactionTemplate`, removing its 8-arg compatibility constructor and null-template fallback branches.
  - Simplify `EpicPatientOidcUserService` to a single public constructor `(PatientIdentityService)` using Spring Security's default `OidcUserService` directly (removing its test-only `(delegate, patientIdentityService)` constructor).
  - Simplify `HapiFhirOutpatientGateway` to a single public constructor `(FhirClientFactory, OutpatientProperties)`, removing its unused-`FhirContext` compatibility constructor and updating `HapiFhirOutpatientGatewayTest` to pass `OutpatientProperties.defaults()`.
- **Codify and enforce the testing standard**: Document the Spring-context `@Service` integration test convention (vs. pure unit tests for stateless collaborators) in `AGENTS.md` and enforce it via `ArchitectureRulesTest` (all `*ServiceTest` classes extend `AbstractWebIntegrationTest`, every `@Service` class declares a single constructor, and no `@Service` class declares a `@Nullable TransactionTemplate`).

## Capabilities

### New Capabilities
<!-- None — this extends the existing project test harness and architecture guardrails capability. -->

### Modified Capabilities
- `project-bootstrap`: Add the Spring-context service integration testing requirement (`MutableTestClock` in the cached context, all `@Service` test suites extending `AbstractWebIntegrationTest`, single non-null DI constructors without test-only compatibility constructors or nullable `TransactionTemplate` fallbacks, and ArchUnit enforcement).

## Impact

- **Production code**: `PainVisitService`, `PhysicalTherapyService`, `EpicPatientOidcUserService`, and `HapiFhirOutpatientGateway` constructor signatures simplified (single DI constructor each, non-null `TransactionTemplate` and repositories, updated Javadoc). No database schema changes, no HTTP API or UI changes, and no preserved assets touched.
- **Test infrastructure & suites**: `TestcontainersConfiguration`, `AbstractWebIntegrationTest`, new `MutableTestClock` and `FhirWireMockStubs`, new `PainVisitAggregatorTest`, refactored `OutpatientCareServiceTest`, `PainVisitServiceTest`, `PainProcedureServiceTest`, `PainMedicationServiceTest`, `PhysicalTherapyServiceTest`, `EpicPatientOidcUserServiceTest`, `HapiFhirOutpatientGatewayTest`, `HapiFhirContainerIT`, `DemoModeDisabledTest`, and `ArchitectureRulesTest`.
- **Documentation**: `AGENTS.md` testing and constructor guidance updated to reflect the single-context Spring integration test standard for `@Service` classes.
