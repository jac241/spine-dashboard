# Spec Delta

## MODIFIED Requirements

### Requirement: Runnable Spring Boot Maven Foundation
The system SHALL build and run as a Maven-managed Spring Boot `4.2.1` web application on Java 27 with `--enable-preview` (enabling JEP 533 `StructuredTaskScope`) via `./mvnw`, passing `--enable-preview` consistently across `maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, and `spring-boot-maven-plugin`. It SHALL render HTML with locally hosted HTMX, external vanilla JS (`/js/app.js`), and self-hosted fonts/icons with zero external runtime CDN dependencies, expose `/actuator/health`, and define local PostgreSQL plus the loopback-only `hapi-fhir` R4 demo sidecar (marked `org.springframework.boot.ignore=true`) in `compose.yaml` so Spring Boot boots immediately without waiting on HAPI.

#### Scenario: Clean build and health check
- **WHEN** a developer runs `./mvnw verify` on Java 27 with Docker available
- **THEN** the project compiles with `--enable-preview`, passes automated tests and Javadoc doclint under `--enable-preview`, starts against PostgreSQL, and `GET /actuator/health` returns HTTP `200` with status `UP`

#### Scenario: Zero external CDN assets on rendered pages
- **WHEN** an unauthenticated user loads `GET /login`
- **THEN** the HTML references only application-served stylesheet, font, and script paths (`/css/...`, `/fonts/...`, `/js/...`) with no references to `cdn.tailwindcss.com`, `fonts.googleapis.com`, or `unpkg.com`

### Requirement: Cached TDD Integration Test Harness
The project SHALL provide a shared integration test base using JUnit 5, AssertJ, `MockMvcTester` with Jsoup HTML assertions, Testcontainers PostgreSQL, and WireMock for stubbing external HTTP endpoints. `AbstractWebIntegrationTest` SHALL route `spine.fhir.base-url` to `WIRE_MOCK` `/epic/FHIR/R4` and `spine.demo.fhir-base-url` to `WIRE_MOCK` `/demo/FHIR/R4` with `spine.demo.auto-seed=false` so default `./mvnw verify` stays fast and verifies real HAPI dual-URL routing without booting a HAPI container. Integration test classes extending the shared base SHALL reuse a single cached application context and reset database state between tests without resetting the context. An opt-in Maven profile (`-Phapi-it`) SHALL execute `@Tag("hapi-container")` end-to-end tests against a real `hapiproject/hapi` Testcontainers container on demand.

#### Scenario: Fast isolated database and dual-path WireMock integration tests
- **WHEN** multiple request and repository integration test classes execute in default `./mvnw verify`
- **THEN** they run against a real PostgreSQL container with Flyway migrations applied, route `EPIC` and `DEMO` requests to distinct WireMock paths (`/epic/FHIR/R4` vs. `/demo/FHIR/R4`) with `spine.demo.auto-seed=false`, exclude `@Tag("hapi-container")` tests, reset database tables between tests, and reuse the shared Spring test context

#### Scenario: Opt-in HAPI container integration test verifies real JPA search and filtering
- **WHEN** a developer runs `./mvnw test -Phapi-it` with Docker available
- **THEN** `HapiFhirContainerIT` (`@Tag("hapi-container")`) boots a real `hapiproject/hapi` R4 Testcontainers container, seeds it via `DemoFhirSeeder`, and verifies end-to-end outpatient reads and live `SpineVisitClassifier` filtering across all three demo patients
