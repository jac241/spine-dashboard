# Design

## Context

See [proposal.md](proposal.md) for motivation and scope. Existing repo assets are static HTML mockups in `screens/`, Tailwind v3 design tokens in `tailwind.config.js`, design guidance in `DESIGN.md`, and the Jefferson Health / Epic FHIR R4 audit in `FEASIBILITY_AND_ARCHITECTURE.md`. Local tooling provides Maven `3.9.11`, Docker, and SDKMAN Java 25 LTS (`25.0.4-tem`) / Java 27, without a global Node.js runtime on the default `PATH`.

Requirements are specified in:
- [specs/project-bootstrap/spec.md](specs/project-bootstrap/spec.md)
- [specs/identity-and-audit-schema/spec.md](specs/identity-and-audit-schema/spec.md)
- [specs/authentication-and-rbac/spec.md](specs/authentication-and-rbac/spec.md)

## Goals / Non-Goals

**Goals:**
- Use JTE (`gg.jte:jte-spring-boot-starter-4:3.2.5`) so every view declares explicit typed Java inputs (`@param`), making future handoff to a separate Jefferson frontend team (e.g., React/Angular) straightforward.
- Separate environment profiles (`prod` default vs. `dev`) from auth/FHIR profiles (`epic` default vs. `mock`), enabling real Epic Patient OAuth2 alongside mock Surgeon/Navigator personas under `dev,epic`.
- Keep the local dev loop friction-free on `http://localhost:8085` with zero proxy workarounds, zero external CDNs, and fast TDD cycles (`./mvnw test -Dskip.frontend=true`).
- Verify HAPI FHIR R4 client compatibility with Spring Boot `4.2.1` / Jackson 3 immediately via automated WireMock tests.

**Non-Goals:**
- Multi-module Maven layout (a single well-packaged JAR fits the MVP cleanly).
- GraalVM Native Image / Spring AOT configuration.
- Epic Hyperspace iframe embedding (`frame-ancestors 'none'`, `X-Frame-Options: DENY`).
- Epic Backend Services (`private_key_jwt` RSA keypair/JWKS) — deferred to the Surgeon View change.
- Persistent Spring Session store (Redis/JDBC) — standard in-memory Servlet HTTP session suffices for the single-node MVP bootstrap.
- `browser-sync` proxy and Playwright browser automation.

## Architecture & Package Structure

Base package: `edu.jefferson.spine`

```text
.mvn/
+-- jvm.config                        (JDK 25 --add-exports flags required by Error Prone)

src/main/java/edu/jefferson/spine/
+-- package-info.java                 (@NullMarked)
+-- SpineDashboardApplication.java
+-- config/
|   +-- package-info.java             (@NullMarked)
|   +-- FhirProperties.java           (@ConfigurationProperties("spine.fhir"))
|   +-- FhirConfig.java               (Singleton FhirContext.forR4() bean)
|   +-- JpaAuditingConfig.java        (@EnableJpaAuditing + AuditorAware<String>)
|   +-- ProfileSafetyValidator.java   (fails fast if "mock" active without "dev")
|   +-- SecurityConfig.java           (3-namespace RBAC, CSRF, CSP, timeout, OAuth2, logout)
|   +-- DevPersonaSecurityConfig.java (@Profile("dev") permits /dev/**)
+-- identity/
|   +-- package-info.java             (@NullMarked)
|   +-- PatientEntity.java            (patients table, display_name, JPA audit columns)
|   +-- PatientRepository.java
|   +-- PatientIdentityService.java   (JIT lookup/MRN convergence/display_name refresh)
|   +-- PatientProvisionedEvent.java
|   +-- SpineUserPrincipal.java       (patientUuid, fhirPatientId, actor*, role)
+-- audit/
|   +-- package-info.java             (@NullMarked)
|   +-- AuditEventEntity.java         (append-only audit_events table)
|   +-- AuditEventRepository.java
|   +-- AuditEventType.java           (LOGIN_SUCCESS, LOGIN_FAILURE, LOGOUT,
|   |                                  ACCESS_DENIED, PATIENT_PROVISIONED)
|   +-- AuditService.java             (@Transactional(REQUIRES_NEW))
|   +-- SecurityAuditListener.java    (@EventListener for Spring Security & domain events)
+-- fhir/
|   +-- package-info.java             (@NullMarked)
|   +-- FhirPatientProfile.java       (record: fhirId, mrnSystem, mrnValue, displayName)
|   +-- FhirPatientGateway.java       (interface)
|   +-- EpicFhirPatientGateway.java   (@Profile("!mock") HAPI IGenericClient + 401 handler)
|   +-- MockFhirPatientGateway.java   (@Profile("dev & mock") seeded personas)
+-- security/
|   +-- package-info.java             (@NullMarked)
|   +-- SmartAuthorizationRequestResolver.java   (appends aud= + PKCE S256)
|   +-- EpicPatientOidcUserService.java          (reads token "patient", calls JIT service)
|   +-- EpicAuthFailureHandler.java              (safe /login?error=<code?> + audit)
|   +-- EpicLogoutHandler.java                   (purges OAuth2AuthorizedClient + audit)
|   +-- HtmxAuthenticationEntryPoint.java        (HX-Redirect: /login on 401)
|   +-- HtmxAccessDeniedHandler.java             (HX-Retarget: #global-alert on 403)
|   +-- FhirUnauthorizedException.java           (triggers session invalidation + redirect)
|   +-- DevPersonaAuthController.java            (@Profile("dev") GET /dev/login, POST /dev/session)
+-- web/
    +-- package-info.java             (@NullMarked)
    +-- PageContext.java              (record: i18n, csrf, assets, currentUser)
    +-- SpringLocalizationSupport.java (implements gg.jte.support.LocalizationSupport)
    +-- AssetUrlHelper.java           (wraps Spring ResourceUrlProvider)
    +-- ValidationHelper.java         (wraps BindingResult for 422 JTE form errors)
    +-- GlobalTemplateAttributes.java (@ControllerAdvice exposing PageContext)
    +-- HomeController.java           (GET / role redirect, GET /login)
    +-- PatientHomeController.java    (GET /patient)
    +-- SurgeonHomeController.java    (GET /surgeon)
    +-- NavigatorHomeController.java  (GET /navigator)

src/main/jte/
+-- layout/main.jte                   (self-hosted fonts, htmx-config meta, /js/app.js, #global-alert)
+-- components/csrfHiddenInput.jte    (reusable hidden CSRF input for non-JS fallback)
+-- login.jte
+-- devLogin.jte
+-- patient/index.jte
+-- surgeon/index.jte
+-- navigator/index.jte

src/main/resources/static/js/
+-- htmx.min.js                       (vendored locally)
+-- app.js                            (htmx:configRequest CSRF + htmx:beforeSwap 403/422)
```

### Flow 1: Epic SMART Standalone Login & JIT Patient/MRN Linking

```text
Browser            Spring Boot App                      Epic FHIR R4 Sandbox
  |                       |                                       |
  | GET /oauth2/          |                                       |
  |  authorization/       |                                       |
  |  epic-patient         |                                       |
  |---------------------->| SmartAuthorizationRequestResolver     |
  |  302 Redirect         |  adds aud=<FHIR_R4_BASE> + PKCE S256  |
  |<----------------------|-------------------------------------->|
  |                       |      (Patient/Proxy authenticates)    |
  | GET /login/oauth2/    |                                       |
  |  code/epic-patient    |                                       |
  |---------------------->| POST /oauth2/token (+ code_verifier)  |
  |                       |  (client_secret_basic OR none/PKCE)   |
  |                       |-------------------------------------->|
  |                       | { access_token, id_token, "patient" } |
  |                       |<--------------------------------------|
  |                       | EpicPatientOidcUserService:           |
  |                       |  1. Require token "patient" claim     |
  |                       |  2. Validate OIDC id_token via JWKS   |
  |                       |     & read iss/sub/fhirUser (proxy)   |
  |                       |  3. Lookup patients.fhir_patient_id   |
  |                       |     - Miss: GET /Patient/{id}         |
  |                       |-------------------------------------->|
  |                       |       Patient JSON (MRN, name)        |
  |                       |<--------------------------------------|
  |                       |     - Upsert by MRN or insert UUID    |
  |                       |     - Refresh display_name from FHIR  |
  |                       |     - Publish PATIENT_PROVISIONED     |
  |                       |  4. Return SpineUserPrincipal         |
  |  302 /patient         |  5. SecurityAuditListener logs        |
  |<----------------------|     LOGIN_SUCCESS (REQUIRES_NEW)      |
```

### Flow 2: Event-Driven Auditing & Row Metadata

```text
Spring Security Events (LOGIN_SUCCESS,        Domain Events
LOGIN_FAILURE, LOGOUT, ACCESS_DENIED)         (PATIENT_PROVISIONED)
                  \                                  /
                   v                                v
             +--------------------------------------------+
             | SecurityAuditListener (@EventListener)     |
             | -> allowlisted metadata only; NO tokens    |
             +---------------------+----------------------+
                                   |
                                   v
             +--------------------------------------------+
             | AuditService (@Transactional(REQUIRES_NEW))|
             | -> inserts append-only audit_events row    |
             +---------------------+----------------------+
                                   |
                                   v
                        PostgreSQL: audit_events
                        (actor_subject != patient_id OK)
```

### Flow 3: JTE, Tailwind v3.4, Self-Hosted Fonts & Production Fingerprinting

```text
  src/main/css/app.css + tailwind.app.config.js (imports ./tailwind.config.js)
  + package.json (@fontsource/* + material-symbols) + src/main/jte/**/*.jte
                                   |
         frontend-maven-plugin (.frontend-tools/node cached outside target/)
                                   |
          +------------------------+------------------------+
          v                                                 v
  target/classes/static/css/app.css         target/classes/static/fonts/*.woff2
                  \                                         /
                   +-------------------+-------------------+
                                       |
              +------------------------+------------------------+
              v                                                 v
    [dev profile on :8085]                            [default / prod profile]
    - gg.jte.developmentMode=true                     - gg.jte.usePrecompiledTemplates=true
    - tailwindcss --watch                             - resource chain + content hashing
    - chain.enabled=false, cache.period=0             - PageContext.assets().url(...)
    - IntelliJ Compound Run Config (.run/)            - /css/app-<md5>.css, /fonts/*-<md5>
    - Manual refresh (F5), no browser-sync            - CssLinkResourceTransformer + max-age=365d
```

## Decisions

1. **JTE `3.2.5` (`jte-spring-boot-starter-4` + `jte-maven-plugin`) replacing Thymeleaf**
   - *Rationale:* Explicit `@param` signatures catch missing/wrong-typed data at compile time and clearly document each view's data contract if Jefferson teams later replace server-rendered views with React/Angular. `usePrecompiledTemplates=true` runs in `prod`/CI/tests; `developmentMode=true` gives zero-restart reload in `dev`.
   - *Supporting helpers (Brian Douglas JTE patterns):* `@ControllerAdvice` exposes a single `PageContext(i18n, csrf, assets, currentUser)` record so templates stay concise; `csrfHiddenInput.jte` supports non-JS form fallback; `ValidationHelper` wraps `BindingResult` for HTTP `422` validation fragments.

2. **Spring Boot `4.2.1` on Java 25 LTS with HAPI FHIR client only**
   - *Rationale:* Java 25 is the installed LTS baseline and Boot `4.2.1` (Spring Framework `7.1`, Spring Security `7.2`) is the latest `4.2.x` release with the longest support window and latest security/bug fixes. Using only `hapi-fhir-client` and `hapi-fhir-structures-r4` (not `hapi-fhir-spring-boot-starter`) isolates HAPI's Jackson 2 (`com.fasterxml.jackson.*`) from Boot 4's Jackson 3 (`tools.jackson.*`). Verified early with a WireMock smoke test.

3. **Orthogonal Profile Matrix (`prod`/`dev` x `epic`/`mock`)**
   - *Rationale:* Separating environment from auth/FHIR backend lets `dev,epic` exercise real Epic Patient Standalone OAuth2 alongside mock Surgeon & Navigator personas (without needing Epic Backend Services `private_key_jwt` setup yet), while `dev,mock` runs 100% offline. `ProfileSafetyValidator` fails fast on startup if `mock` is active without `dev`.
   - *Matrix:*

     | Active Profiles | Environment | Patient Auth | Surgeon / Navigator Auth | Asset Fingerprinting | Session Timeout |
     |---|---|---|---|---|---|
     | default (`prod`) | prod | Epic OAuth2 | Disabled until Entra/Backend Services | ON (`365d`) | `15m` (HIPAA) |
     | `dev,mock` | dev | Mock (`Elena Vance`) | Mock (`Dr. Thorne`, `Navigator`) | OFF (`0`) | `30m` |
     | `dev,epic` | dev | Epic OAuth2 | Mock (`Dr. Thorne`, `Navigator`) | OFF (`0`) | `30m` |
     | `mock` (no `dev`) | invalid | Startup fails fast | Startup fails fast | - | - |

4. **`frontend-maven-plugin` + Self-Hosted Fonts, NO `browser-sync`**
   - *Rationale:* Dropping `browser-sync` keeps everything natively on `http://localhost:8085`, eliminating `:3000` vs. `:8085` OAuth cookie mismatches and hundreds of transitive npm packages. Node/npm cache lives in `.frontend-tools/` (outside `target/`). `tailwind.app.config.js` imports the untouched `tailwind.config.js` and scans `src/main/jte/**/*.jte` + `src/main/resources/static/js/**/*.js`. Bundling `@fontsource/wix-madefor-display`, `@fontsource/instrument-sans`, `@fontsource/red-hat-mono`, and `material-symbols` via npm copies `.woff2` files into `target/classes/static/fonts/` with zero external CDN requests.

5. **HTMX Error Contract, Strict CSP & HIPAA Session Hygiene**
   - *Rationale:* Standard `302 -> /login` redirects break HTMX swaps by embedding the login page inside partial targets. `HtmxAuthenticationEntryPoint` returns `401` + `HX-Redirect: /login`; `HtmxAccessDeniedHandler` returns `403` + `HX-Retarget: #global-alert`, `HX-Reswap: innerHTML`, and an inline alert snippet. External `/js/app.js` attaches `htmx:configRequest` (CSRF header) and `htmx:beforeSwap` (`shouldSwap = true` for `403`/`422`). `<meta name="htmx-config" content='{"includeIndicatorStyles": false, "allowEval": false}'>` plus `.htmx-indicator` CSS rules allow strict `Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'` alongside `X-Frame-Options: DENY`. Cookies use `HttpOnly`, `SameSite=Lax` (required for OAuth2 cross-site callback from `fhir.epic.com`), and `Secure=true` outside `dev`. Idle timeout defaults to `15m` in `prod` (`45 CFR § 164.312(a)(2)(iii)` Automatic Logoff) and `30m` in `dev`; `offline_access` is omitted for MVP; upstream FHIR `401` invalidates the session.

6. **Surrogate UUID `patients.id` + FHIR-Refreshed `display_name` + Dual-Layer Auditing**
   - *Rationale:* Supports MyChart proxy logins (keyed on token `"patient"` claim, never `id_token.sub`), converges pre-created MRN rows on login, prepares for Phase 2 HL7 v2 MRN (`PID-3`) matching, and keeps `display_name` consistent locally (refreshed on every FHIR `Patient` fetch). JPA `@EnableJpaAuditing` stamps row metadata; `SecurityAuditListener` + `AuditService` (`REQUIRES_NEW`) writes append-only `audit_events` for login/failure/logout/`403`/provisioning.

7. **Confidential or Public PKCE `S256` Epic OAuth2 Client**
   - *Rationale:* When `EPIC_CLIENT_SECRET` is provided, register `client_secret_basic` + PKCE `S256`; when blank, fall back to public PKCE-only (`none`). Always send `aud=<fhir-base-url>` and validate OIDC `id_token` signatures against Epic's configured `jwk-set-uri`. `POST /logout` removes the server-side `OAuth2AuthorizedClient` tokens before invalidating the session.

8. **Asset Fingerprinting via `PageContext.assets().url(...)` (`ResourceUrlProvider`)**
   - *Rationale:* Unlike Thymeleaf, JTE does not auto-rewrite static URLs through `ResourceUrlEncodingFilter`. Wrapping Spring's `ResourceUrlProvider` inside `AssetUrlHelper` gives every `.jte` template explicit, type-safe content-hash resolution (`${page.assets().url("/css/app.css")}` -> `/css/app-<hash>.css` in `prod`, `/css/app.css` in `dev`).

9. **Lean 4-Tool Quality & Null-Safety Stack (JSpecify + Error Prone/NullAway, Spotless Palantir, ArchUnit, Javadoc Doclint)**
   - *Rationale:* Spring Boot 4 / Spring Framework 7 natively uses JSpecify. Pairing **JSpecify + Error Prone + NullAway** (`JSpecifyMode=true`, `AnnotatedPackages=edu.jefferson.spine`, `HandleTestAssertionLibraries=true`), **Spotless** with **Palantir Java Format** (4-space indentation, auto-fixable via `./mvnw spotless:apply`), **ArchUnit**, and **`maven-javadoc-plugin`** doclint provides high-signal compile-time checks without the overlapping noise and maintenance burden of Checkstyle + PMD + SpotBugs. Because JSpecify `@NullMarked` does **not** cascade to subpackages, every package under `edu.jefferson.spine` has its own `package-info.java` verified by ArchUnit. Scoping `AnnotatedPackages=edu.jefferson.spine` excludes JTE-generated classes under `gg.jte.generated.*`. JPA entities use constructor initialization or explicit `@Nullable` annotations for database-generated or nullable columns so NullAway stays strict without disabling checks globally. Documentation rules in `AGENTS.md` mandate Javadoc provenance (live Epic FHIR vs. local PostgreSQL vs. cached/refreshed), `@throws` conditions, and non-type-enforceable preconditions.

## Risks / Trade-offs

- **[Risk] Error Prone JDK 25 `--add-exports` requirements & NullAway strictness on JPA entities** -> *Mitigation:* Commit the required JDK compiler `--add-exports` flags in `.mvn/jvm.config` so Maven runs consistently across machines and CI. Use constructor injection, `HandleTestAssertionLibraries=true`, and explicit `@Nullable` (or `ExcludedFieldAnnotations` only if strictly needed for JPA proxies) so NullAway remains enabled at `ERROR` severity across `edu.jefferson.spine`.

- **[Risk] Jackson 2 (`hapi-fhir`) vs Jackson 3 (Spring Boot `4.2.1`) classpath mismatch** -> *Mitigation:* Exclude transitive server/Spring artifacts from `hapi-fhir-client` and run a WireMock-backed `FhirConfigTest` / `EpicFhirPatientGatewayTest` in the bootstrap slice; if incompatible, fall back to `spring-boot-jackson2` bridge or re-evaluate Boot `3.5.x`.
- **[Risk] Epic Sandbox `Patient` resources omitting `MR` identifier** -> *Mitigation:* Match `identifier` with `type.coding.code == "MR"`, preferring `spine.fhir.mrn-system` if configured; otherwise persist `mrn_system = NULL`, `mrn_value = NULL` and complete sign-in.
- **[Risk] Accidental exposure of `/dev/**` mock routes outside `dev`** -> *Mitigation:* Gate controller and `DevPersonaSecurityConfig` with `@Profile("dev")`, fail fast via `ProfileSafetyValidator` when `mock` is active without `dev`, and test non-`dev` profiles assert `/dev/login` and `/dev/session` cannot authenticate.
- **[Risk] Hardcoded un-fingerprinted asset URLs inside `.jte` templates** -> *Mitigation:* Route all static asset references in `layout/main.jte` through `${page.assets().url(...)}` and assert hashed URLs + `Cache-Control` headers in a `prod`-profile `MockMvcTester` test.
- **[Risk] Raw tokens or PHI leaking into `audit_events.details` or `/login?error=...`** -> *Mitigation:* Build `details` from an explicit allowlist of non-sensitive fields (`registrationId`, `authMethod`, `reasonCode`, `requestMethod`, `requestPath`, `provisioned`) and map auth exceptions to fixed safe error codes in `EpicAuthFailureHandler`.
- **[Risk] `tailwind.config.js` accidentally broken for `screens/*.html`** -> *Mitigation:* Keep `tailwind.config.js` unmodified and wrap it from `tailwind.app.config.js`.

## Epic FHIR R4 Sandbox Setup & Migration Plan

### Epic Sandbox App Registration Checklist (External Manual Step)
1. Sign in / register at `https://fhir.epic.com` and create a **Patients** (Standalone Launch) app.
2. **SMART Version / OAuth:** R4, PKCE `S256` (either Confidential with `client_secret_basic` or Public PKCE-only).
3. **Redirect URI:** `http://localhost:8085/login/oauth2/code/epic-patient` (no `:3000` redirect needed since `browser-sync` is dropped).
4. **Selected Incoming R4 APIs (Phase 1 Read-Only):** `Patient.Read`, `Appointment.Search`, `ServiceRequest.Search`, `DiagnosticReport.Search`, `Procedure.Search`, `MedicationRequest.Search`, `Observation.Search` (do **not** request `offline_access`).
5. **Runtime Environment Variables (never committed):**
   - `EPIC_CLIENT_ID`
   - `EPIC_CLIENT_SECRET` *(optional — omit for public PKCE-only sandbox app)*
   - `SPINE_FHIR_BASE_URL` *(defaults to `https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4`)*
   - `SPINE_FHIR_MRN_SYSTEM` *(optional override; blank accepts any `MR` identifier system in sandbox)*
   - `SPINE_SESSION_TIMEOUT` *(optional — defaults to `15m` in `prod`, `30m` in `dev`)*
   - `SERVER_PORT` *(optional — defaults to `8085`)*
6. **Future Surgeon View Note:** Live clinician-side FHIR reads will add a second Epic **Backend Services** (`client_credentials` + `RS384` `private_key_jwt` + JWKS) registration in a later change; for now `dev,epic` provides mock Surgeon & Navigator logins alongside real Epic Patient OAuth2.

### Database Rollback Strategy
- `V1__create_identity_and_audit.sql` creates only `patients` and `audit_events`. Local rollback drops the Docker volume (`docker compose down -v`). Future production rollbacks use forward-fix Flyway migrations.
