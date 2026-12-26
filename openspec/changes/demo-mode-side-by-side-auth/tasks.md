# Tasks

## 1. Rules, Configuration Properties & Profile Cleanup

- [ ] 1.1 Update `AGENTS.md` to replace the "never allow `mock` outside `dev`" rule with the orthogonal runtime (`prod` default vs. `dev`) and `spine.demo.enabled` (`true` default, `SPINE_DEMO_ENABLED=false` opt-out) model.
- [ ] 1.2 Add `DemoProperties` (`spine.demo.enabled`, default `true`) in `edu.jefferson.spine.config` and `FhirDataSource` (`EPIC`, `DEMO`) in `edu.jefferson.spine.fhir` with `AGENTS.md`-compliant Javadoc; register `DemoProperties` in `@EnableConfigurationProperties` / configuration scan.
- [ ] 1.3 Update `application.properties` (`spine.demo.enabled=${SPINE_DEMO_ENABLED:true}` and `spine.ui.demo-phase-switcher-enabled=${SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED:${spine.demo.enabled:true}}`), remove the redundant `spine.ui.demo-phase-switcher-enabled` override from `application-dev.properties`, add `demo.login.*` / `login.demo.link` keys in `messages.properties`, and remove `ProfileSafetyValidator` and `ProfileSafetyValidatorTest`.

## 2. Side-by-Side Per-Session FHIR Routing

- [ ] 2.1 Remove `@Profile("!mock")` from `EpicOAuth2Config`, `EpicFhirPatientGateway`, and `EpicFhirOutpatientGateway` so Epic SMART OAuth2 and live FHIR gateways are always registered.
- [ ] 2.2 Replace `@Profile("dev & mock")` with `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)` on `MockFhirPatientGateway` and `MockFhirOutpatientGateway`.
- [ ] 2.3 Update `PatientIdentityService` to accept explicit `FhirDataSource` (`EPIC` vs. `DEMO`) and route to `EpicFhirPatientGateway` vs. `ObjectProvider<MockFhirPatientGateway>` (throwing `IllegalStateException` if `DEMO` is requested when disabled); update `EpicPatientOidcUserService` to pass `FhirDataSource.EPIC` and update `PatientIdentityServiceTest`.
- [ ] 2.4 Update `OutpatientCareService` to resolve `EpicFhirOutpatientGateway` vs. `ObjectProvider<MockFhirOutpatientGateway>` using an explicit `FhirDataSource` parameter passed into `StructuredTaskScope` virtual threads (while keeping a convenient single-gateway constructor for unit tests); update `PatientSpineVisitsController` to pass `principal.isEpicAuthenticated() ? FhirDataSource.EPIC : FhirDataSource.DEMO` (passing `""` instead of `"dev-mock-token"` for demo sessions); update `OutpatientCareServiceTest`.

## 3. `/demo/**` Persona Auth, `PageContext`, Templates & Auditing

- [ ] 3.1 Replace `DevPersonaSecurityConfig` with `DemoPersonaSecurityConfig` (`@Order(1)`, `/demo/**`, `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`) keeping CSRF, CSP, `X-Frame-Options: DENY`, and `HtmxAccessDeniedHandler`.
- [ ] 3.2 Replace `DevPersonaAuthController` with `DemoPersonaAuthController` (`/demo/login`, `/demo/session`, `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`) enabling all four personas (`patient`, `patient-unscheduled`, `surgeon`, `navigator`) and passing `FhirDataSource.DEMO` to `PatientIdentityService`.
- [ ] 3.3 Replace `PageContext.devProfileActive` with `PageContext.demoEnabled` populated from `DemoProperties.enabled()` in `GlobalTemplateAttributes`; update `src/main/jte/login.jte` to link `/demo/login` when `page.demoEnabled()` is `true`; replace `src/main/jte/devLogin.jte` with `src/main/jte/demoLogin.jte` posting to `/demo/session`; update `SecurityAuditListener` to record `authMethod: "demo_persona"` for demo sessions.

## 4. Integration Tests

- [ ] 4.1 Replace `DevMockProfileTest` and `DevEpicProfileTest` with `DemoModeEnabledTest` (running default `prod` with `spine.demo.enabled=true` + WireMock) verifying `/login` links to `/demo/login`, all 4 personas sign in with CSRF and persist distinct `patients` rows + `authMethod: "demo_persona"` audit rows, legacy `/dev/login` and `/dev/session` are unmapped, and one server instance routes an Epic session to live WireMock (`MyChart Synced`) while routing `Elena Vance` and `Jordan Ellis` sessions to seeded mock data (`Demo Mode`, zero WireMock calls).
- [ ] 4.2 Add `DemoModeDisabledTest` (`@TestPropertySource(properties = "spine.demo.enabled=false")`) verifying `/login` omits `/demo/login`, `GET /demo/login` and `POST /demo/session` are unmapped and redirect to `/login`, `MockFhir*Gateway` beans are absent, `Demo Preview` phase switcher is hidden on `/patient`, and Epic OAuth2 login redirect continues to work cleanly.
- [ ] 4.3 Update `SecurityAndHtmxRequestTest` (assert `/demo/login` link present in default `prod` demo mode, legacy `/dev/**` unmapped, CSRF enforced on `/demo/session`) and `PatientOutpatientRequestTest` (verify `Demo Preview` switcher visible by default in `prod` demo mode and hidden when overridden to `false`).

## 5. Run Configurations, Documentation & Full Verification

- [ ] 5.1 Consolidate `.run/` configurations into `SpineDashboard (dev).run.xml` (`dev` profile, `--enable-preview`) and `Dev + Tailwind.run.xml` alongside `Tailwind Watch.run.xml`, removing the split `(dev,mock)` and `(dev,epic)` run configs.
- [ ] 5.2 Update `README.md` to document side-by-side Epic OAuth2 + Demo mode on both `dev` and `prod`, the `/demo/login` entry point, and setting `SPINE_DEMO_ENABLED=false` for strict Epic-only deployments.
- [ ] 5.3 Run `./mvnw spotless:apply -Dskip.frontend=true`, `./mvnw verify` (with Testcontainers PostgreSQL), and `./mvnw javadoc:javadoc -Dskip.frontend=true`; confirm all tests pass, Error Prone + NullAway + Spotless + ArchUnit + Javadoc doclint pass with zero errors, and preserved assets (`tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `layout/main.jte`, `V1` & `V2` migrations) remain unmodified.
