# Tasks

## 1. Docker Sidecar, Configuration Properties & Demo Persona Constants

- [x] 1.1 Verify latest stable `hapiproject/hapi` R4 Distroless tag and add loopback-only `hapi-fhir` sidecar (`127.0.0.1:8088:8080`, `hapi.fhir.fhir_version=R4`, `hapi.fhir.client_id_strategy=ANY`, embedded H2, `labels: ["org.springframework.boot.ignore=true"]`) to `compose.yaml`.
- [x] 1.2 Extend `DemoProperties` (`enabled`, `fhirBaseUrl`, `autoSeed`, `seedConnectTimeout`) with `AGENTS.md`-compliant Javadoc and bind defaults in `src/main/resources/application.properties` (`SPINE_DEMO_FHIR_BASE_URL`, `SPINE_DEMO_AUTO_SEED`, `SPINE_DEMO_SEED_CONNECT_TIMEOUT`).
- [x] 1.3 Add `DemoPersonaFixtures` in `edu.jefferson.spine.fhir` holding synthetic IDs, MRNs, and display names for `Elena Vance` (`mock-elena-vance`), `Jordan Ellis` (`mock-jordan-ellis`), `Robert Chen` (`mock-robert-chen` / `MRN445566`), `Dr. Marcus Thorne`, and `Spine Care Coordinator`.

## 2. `FhirCallContext`, `FhirClientFactory` & Single HAPI Gateways

- [x] 2.1 Add immutable `FhirCallContext` record (`epic(String bearerToken)` rejecting blank tokens, `demo()` with `null` token) and `FhirClientFactory` (`EPIC` → `spine.fhir.base-url` + `BearerTokenAuthInterceptor`; `DEMO` → `spine.demo.fhir-base-url` with **never** an `Authorization` header, throwing `IllegalStateException` when `spine.demo.enabled=false`; plus `newDemoSeedClient()` using `seedConnectTimeout`) with `AGENTS.md`-compliant Javadoc.
- [x] 2.2 Update `FhirPatientGateway` and `FhirOutpatientGateway` to take `FhirCallContext` instead of `String bearerToken`; rename `EpicFhirPatientGateway` → `HapiFhirPatientGateway` and `EpicFhirOutpatientGateway` → `HapiFhirOutpatientGateway` using `FhirClientFactory`; delete `MockFhirPatientGateway` and `MockFhirOutpatientGateway`.
- [x] 2.3 Simplify `PatientIdentityService` and `OutpatientCareService` to inject a single `FhirPatientGateway` / `FhirOutpatientGateway` bean with one constructor (zero `switch` or `ObjectProvider`), passing `FhirCallContext` explicitly into `StructuredTaskScope` virtual threads; update `EpicPatientOidcUserService` and `PatientSpineVisitsController` to build `FhirCallContext.epic(token)` / `FhirCallContext.demo()`.

## 3. Programmatic Multi-Specialty Seed Bundle & Simple Lazy Seeder

- [x] 3.1 Create `DemoFhirSeedBundleBuilder` producing one atomic idempotent FHIR R4 `BundleType.TRANSACTION` (`PUT` entries, `Clock`-relative dates in `spine.outpatient.clinic-timezone`) with HAPI JPA-searchable references across all 10 Phase 1 read-only resource types (`Patient`, `Appointment` [clinic & surgery], `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `MedicationRequest`, `DiagnosticReport`, `Procedure`, `Observation`) including shared spine/non-spine providers & locations and full filtering noise for `Elena Vance`, `Jordan Ellis`, and `Robert Chen`.
- [x] 3.2 Create `DemoFhirSeeder` (`@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`) with zero background threads, `AtomicBoolean` + `synchronized boolean ensureSeeded()`, `isSeeded()`, `markUnseeded()`, and `spine.demo.auto-seed` guard; log concise non-PHI warnings on seed failure.

## 4. 5th Demo Persona & Calm Outage UX

- [x] 4.1 Update `src/main/resources/messages.properties` with `demo.login.patient.surgery`, `demo.login.waiting`, and `demo.login.error.demo_fhir_unavailable`.
- [x] 4.2 Update `DemoPersonaAuthController` to accept optional `ObjectProvider<DemoFhirSeeder>`, call `ensureSeeded()` on `GET /demo/login` (passing `demoFhirReady` to the view) and `POST /demo/session` (patient personas), add `case "patient-surgery"` for `Robert Chen` (`FhirCallContext.demo()`), and catch FHIR/connection failures on demo patient provisioning to call `markUnseeded()` and redirect to `/demo/login?error=demo_fhir_unavailable`.
- [x] 4.3 Update `src/main/jte/demoLogin.jte` to render the calm waiting notice when `!demoFhirReady`, show the safe `errorKey` alert banner when redirected with `?error=demo_fhir_unavailable`, and add the CSRF-protected `Robert Chen` (`patient-surgery`) form alongside the existing 4 personas.

## 5. Dual-Path WireMock Tests, Unit Tests & Opt-In HAPI Container IT

- [x] 5.1 Update `AbstractWebIntegrationTest` to point `spine.fhir.base-url` at `WIRE_MOCK.baseUrl() + "/epic/FHIR/R4"`, `spine.demo.fhir-base-url` at `WIRE_MOCK.baseUrl() + "/demo/FHIR/R4"`, and `spine.demo.auto-seed=false`.
- [x] 5.2 Add `FhirCallContextTest`, `FhirClientFactoryTest` (verifying `DEMO` sends zero `Authorization` header and throws `IllegalStateException` when disabled), `DemoFhirSeedBundleBuilderTest` (verifying all 10 resource types, `PUT` idempotency, `Clock`-relative dates, `Patient` participants, `serviceCategory.coding.code`, `ServiceRequest.subject`, and spine + non-spine noise), and `DemoFhirSeederTest` (lazy single-seed caching, failure returns `false`, `markUnseeded()` re-seeds).
- [x] 5.3 Rename `EpicFhir*GatewayTest` → `HapiFhir*GatewayTest`, delete `MockFhir*GatewayTest`, and update `PatientIdentityServiceTest`, `OutpatientCareServiceTest`, `DemoModeEnabledTest` (all 5 personas, dual-path `/epic/FHIR/R4` vs. `/demo/FHIR/R4` routing with zero `Authorization` header on `/demo/`, plus `/demo/login` waiting banner & `/demo/login?error=demo_fhir_unavailable` outage redirect), `DemoModeDisabledTest` (no `DemoFhirSeeder` bean, `FhirClientFactory` rejects `DEMO`), `DevProfileRuntimeTest`, and `PatientOutpatientRequestTest`.
- [x] 5.4 Configure `pom.xml` to exclude JUnit tag `hapi-container` in default surefire runs and add opt-in profile `-Phapi-it`; add `HapiFhirContainerIT` (`@Tag("hapi-container")`) exercising real `hapiproject/hapi` Testcontainers seeding and live `SpineVisitClassifier` filtering for `Elena Vance` (`Visit Scheduled`), `Jordan Ellis` (`Ready to Schedule`), and `Robert Chen` (`Surgery Scheduled`).

## 6. Documentation & Full Verification

- [x] 6.1 Update `README.md` to document the `hapi-fhir` sidecar in `compose.yaml`, `SPINE_DEMO_FHIR_BASE_URL` / `SPINE_DEMO_AUTO_SEED`, all 5 demo personas (including `Robert Chen`), private-network-only deployment guidance for hosted demos, and `./mvnw test -Phapi-it`.
- [x] 6.2 Run `./mvnw spotless:apply -Dskip.frontend=true`, `./mvnw verify`, `./mvnw javadoc:javadoc -Dskip.frontend=true`, and `./mvnw test -Phapi-it` (if Docker can pull `hapiproject/hapi`); verify Error Prone + NullAway + Spotless + ArchUnit + Javadoc doclint pass with zero errors and preserved assets (`tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `layout/main.jte`, `V1` & `V2` migrations, `application-epic.properties`, `openspec/changes/demo-mode-side-by-side-auth/**`) remain untouched.
