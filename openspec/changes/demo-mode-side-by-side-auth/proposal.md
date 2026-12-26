# Proposal

## Why

The deployed application serves as an interactive stakeholder demo that must prove the real Epic SMART on FHIR R4 OAuth2 flow works end-to-end while also letting reviewers drive every role screen (scheduled patient `Elena Vance`, unscheduled referral patient `Jordan Ellis`, Surgeon `Dr. Marcus Thorne`, and Nurse Navigator `Spine Care Coordinator`) on the exact same running server without restarting or switching Spring profiles.

Currently, `ProfileSafetyValidator` refuses to start when `mock` runs without `dev`, `/dev/login` is locked behind `@Profile("dev")`, and `EpicFhir*Gateway` (`@Profile("!mock")`) vs. `MockFhir*Gateway` (`@Profile("dev & mock")`) are mutually exclusive Spring beans. Because of that design, no single deployed instance can serve both real Epic OAuth2 patients and seeded demo personas side-by-side.

## What Changes

- Decouple **runtime environment** (`prod` default vs. `dev` for JTE precompilation, asset fingerprinting, `Secure` HTTPS cookies, session timeout, Docker Compose, and logging) from **demo mode** (`spine.demo.enabled` / `SPINE_DEMO_ENABLED`, defaulting to `true` in both `dev` and `prod`, with `SPINE_DEMO_ENABLED=false` opt-out for strict Epic-only deployments).
- Rename `/dev/login` and `/dev/session` to `/demo/login` and `/demo/session` (`DemoPersonaSecurityConfig`, `DemoPersonaAuthController`, `demoLogin.jte`), gated on `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`, and link `/demo/login` from `/login` below the Epic OAuth2 CTA whenever `page.demoEnabled()` is `true`.
- Run **Epic OAuth2 + live Epic FHIR gateways** side-by-side with **Demo personas + seeded Mock FHIR gateways** on the same server instance, routing **per session** using an explicit `FhirDataSource` (`EPIC` vs. `DEMO`) derived strictly from `SpineUserPrincipal.isEpicAuthenticated()` — never from client parameters or magic token strings, and safe across JDK 27 `StructuredTaskScope` virtual threads.
- Default `spine.ui.demo-phase-switcher-enabled` to `${spine.demo.enabled:true}` (still independently overridable via `SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED`) so the 3-tab Demo Preview care-phase switcher appears by default on the deployed demo and hides automatically when `SPINE_DEMO_ENABLED=false`.
- **BREAKING:** Remove `ProfileSafetyValidator`, the legacy `dev,mock` vs. `dev,epic` profile split, and the `/dev/login` and `/dev/session` routes; consolidate IntelliJ `.run/` configurations into a single `SpineDashboard (dev)` + `Dev + Tailwind` compound launch.
- Update `AGENTS.md` and `README.md` to document the new orthogonal runtime (`prod`/`dev`) vs. demo-mode (`spine.demo.enabled`) model.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `authentication-and-rbac`: Replace `mock`-without-`dev` startup failure and dev-only persona login with orthogonal `spine.demo.enabled` (`true` default, `SPINE_DEMO_ENABLED=false` opt-out), always-active Epic OAuth2 alongside `/demo/login` & `/demo/session` for all 4 personas, and per-session `FhirDataSource` (`EPIC` vs. `DEMO`) routing.
- `patient-outpatient-view`: Default `spine.ui.demo-phase-switcher-enabled` to follow `spine.demo.enabled`, route outpatient FHIR reads per session via `FhirDataSource` (`EPIC` vs. `DEMO`) on the same running server, and allow seeded mock fixtures (`Elena Vance`, `Jordan Ellis`) under both `dev` and `prod` demo mode.
- `project-bootstrap`: Expose `demoEnabled` instead of `devProfileActive` on `PageContext`, and consolidate IntelliJ `.run/` launch configurations to a single `SpineDashboard (dev)` + `Dev + Tailwind` pair.

## Impact

- **Configuration & rules:** `AGENTS.md`, `README.md`, `src/main/resources/application.properties`, `src/main/resources/application-dev.properties`, `src/main/resources/messages.properties`, new `DemoProperties`, remove `ProfileSafetyValidator`.
- **Security & identity:** `EpicOAuth2Config` (remove `@Profile("!mock")`), rename `DevPersonaSecurityConfig` → `DemoPersonaSecurityConfig` and `DevPersonaAuthController` → `DemoPersonaAuthController`, update `SecurityAuditListener` (`authMethod: "demo_persona"`), update `EpicPatientOidcUserService` and `PatientIdentityService` to pass explicit `FhirDataSource`.
- **FHIR gateways & outpatient:** New `FhirDataSource` enum (`EPIC`, `DEMO`), remove `@Profile("!mock")` from `EpicFhirPatientGateway` and `EpicFhirOutpatientGateway`, switch `MockFhirPatientGateway` and `MockFhirOutpatientGateway` to `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`, update `OutpatientCareService` and `PatientSpineVisitsController` to route per session.
- **Web & templates:** `PageContext` (`demoEnabled`), `GlobalTemplateAttributes`, `src/main/jte/login.jte`, rename `src/main/jte/devLogin.jte` → `src/main/jte/demoLogin.jte`.
- **Run configs & tests:** Consolidate `.run/`, replace `ProfileSafetyValidatorTest`, `DevMockProfileTest`, and `DevEpicProfileTest` with `DemoModeEnabledTest` and `DemoModeDisabledTest`, and update `SecurityAndHtmxRequestTest` and `PatientOutpatientRequestTest`.
- **Preserved untouched:** `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `src/main/jte/layout/main.jte`, `src/main/resources/db/migration/V1__create_identity_and_audit.sql`, and `src/main/resources/db/migration/V2__create_spring_session.sql`.
