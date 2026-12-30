# project-bootstrap Specification

## Purpose

Establishes the runnable Spring Boot 4.2.1 / Java 25 Maven application with JTE templates, self-hosted Tailwind CSS v3.4 and font assets, a simplified localhost:8085 dev watch loop, production asset fingerprinting, and the cached TDD test harness.

## Requirements

### Requirement: Runnable Spring Boot Maven Foundation
The system SHALL build and run as a Maven-managed Spring Boot `4.2.1` web application on Java 27 with `--enable-preview` (enabling JEP 533 `StructuredTaskScope`) via `./mvnw`, passing `--enable-preview` consistently across `maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, and `spring-boot-maven-plugin`. It SHALL render HTML with locally hosted HTMX, external vanilla JS (`/js/app.js`), and self-hosted fonts/icons with zero external runtime CDN dependencies, expose `/actuator/health`, and define local PostgreSQL plus the loopback-only `hapi-fhir` R4 demo sidecar (marked `org.springframework.boot.ignore=true`) in `compose.yaml` so Spring Boot boots immediately without waiting on HAPI.

#### Scenario: Clean build and health check
- **WHEN** a developer runs `./mvnw verify` on Java 27 with Docker available
- **THEN** the project compiles with `--enable-preview`, passes automated tests and Javadoc doclint under `--enable-preview`, starts against PostgreSQL, and `GET /actuator/health` returns HTTP `200` with status `UP`

#### Scenario: Zero external CDN assets on rendered pages
- **WHEN** an unauthenticated user loads `GET /login`
- **THEN** the HTML references only application-served stylesheet, font, and script paths (`/css/...`, `/fonts/...`, `/js/...`) with no references to `cdn.tailwindcss.com`, `fonts.googleapis.com`, or `unpkg.com`

### Requirement: JTE Precompilation, Dev Reload, and Typed Global Page Context
The application SHALL render views using JTE (`src/main/jte/**/*.jte`) with precompilation enabled by default for builds, tests, and `prod`, and runtime development reload enabled under `dev`. A global controller advice SHALL expose a typed `PageContext` containing localization lookup, CSRF token access, asset URL resolution, the nullable current user, and whether demo mode (`spine.demo.enabled`) is active, alongside reusable form CSRF and validation helpers.

#### Scenario: Precompiled templates enforce compile-time type safety
- **WHEN** `./mvnw test-compile -Dskip.frontend=true` runs with default (`prod`/test) settings
- **THEN** templates under `src/main/jte/` are compiled into Java bytecode and any type mismatch or missing parameter fails the Maven build

#### Scenario: Dev profile reloads JTE templates without JVM restart
- **WHEN** the application runs under the `dev` profile and a `.jte` file in `src/main/jte/` is edited and saved
- **THEN** refreshing `http://localhost:8085` renders the updated markup without restarting the server or triggering an IDE Java compile

#### Scenario: Global page context is available to rendered views
- **WHEN** a controller renders any JTE view
- **THEN** the template receives a typed `PageContext` providing localized message lookup, the current CSRF token, fingerprinted asset URL resolution, the authenticated user principal when signed in, and the `demoEnabled` flag reflecting `spine.demo.enabled`

### Requirement: Local Tailwind CSS v3.4 and Self-Hosted Font Pipeline
The build SHALL use `frontend-maven-plugin` and `package.json` without requiring global Node.js to compile Tailwind CSS v3.4 (scanning `src/main/jte/**/*.jte` and `src/main/resources/static/js/**/*.js`) into `target/classes/static/css/app.css` and copy self-hosted font/icon `.woff2` assets into `target/classes/static/fonts/`. Existing `tailwind.config.js` SHALL remain unmodified, Node tooling SHALL be cached outside `target/`, and `-Dskip.frontend=true` SHALL skip frontend executions.

#### Scenario: Reusing design tokens and bundling self-hosted fonts
- **WHEN** `./mvnw generate-resources` executes
- **THEN** minified `target/classes/static/css/app.css` includes Jefferson design tokens (`light-primary`, `light-secondary`, `.htmx-indicator` rules), `target/classes/static/fonts/` contains `.woff2` assets for Wix Madefor Display, Instrument Sans, Red Hat Mono, and Material Symbols Outlined, and `tailwind.config.js` and `screens/**` remain unmodified

#### Scenario: Clean build preserves cached Node tooling
- **WHEN** `./mvnw clean generate-resources` runs after an initial build
- **THEN** the cached Node/npm installation in `.frontend-tools/` is reused without re-downloading Node

#### Scenario: Fast test loop skips frontend build
- **WHEN** a developer runs `./mvnw test -Dskip.frontend=true`
- **THEN** the Maven frontend plugin executions are skipped and Java tests execute immediately

### Requirement: Simplified Local Dev Watch Loop and IntelliJ Run Configurations
Local development SHALL run directly on `http://localhost:8085` using a Spring Boot dev server alongside a `tailwindcss --watch` process without a reverse proxy, supporting immediate manual browser refresh after `.jte` or CSS edits. Because Epic OAuth2 and Demo personas now run side-by-side on the same server, shareable IntelliJ `.run/` configurations SHALL provide a single `SpineDashboard (dev)` launch (with `--enable-preview` VM parameters), the Tailwind watcher, and a single `Dev + Tailwind` compound configuration running both together.

#### Scenario: Template and CSS edits reflect on localhost:8085 refresh
- **WHEN** the app runs under `dev` alongside the Tailwind watcher and a `.jte` template or CSS file is saved
- **THEN** Tailwind overwrites `target/classes/static/css/app.css` with zero HTTP cache period and refreshing `http://localhost:8085` displays the updated page without port mismatches

#### Scenario: One-click IntelliJ compound launch
- **WHEN** a developer opens the repository in IntelliJ IDEA
- **THEN** `.run/` contains shareable configurations for the single Spring Boot dev server (`SpineDashboard (dev)` configured with `--enable-preview` VM parameters), the Tailwind watch command, and a `Dev + Tailwind` compound configuration launching app plus watcher together

### Requirement: Production Content-Hash Asset Fingerprinting
Under default (`prod`) configuration, the application SHALL enable Spring's content-hash resource chain for `/css/**`, `/js/**`, and `/fonts/**`, expose resolved fingerprinted URLs through `PageContext` asset resolution, rewrite relative CSS `url(...)` references to fingerprinted font URLs, and return long-lived public cache headers. Under `dev`, fingerprinting and long-term caching SHALL be disabled.

#### Scenario: Production HTML and CSS serve fingerprinted assets with long-lived caching
- **WHEN** a page and its stylesheet are requested under default (`prod`) configuration
- **THEN** HTML links include content hashes (e.g., `/css/app-<hash>.css`, `/js/app-<hash>.js`), relative font `url(...)` references inside `app.css` resolve to hashed `/fonts/...` paths, and requesting those hashed URLs returns HTTP `200` with `Cache-Control` containing `max-age=31536000` and `public`

#### Scenario: Dev profile disables asset fingerprinting
- **WHEN** a page is rendered under the `dev` profile
- **THEN** stylesheet and script links resolve to un-fingerprinted `/css/app.css` and `/js/app.js` without long-lived immutable cache headers

### Requirement: Cached TDD Integration Test Harness
The project SHALL provide a shared integration test base using JUnit 5, AssertJ, `MockMvcTester` with Jsoup HTML assertions, Testcontainers PostgreSQL, and WireMock for stubbing external HTTP endpoints. `AbstractWebIntegrationTest` SHALL route `spine.fhir.base-url` to `WIRE_MOCK` `/epic/FHIR/R4` and `spine.demo.fhir-base-url` to `WIRE_MOCK` `/demo/FHIR/R4` with `spine.demo.auto-seed=false` so default `./mvnw verify` stays fast and verifies real HAPI dual-URL routing without booting a HAPI container. Integration test classes extending the shared base SHALL reuse a single cached application context and reset database state between tests without resetting the context. An opt-in Maven profile (`-Phapi-it`) SHALL execute `@Tag("hapi-container")` end-to-end tests against a real `hapiproject/hapi` Testcontainers container on demand.

#### Scenario: Fast isolated database and dual-path WireMock integration tests
- **WHEN** multiple request and repository integration test classes execute in default `./mvnw verify`
- **THEN** they run against a real PostgreSQL container with Flyway migrations applied, route `EPIC` and `DEMO` requests to distinct WireMock paths (`/epic/FHIR/R4` vs. `/demo/FHIR/R4`) with `spine.demo.auto-seed=false`, exclude `@Tag("hapi-container")` tests, reset database tables between tests, and reuse the shared Spring test context

#### Scenario: Opt-in HAPI container integration test verifies real JPA search and filtering
- **WHEN** a developer runs `./mvnw test -Phapi-it` with Docker available
- **THEN** `HapiFhirContainerIT` (`@Tag("hapi-container")`) boots a real `hapiproject/hapi` R4 Testcontainers container, seeds it via `DemoFhirSeeder`, and verifies end-to-end outpatient reads and live `SpineVisitClassifier` filtering across all three demo patients

### Requirement: Code Quality, JSpecify Null-Safety, and Architecture Guardrails
The build SHALL enforce per-package JSpecify `@NullMarked` null-safety via Error Prone and NullAway (`JSpecifyMode=true`, scoped to `edu.jefferson.spine`), Palantir Java Format via Spotless, Javadoc validation via doclint, and architectural rules via ArchUnit. Code standards in `AGENTS.md` SHALL govern Javadoc provenance, `@throws`, and precondition documentation.

#### Scenario: NullAway rejects unchecked nullability defects at compile time
- **WHEN** code under `edu.jefferson.spine` passes or dereferences a `@Nullable` value without checking
- **THEN** `./mvnw test-compile -Dskip.frontend=true` fails with a NullAway error while generated classes under `gg.jte.generated.*` are excluded

#### Scenario: Spotless enforces Palantir Java Format
- **WHEN** a Java source or test file deviates from Palantir Java Format or contains unused imports
- **THEN** `./mvnw spotless:check` fails during `./mvnw verify`, and `./mvnw spotless:apply` reformats the file to pass

#### Scenario: ArchUnit enforces null-safety and healthcare boundaries
- **WHEN** `ArchitectureRulesTest` executes during `./mvnw test`
- **THEN** it verifies every package under `edu.jefferson.spine` carries `@NullMarked`, only `org.jspecify.annotations.Nullable` is imported, `/patient/**` controllers accept no client-supplied `patientId` parameter, and controllers do not invoke HAPI `IGenericClient` directly

#### Scenario: Javadoc doclint validates provenance and contract docs
- **WHEN** `./mvnw javadoc:javadoc -Dskip.frontend=true` runs
- **THEN** Javadoc generation completes with zero doclint errors on documented public APIs covering Epic FHIR vs. local PostgreSQL provenance, `@throws`, and preconditions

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
