# Design

## Context

See `proposal.md` for motivation and scope. Currently, `AbstractWebIntegrationTest` provides a single cached `@SpringBootTest` context backed by `TestcontainersConfiguration` (PostgreSQL 17 + `RecordingSpanProcessor`) and a static dual-path `WireMockServer` (`/epic/FHIR/R4` and `/demo/FHIR/R4`) with `spine.demo.auto-seed=false`. Three `@Service` test suites (`AuditServiceTest`, `PatientIdentityServiceTest`, `EpicPatientOidcUserServiceTest`) and all `*RequestTest` suites already share this single cached context.

The remaining five `@Service` test suites (`OutpatientCareServiceTest`, `PainVisitServiceTest`, `PainProcedureServiceTest`, `PainMedicationServiceTest`, `PhysicalTherapyServiceTest`) still construct services via `new` with bespoke `StubGateway` implementations, `Clock.fixed(...)`, custom `FhirProperties(socketTimeout=120ms)`, and Mockito-mocked repositories. `HapiFhirContainerIT` also instantiates services manually with mocked repositories.

## Goals / Non-Goals

**Goals:**
- Run all 8 `@Service` test suites and `HapiFhirContainerIT` through real Spring-managed beans, real PostgreSQL persistence/locking/transactions, real `AuditService`, and real HAPI FHIR R4 parsing (WireMock in default `./mvnw verify`, HAPI JPA container in `-Phapi-it`).
- Keep default `./mvnw test` / `./mvnw verify` on **one** shared Spring context for all `AbstractWebIntegrationTest` subclasses (zero new `@MockitoBean` or `@TestPropertySource` context splits).
- Preserve 100% of existing behavioral coverage (time-window boundaries, EST/EDT cutoffs, fail-fast HTTP `401` cancellation, non-`401` outage handling, deduplicated practitioner/location reads, empty `suggested-clinics`, and `spine.demo.enabled=false` rejection) while adding real transaction/audit/post-commit-outage coverage.
- Eliminate test-only constructors and `@Nullable TransactionTemplate` fallback branches from `PainVisitService` and `PhysicalTherapyService`.

**Non-Goals:**
- Changing production HTTP endpoints, JTE templates, JavaScript, Flyway migrations, or FHIR gateway behavior.
- Turning pure stateless collaborators (`*Classifier`, `*Aggregator`, `*Presenter`, `ClinicalDisplayFormatter`, `FhirAppointments`, `FhirCallScope`, `FhirAppointmentLoader`) into `@SpringBootTest` suites—those remain fast plain-JUnit unit tests.
- Modifying `ClockConfig` production behavior (production still uses `Clock.systemUTC()`).

## Decisions

### 1. Injectable `@Primary` `MutableTestClock` in `TestcontainersConfiguration`
- **Decision**: Introduce `edu.jefferson.spine.support.MutableTestClock` (extending `java.time.Clock` with an `AtomicReference<Clock>` defaulting to `Clock.systemUTC()`), register it as a `@Bean @Primary` in `TestcontainersConfiguration`, inject it as `protected MutableTestClock testClock` in `AbstractWebIntegrationTest`, and call `testClock.resetToSystemUtc()` in both `@BeforeEach` and `@AfterEach`.
- **Why**: Every time-sensitive service (`OutpatientCareService`, `PainVisitService`, `PhysicalTherapyService`) injects `Clock` via Spring DI. Using a `@Primary` bean in the shared `TestcontainersConfiguration` lets any test call `testClock.fixAt(Instant.parse(...))` (e.g., winter EST or summer EDT) while preserving 100% Spring context cache sharing across all integration tests.
- **Alternatives considered**:
  - `@MockitoBean Clock`: rejected because `@MockitoBean` creates a separate Spring `ApplicationContext` per test class, multiplying startup time and defeating the cached harness invariant.
  - `@TestPropertySource` / custom `@Profile`: rejected for the same context-splitting reason and inability to switch between EST and EDT instants within a single test class.

### 2. Shared `FhirWireMockStubs` helper under `edu.jefferson.spine.support`
- **Decision**: Create a focused, package-public test fixture helper `edu.jefferson.spine.support.FhirWireMockStubs` that builds valid FHIR R4 JSON resources and `searchset` `Bundle` payloads (`Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `Procedure`, `MedicationRequest`) and provides concise WireMock stubbing/verification helpers for `/epic/FHIR/R4` and `/demo/FHIR/R4`.
- **Why**: Replacing five per-class `StubGateway` inner classes with raw WireMock stubs would otherwise duplicate hundreds of lines of JSON across five test files. Routing through real `HapiFhirOutpatientGateway` + `FhirClientFactory` over WireMock also exercises actual query parameters (`service-category`, `status`, `date=ge...`), HAPI FHIR R4 parsing, `Bearer` header propagation, and dual-URL routing (`EPIC` vs. `DEMO`).
- **Alternatives considered**:
  - Keeping a `@Primary` fake `FhirOutpatientGateway` bean in tests: rejected because it would bypass `HapiFhirOutpatientGateway` and `FhirClientFactory` and conflict with existing `*RequestTest` suites that verify WireMock requests on the same shared context.

### 3. Splitting low-level concurrency/config edge cases cleanly across layers
- **Decision**:
  - **Fail-fast HTTP `401` cancellation**: In WireMock-backed service tests, stub one parallel endpoint (e.g., `Appointment?service-category=appointment` or `Practitioner/prac-slow`) with `withFixedDelay(5000)` and its sibling (`service-category=surgery`, `PractitionerRole`, `Location`, or `Practitioner/prac-2`) with HTTP `401`, asserting `FhirUnauthorizedException` is thrown in well under `2000ms`. Keep deterministic `CountDownLatch` + `AtomicBoolean siblingInterrupted` tests in `FhirCallScopeTest`.
  - **Short stage timeout (`120ms`)**: Keep the `Duration.ofMillis(120)` timeout assertion in `FhirCallScopeTest` (already present) and add a loader-level timeout test in `FhirAppointmentLoaderTest` if needed, rather than splitting the Spring context with `@TestPropertySource(properties = "spine.fhir.socket-timeout=120ms")` or sleeping 15+ seconds against WireMock.
  - **Empty `suggested-clinics` property**: Add a dedicated pure unit test `PainVisitAggregatorTest` (mirroring `PhysicalTherapyHistoryAggregatorTest`) covering `buildClinicSuggestions(...)` with `List.of()` configured clinics, normalization, `DEFAULT_CLINICIAN_TEAM` stripping, same-date `visitTime` tie-breaking, and `classifyTiming` boundary rules. Keep `PainVisitServiceTest` testing the live Spring-configured default suggestions merged with PostgreSQL rows and WireMock Epic responses.
  - **`spine.demo.enabled=false` (`IllegalStateException`)**: Extend `DemoModeDisabledTest` (which already owns the single `spine.demo.enabled=false` context) to assert `IllegalStateException` on `PhysicalTherapyService` and `PainVisitService` alongside `OutpatientCareService`, instead of faking it inside a `StubGateway`.
- **Why**: Preserves every existing behavioral assertion while avoiding extra Spring context startups or multi-second sleeps.

### 4. Wiring `HapiFhirContainerIT` as a `@SpringBootTest`
- **Decision**: Annotate `HapiFhirContainerIT` (`@Tag("hapi-container")`) with `@SpringBootTest`, `@Import(TestcontainersConfiguration.class)`, `@TestPropertySource(properties = {"spine.demo.auto-seed=true", "spine.demo.seed-timeout=10s"})`, and `@DynamicPropertySource` setting `spine.demo.fhir-base-url` to the running `HAPI` container's `/fhir` URL (with `spine.fhir.base-url` set to an unused placeholder). Autowire `DemoFhirSeeder`, `HapiFhirPatientGateway`, `OutpatientCareService`, `PhysicalTherapyService`, `PainVisitService`, `PainProcedureService`, `PainMedicationService`, `FhirClientFactory`, and `PatientRepository`. Seed real `PatientEntity` rows in PostgreSQL for the four demo personas and execute live service reads.
- **Why**: Once test-only compatibility constructors are removed from `PainVisitService` and `PhysicalTherapyService`, `HapiFhirContainerIT` should not manually fabricate a `TransactionTemplate` or mock repositories—running it in Spring Boot verifies real DI wiring, real PostgreSQL tables, and real HAPI JPA queries together. Because `@Tag("hapi-container")` is excluded from default `./mvnw verify`, it adds zero cost to the normal test loop.
- **Alternatives considered**:
  - Passing a no-op `TransactionTemplate` and mocked repos into `new PainVisitService(...)` inside `HapiFhirContainerIT`: rejected because it preserves brittle manual wiring and skips verifying real Spring wiring in the end-to-end IT.

### 5. Single non-null DI constructors on `@Service` beans and `HapiFhirOutpatientGateway`
- **Decision**:
  - In `PainVisitService`: remove the 7-arg and 4-arg compatibility constructors, drop `@Autowired` (single constructor), make `manualVisitRepository`, `auditService`, and `transactionTemplate` non-null (`final` without `@Nullable`), delete `requireManualVisitRepository()` and the `if (auditService == null)` / `if (transactionTemplate == null)` / `manualVisitRepository != null` fallback branches, and update Javadoc `@throws IllegalStateException` to reference only `spine.demo.enabled=false`.
  - In `PhysicalTherapyService`: remove the 8-arg compatibility constructor, drop `@Autowired`, make `transactionTemplate` non-null, and remove the `if (transactionTemplate == null)` fallback branches in `executeInWriteTransactionWithoutResult` and `executeInWriteTransaction`.
  - In `EpicPatientOidcUserService`: remove the test-only 2-arg `(delegate, patientIdentityService)` constructor and drop `@Autowired`; keep a single constructor `(PatientIdentityService)` delegating directly to `new OidcUserService()`. Because `EpicOAuth2Config` configures no `userInfoUri`, Spring Security's `OidcUserService.loadUser(...)` performs zero outbound HTTP calls and builds `DefaultOidcUser` directly from the `OidcIdToken`, so `EpicPatientOidcUserServiceTest` can simply `@Autowired EpicPatientOidcUserService`.
  - In `HapiFhirOutpatientGateway`: remove the test-only `(FhirClientFactory, FhirContext)` compatibility constructor (whose `FhirContext` parameter was unused), drop `@Autowired`, and update the single direct call in `HapiFhirOutpatientGatewayTest` to pass `OutpatientProperties.defaults()`.
  - Keep `AGENTS.md` constructor guidance concise and accurate: `@Service` beans do not add test-only compatibility constructors because service tests run in the Spring context.
- **Why**: Eliminates dead production fallback paths and test-only constructors across all `@Service` beans (and `HapiFhirOutpatientGateway`), allowing NullAway to statically prove transactional and persistence dependencies are always present.

### 6. ArchUnit guardrails in `ArchitectureRulesTest`
- **Decision**: Add three automated ArchUnit rules:
  1. `serviceTestsExtendAbstractWebIntegrationTest`: scan test classes under `edu.jefferson.spine` whose simple name ends with `ServiceTest` (top-level classes only, ignoring nested/anonymous classes) and verify every one is assignable to `AbstractWebIntegrationTest`.
  2. `servicesDeclareSingleConstructor`: scan `@Service` classes under `edu.jefferson.spine` and verify each declares exactly one constructor (preventing future test-only compatibility constructors).
  3. `servicesDoNotDeclareNullableTransactionTemplate`: scan `@Service` classes under `edu.jefferson.spine` and verify no `TransactionTemplate` field carries `@Nullable`.
- **Why**: Prevents future changes from silently regressing back to `new *Service(...)`, test-only overload constructors, mocked repositories, or nullable `TransactionTemplate` fallbacks.

## Risks / Trade-offs

- **Risk**: Shared `MutableTestClock` leaking a fixed timestamp across tests if a test throws before cleanup → **Mitigation**: Reset `testClock.resetToSystemUtc()` in both `@BeforeEach` and `@AfterEach` in `AbstractWebIntegrationTest`, and keep `MutableTestClock` backed by `AtomicReference<Clock>`.
- **Risk**: Slightly slower service test execution because WireMock HTTP loopback + real PostgreSQL + HAPI FHIR JSON parsing replace in-memory `StubGateway` calls → **Mitigation**: All 5 service test classes reuse the **existing** cached Spring context and PostgreSQL container (zero extra Spring startup cost), and WireMock loopback calls complete in ~1–5ms each, keeping `./mvnw test -Dskip.frontend=true` well within the fast TDD budget.
- **Risk**: Real HAPI FHIR client parsing is stricter than in-memory `FhirAppointmentSummary` constructors (e.g., blank `status` on `MedicationRequest` or invalid dates may behave differently in HAPI JSON parsing vs. `StubGateway`) → **Mitigation**: Verify each FHIR JSON fixture mirrors real Epic R4 / HAPI behavior (such as omitted `status` vs. `unknown`, `doNotPerform: true`, text-only `category`), and keep unit tests for `HapiFhirOutpatientGatewayTest` + `PainVisitAggregatorTest` covering parser/aggregator micro-edge cases.
- **Risk**: `HapiFhirContainerIT` is excluded from default `./mvnw verify` → **Mitigation**: Verify `HapiFhirContainerIT` compiles cleanly in `./mvnw verify` and explicitly run `./mvnw test -Phapi-it -Dskip.frontend=true` (when Docker is available) to validate the live HAPI container path.
