# Design

## Context

The application is built on Spring Boot `4.2.1`, Java 27 (`--enable-preview` for JEP 533 `StructuredTaskScope`), JTE, HTMX, PostgreSQL with Flyway (`V1__create_identity_and_audit.sql`, `V2__create_spring_session.sql`), and Spring Session JDBC. Previously, `dev`/`prod` were kept orthogonal to `epic`/`mock`, `ProfileSafetyValidator` blocked `mock` outside `dev`, `/dev/login` was gated behind `@Profile("dev")`, and `EpicFhir*Gateway` vs. `MockFhir*Gateway` were mutually exclusive beans.

In practice, the deployed `prod` server is an interactive stakeholder demo that must showcase both live Epic SMART on FHIR OAuth2 sign-in **and** seeded demo personas across every role (`Elena Vance`, `Jordan Ellis`, `Dr. Marcus Thorne`, `Spine Care Coordinator`) on the same running instance. At the same time, strict Epic-only clinical deployments must still be able to turn demo mode off completely with a single environment variable (`SPINE_DEMO_ENABLED=false`).

## Goals / Non-Goals

**Goals:**
- Run Epic OAuth2 + live Epic FHIR R4 gateways side-by-side with `/demo/login` + seeded Mock FHIR gateways on the same `dev` or `prod` server instance.
- Default `spine.demo.enabled=true` in both `dev` and `prod`, with a clean `SPINE_DEMO_ENABLED=false` opt-out that removes demo endpoints, login links, demo preview tabs, and mock gateway beans.
- Route FHIR calls per session explicitly via `FhirDataSource` (`EPIC` vs. `DEMO`) without thread-local state or bearer-token sniffing, compatible with JDK 27 `StructuredTaskScope` virtual threads.
- Keep `prod` vs. `dev` strictly about runtime behavior (JTE precompilation, asset fingerprinting, `Secure` HTTPS cookies, session timeout, Docker Compose, logging).
- Keep all HIPAA/PHI, CSRF, CSP, session isolation, and ArchUnit guardrails intact.

**Non-Goals:**
- Adding a runtime in-session toggle to switch an Epic-authenticated patient into mock data (or vice versa); source selection stays bound to the server-side session origin.
- Introducing passwords or separate user accounts for demo personas.
- Modifying preserved design assets (`tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `layout/main.jte`) or existing Flyway migrations (`V1`, `V2`).

## Architecture & Key Decisions

### Same-Server Coexistence Flow

```text
                             GET /login (login.jte)
                              /                  \
       [Always registered]                        [spine.demo.enabled=true (default)]
               |                                                |
  GET /oauth2/authorization/epic-patient                  GET /demo/login
               |                                                |
  Epic SMART OAuth2 + PKCE (S256)                        POST /demo/session (CSRF)
               |                                         (DemoPersonaAuthController)
  EpicPatientOidcUserService                                    |
    -> PatientIdentityService(..., EPIC)            patient / patient-unscheduled:
    -> SpineUserPrincipal.forEpicPatient(...)         -> PatientIdentityService(..., DEMO)
       (epicAuthenticated = true)                     -> SpineUserPrincipal.forMockPersona(...)
               |                                         (epicAuthenticated = false)
               +-----------------------+------------------------+
                                       |
               Same PostgreSQL spring_session + audit_events
               Same RBAC (/patient/**, /surgeon/**, /navigator/**)
                                       |
                    GET /patient/spine-visits
                    dataSource = principal.isEpicAuthenticated()
                                 ? FhirDataSource.EPIC
                                 : FhirDataSource.DEMO
                               /               \
            EpicFhirOutpatientGateway     MockFhirOutpatientGateway
              (live Epic FHIR R4)         (seeded offline fixtures)
              [MyChart Synced]            [Demo Mode]
```

### Decision 1: `DemoProperties` (`spine.demo.enabled`, default `true`)
- Introduce `@ConfigurationProperties(prefix = "spine.demo") public record DemoProperties(@DefaultValue("true") boolean enabled) {}` in `edu.jefferson.spine.config`.
- Bind `spine.demo.enabled=${SPINE_DEMO_ENABLED:true}` in `src/main/resources/application.properties`.
- Default `spine.ui.demo-phase-switcher-enabled=${SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED:${spine.demo.enabled:true}}` in `application.properties` and remove the `dev`-only override in `application-dev.properties` so the switcher follows demo mode automatically while staying independently overridable.
- Use `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)` consistently across `DemoPersonaSecurityConfig`, `DemoPersonaAuthController`, `MockFhirPatientGateway`, and `MockFhirOutpatientGateway`.
- Delete `ProfileSafetyValidator` (and its test) because combining `prod` with demo mode is now intentional.

### Decision 2: Explicit `FhirDataSource` Per-Session Routing
- Add `public enum FhirDataSource { EPIC, DEMO }` in `edu.jefferson.spine.fhir`.
- Remove `@Profile("!mock")` from `EpicOAuth2Config`, `EpicFhirPatientGateway`, and `EpicFhirOutpatientGateway` so live Epic OAuth2 and live FHIR gateways are always available.
- Remove `@Profile("dev & mock")` from `MockFhirPatientGateway` and `MockFhirOutpatientGateway` and replace with `@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)`.
- **`PatientIdentityService`**: inject `EpicFhirPatientGateway` (required) and `ObjectProvider<MockFhirPatientGateway>` (optional when demo mode disabled), and accept explicit `FhirDataSource` on `resolveOrProvisionPatient(...)` (defaulting to `EPIC` in a 6-arg overload only if helpful for callers/tests, or explicitly updating all callers to pass `FhirDataSource`). `EpicPatientOidcUserService` always passes `FhirDataSource.EPIC`; `DemoPersonaAuthController` always passes `FhirDataSource.DEMO` (throwing `IllegalStateException` if `MockFhirPatientGateway` is absent).
- **`OutpatientCareService`**: accept a functional resolver or constructor accepting `EpicFhirOutpatientGateway` + `ObjectProvider<MockFhirOutpatientGateway>` (plus a simple package/test constructor accepting a single `FhirOutpatientGateway` so `OutpatientCareServiceTest` stays clean). `loadOutpatientDashboard(fhirPatientId, displayName, bearerToken, dataSource)` resolves the concrete `FhirOutpatientGateway` **once** before entering `StructuredTaskScope` and passes it explicitly into every virtual thread.
- **`PatientSpineVisitsController`**: computes `FhirDataSource dataSource = principal.isEpicAuthenticated() ? FhirDataSource.EPIC : FhirDataSource.DEMO;` and passes it into `OutpatientCareService`. For `DEMO` sessions, bearer token resolution skips `OAuth2AuthorizedClientRepository` and passes `""` (empty string; unused by `MockFhirOutpatientGateway`).

### Decision 3: Rename `/dev/**` to `/demo/**` & Update `PageContext`
- Rename `DevPersonaSecurityConfig` → `DemoPersonaSecurityConfig` matching `/demo/**` (`permitAll()` on `/demo/login` and `/demo/session`, preserving CSRF, CSP, `X-Frame-Options: DENY`, and `HtmxAccessDeniedHandler`).
- Rename `DevPersonaAuthController` → `DemoPersonaAuthController` mapped to `/demo` (`GET /demo/login`, `POST /demo/session`), serving all 4 personas whenever demo mode is enabled.
- Rename `src/main/jte/devLogin.jte` → `src/main/jte/demoLogin.jte` and update `messages.properties` labels from developer-only wording to Demo Mode wording (`demo.login.*`, `login.demo.link`).
- Replace `PageContext.devProfileActive` with `PageContext.demoEnabled` (populated from `DemoProperties.enabled()` in `GlobalTemplateAttributes`) so `login.jte` links to `/demo/login` whenever demo mode is active.
- Update `SecurityAuditListener` to tag non-Epic logins with `authMethod: "demo_persona"` instead of `"dev_mock"`.

### Decision 4: Consolidate IntelliJ `.run/` Configurations
- Replace `SpineDashboard (dev,mock).run.xml` / `SpineDashboard (dev,epic).run.xml` and `Dev (mock) + Tailwind.run.xml` / `Dev (epic) + Tailwind.run.xml` with a single `SpineDashboard (dev).run.xml` (active profile `dev`, `VM_PARAMETERS="--enable-preview"`) and `Dev + Tailwind.run.xml` compound configuration.

## Risks / Trade-offs

- **[Risk] Real clinical deployment leaves default `SPINE_DEMO_ENABLED=true`** -> *Mitigation:* Document `SPINE_DEMO_ENABLED=false` prominently in `AGENTS.md`, `README.md`, and `application.properties`, and enforce it with `DemoModeDisabledTest` verifying `/demo/login`, `/demo/session`, mock gateways, login link, and demo phase switcher are all absent/unreachable when `false`.
- **[Risk] Synthetic demo patients colliding with real Epic patient IDs/MRNs** -> *Mitigation:* `MockFhirPatientGateway` already uses distinct synthetic IDs (`mock-elena-vance`, `mock-jordan-ellis`) and mock MRNs (`MRN987654`, `MRN654321`). Document that demo patient rows live cleanly alongside real Epic rows in PostgreSQL.
- **[Risk] `EpicOAuth2Config` active during offline local dev without `.env` credentials** -> *Mitigation:* `EpicOAuth2Config.clientRegistrationRepository(...)` already falls back to `"EPIC_CLIENT_ID_NOT_SET"` and PKCE-only `none` authentication when `EPIC_CLIENT_ID` / `EPIC_CLIENT_SECRET` are blank, so startup never fails without Epic credentials.
- **[Risk] `ArchitectureRulesTest` or Javadoc doclint regressions on renamed/new types** -> *Mitigation:* Add full `AGENTS.md`-compliant Javadoc (data provenance, `@throws`, preconditions) on `DemoProperties`, `FhirDataSource`, `DemoPersonaSecurityConfig`, and `DemoPersonaAuthController`, keep all packages `@NullMarked`, and run `./mvnw verify`.

## Migration & Rollback

- **Database:** No Flyway schema migration required (`V1` and `V2` remain untouched).
- **Environment:** Deployments that previously set `SPRING_PROFILES_ACTIVE=dev,mock` or `dev,epic` switch to `SPRING_PROFILES_ACTIVE=dev` (for local development) or default `prod` (for hosted demo). Strict Epic-only production deployments must explicitly set `SPINE_DEMO_ENABLED=false`.
- **Rollback:** Revert the code/config changes and restore `ProfileSafetyValidator` and the `@Profile` annotations; existing `patients`, `audit_events`, and `spring_session` rows remain valid.
