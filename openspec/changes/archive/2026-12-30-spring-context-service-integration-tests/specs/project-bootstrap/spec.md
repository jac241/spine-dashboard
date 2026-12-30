# Spec Delta

## ADDED Requirements

### Requirement: Spring-Context Integration Testing for Application Services
Every Spring `@Service` test suite SHALL execute inside the shared cached Spring Boot integration context backed by Testcontainers PostgreSQL and WireMock FHIR R4 stubs rather than instantiating services directly with mocked repositories. A thread-safe mutable test clock SHALL reset to system UTC between tests without splitting the cached Spring context, while stateless domain collaborators remain fast pure unit tests.

#### Scenario: Service tests run against real Spring beans, PostgreSQL, and WireMock in one cached context
- **WHEN** `./mvnw test -Dskip.frontend=true` executes the `@Service` test suites (`OutpatientCareServiceTest`, `PainVisitServiceTest`, `PainProcedureServiceTest`, `PainMedicationServiceTest`, `PhysicalTherapyServiceTest`, `AuditServiceTest`, `PatientIdentityServiceTest`, and `EpicPatientOidcUserServiceTest`)
- **THEN** every service test executes through Spring-managed beans against real PostgreSQL tables (including `PESSIMISTIC_WRITE` row locks, JPA auditing, and atomic `audit_events` writes) and WireMock FHIR R4 endpoints while reusing the single shared Spring test context

#### Scenario: Mutable test clock enables deterministic time-window tests without context reloads
- **WHEN** a service integration test fixes the test clock to a specific instant (for example, winter EST or summer EDT cutoffs) and finishes
- **THEN** the service observes the fixed instant during that test and the test harness resets the clock to `Clock.systemUTC()` before and after each test so subsequent tests are unaffected and no `@MockitoBean` context split occurs

#### Scenario: Opt-in HAPI container test executes Spring-wired services end to end
- **WHEN** `./mvnw test -Phapi-it -Dskip.frontend=true` executes `HapiFhirContainerIT`
- **THEN** the test boots Spring Boot against Testcontainers PostgreSQL and the real `hapiproject/hapi` R4 container, seeds demo personas via Spring-wired `DemoFhirSeeder`, and exercises real Spring-wired services with zero mocked repositories

#### Scenario: Stateless collaborators retain fast isolated unit test coverage
- **WHEN** pure domain collaborators (classifiers, aggregators including `PainVisitAggregator`, presenters, formatters, `FhirCallScope`, and `FhirAppointmentLoader`) are tested
- **THEN** they execute as fast plain-JUnit unit tests covering edge cases such as short stage timeouts, low-level virtual-thread cancellation, and empty static clinic suggestion lists without starting additional Spring contexts

### Requirement: Non-Null Single-Constructor Service Wiring and ArchUnit Enforcement
Every Spring `@Service` bean SHALL declare a single DI constructor with non-null persistence, audit, and transaction collaborators, with zero test-only compatibility constructors or non-transactional fallback paths. Automated architecture rules SHALL verify that every `*ServiceTest` extends the shared Spring integration test base, every `@Service` declares a single constructor, and no `@Service` declares a nullable `TransactionTemplate`.

#### Scenario: Transactional services always execute mutations inside real transactions
- **WHEN** `PainVisitService` or `PhysicalTherapyService` creates, updates, deletes, or rates a clinical record
- **THEN** the service requires a non-null `TransactionTemplate`, commits the local row mutation and its non-PHI `audit_events` record atomically within the short write transaction, and preserves the committed local state if a post-commit FHIR refresh fails

#### Scenario: ArchUnit enforces service integration testing and single-constructor non-null wiring
- **WHEN** `ArchitectureRulesTest` executes during `./mvnw test`
- **THEN** it verifies that every top-level `*ServiceTest` class under `edu.jefferson.spine` extends `AbstractWebIntegrationTest`, every `@Service` class declares exactly one constructor, and no `@Service` class declares a `@Nullable` `TransactionTemplate` field
