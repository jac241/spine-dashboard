# Proposal

## Why

Today, Demo Mode relies on hand-maintained in-memory gateways (`MockFhirPatientGateway` and `MockFhirOutpatientGateway`) alongside live Epic HAPI gateways (`EpicFhirPatientGateway` and `EpicFhirOutpatientGateway`). That split forces `PatientIdentityService` and `OutpatientCareService` to carry constructor `switch` and `ObjectProvider` wiring, skips the real HAPI FHIR R4 search/parsing/`BundleUtil` code path whenever stakeholders click through Demo Mode, and only covers two patient states (`Visit Scheduled` and `Ready to Schedule`) without realistic non-spine filtering noise across the remaining Phase 1 FHIR categories.

Replacing the in-memory mock gateways with a loopback-only **HAPI FHIR R4 JPA server sidecar** (`hapiproject/hapi`) seeded programmatically with spine + non-spine clinical charts lets Demo Mode run through the exact same HAPI client, JSON parsing, `BundleUtil`, and `SpineVisitClassifier` filtering pipeline as live Epic, removes duplicate mock gateways and service-level routing `switch` logic, adds a 3rd patient persona (`Robert Chen` — `Surgery Scheduled`), and prepares rich multi-specialty charts for upcoming Pre-Op/Post-Op features.

## What Changes

- Add a Distroless **`hapiproject/hapi`** FHIR R4 sidecar (embedded ephemeral H2, `hapi.fhir.fhir_version=R4`, `hapi.fhir.client_id_strategy=ANY`, loopback `127.0.0.1:8088:8080`, `labels: ["org.springframework.boot.ignore=true"]`) to `compose.yaml` so Spring Boot boots immediately without blocking on HAPI startup.
- Extend `DemoProperties` (`spine.demo.enabled`, `spine.demo.fhir-base-url`, `spine.demo.auto-seed`, `spine.demo.seed-connect-timeout`) with safe defaults in `application.properties` (`http://127.0.0.1:8088/fhir`, `auto-seed=true`, short connect timeout).
- Introduce immutable **`FhirCallContext`** (`FhirCallContext.epic(bearerToken)` enforcing a non-blank token; `FhirCallContext.demo()` with no token) and **`FhirClientFactory`** (`EPIC` → `spine.fhir.base-url` + `BearerTokenAuthInterceptor`; `DEMO` → `spine.demo.fhir-base-url` with **never** an `Authorization` header, throwing `IllegalStateException` when `spine.demo.enabled=false`).
- Rename `EpicFhirPatientGateway` → **`HapiFhirPatientGateway`** and `EpicFhirOutpatientGateway` → **`HapiFhirOutpatientGateway`** backed by `FhirClientFactory` + `FhirCallContext`; delete `MockFhirPatientGateway` and `MockFhirOutpatientGateway` (moving synthetic persona IDs/names to `DemoPersonaFixtures`); simplify `PatientIdentityService` and `OutpatientCareService` to single-gateway, single-constructor beans with zero `switch` or `ObjectProvider`.
- Add programmatic **`DemoFhirSeedBundleBuilder`** producing one atomic, idempotent FHIR R4 `BundleType.TRANSACTION` (`PUT` by ID) with `Clock`-relative dates across all 10 Phase 1 read-only FHIR resource types (`Patient`, `Appointment` [clinic & surgery], `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `MedicationRequest`, `DiagnosticReport`, `Procedure`, `Observation`) containing deliberate spine + non-spine/excluded noise for filtering verification.
- Add simple, lazy **`DemoFhirSeeder`** (`AtomicBoolean` + `synchronized boolean ensureSeeded()`, zero background polling threads, gated on `spine.demo.enabled=true` and `spine.demo.auto-seed=true`).
- Add a 5th demo persona — **`Robert Chen`** (`patient-surgery`, `mock-robert-chen` / `MRN445566`, `Surgery Scheduled`) — to `/demo/login`, and show calm, non-technical waiting/retry messages when HAPI is starting or unreachable (inline notice on `GET /demo/login`, safe redirect `/demo/login?error=demo_fhir_unavailable` on `POST /demo/session`, and existing HTMX `Try Again` banner on `GET /patient/spine-visits`).
- Keep `./mvnw verify` fast by pointing `AbstractWebIntegrationTest` at dual-path WireMock (`/epic/FHIR/R4` and `/demo/FHIR/R4`, `spine.demo.auto-seed=false`), add unit tests for `FhirCallContext`, `FhirClientFactory`, `DemoFhirSeedBundleBuilder`, and `DemoFhirSeeder`, and add an opt-in real `hapiproject/hapi` Testcontainers integration test (`@Tag("hapi-container")` / Maven profile `-Phapi-it`).
- **BREAKING:** Removes `MockFhirPatientGateway` and `MockFhirOutpatientGateway`, updates `FhirPatientGateway` and `FhirOutpatientGateway` method signatures to accept `FhirCallContext`, and requires the HAPI FHIR R4 sidecar (or configured `SPINE_DEMO_FHIR_BASE_URL`) when clicking demo patient personas with `SPINE_DEMO_ENABLED=true`.

## Capabilities

### New Capabilities

- `demo-fhir-server`: Loopback-only Distroless HAPI FHIR R4 JPA demo sidecar, programmatic multi-specialty `Clock`-relative seed bundle across all Phase 1 read-only FHIR resource types, and simple lazy seeding with calm waiting/retry UX.

### Modified Capabilities

- `authentication-and-rbac`: Expand `/demo/login` to 5 personas (adding `patient-surgery` / `Robert Chen`), provision demo patients through `HapiFhirPatientGateway` + `FhirClientFactory` (`FhirCallContext.demo()`, never sending an `Authorization` header), call `DemoFhirSeeder.ensureSeeded()` with graceful `/demo/login?error=demo_fhir_unavailable` handling, and keep `SPINE_DEMO_ENABLED=false` independent of HAPI.
- `patient-outpatient-view`: Consolidate outpatient reads into a single `HapiFhirOutpatientGateway` backed by `FhirClientFactory` + `FhirCallContext` (eliminating `MockFhirOutpatientGateway` and service-level `switch`/`ObjectProvider`), and verify live HAPI search + filtering across `Elena Vance` (`Visit Scheduled`), `Jordan Ellis` (`Ready to Schedule`), and `Robert Chen` (`Surgery Scheduled`).
- `project-bootstrap`: Add the loopback-only `hapi-fhir` sidecar to `compose.yaml` without blocking Spring Boot startup, configure dual-path WireMock in `AbstractWebIntegrationTest`, and add an opt-in `-Phapi-it` (`@Tag("hapi-container")`) Maven profile for real HAPI container verification.

## Impact

- **Infrastructure & build:** `compose.yaml`, `pom.xml` (opt-in `hapi-it` profile + surefire group exclusion for `@Tag("hapi-container")` by default).
- **Configuration & messages:** `DemoProperties`, `src/main/resources/application.properties`, `src/main/resources/messages.properties`, `README.md`.
- **FHIR layer (`edu.jefferson.spine.fhir`):** New `FhirCallContext`, `FhirClientFactory`, `DemoPersonaFixtures`, `DemoFhirSeedBundleBuilder`, `DemoFhirSeeder`; rename `EpicFhirPatientGateway` → `HapiFhirPatientGateway` and `EpicFhirOutpatientGateway` → `HapiFhirOutpatientGateway`; delete `MockFhirPatientGateway` and `MockFhirOutpatientGateway`; update `FhirPatientGateway` and `FhirOutpatientGateway`.
- **Services, security & web:** `PatientIdentityService`, `OutpatientCareService`, `EpicPatientOidcUserService`, `DemoPersonaAuthController`, `PatientSpineVisitsController`, `src/main/jte/demoLogin.jte`.
- **Tests:** `AbstractWebIntegrationTest`, new `FhirCallContextTest`, `FhirClientFactoryTest`, `DemoFhirSeedBundleBuilderTest`, `DemoFhirSeederTest`, opt-in `HapiFhirContainerIT`; update `PatientIdentityServiceTest`, `OutpatientCareServiceTest`, `DemoModeEnabledTest`, `DemoModeDisabledTest`, `DevProfileRuntimeTest`, `PatientOutpatientRequestTest`, `EpicFhir*GatewayTest` → `HapiFhir*GatewayTest`; delete `MockFhir*GatewayTest`.
- **Preserved untouched:** `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `src/main/jte/layout/main.jte`, `src/main/resources/db/migration/V1__create_identity_and_audit.sql`, `src/main/resources/db/migration/V2__create_spring_session.sql`, `src/main/resources/application-epic.properties`, and `openspec/changes/demo-mode-side-by-side-auth/**`.
