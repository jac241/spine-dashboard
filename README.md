# MyJeffersonHealth Spine Surgery Dashboard

Hybrid **Epic FHIR R4** + **PostgreSQL** Spring Boot `4.2.1` (Java 27 with `--enable-preview`) web application built with **JTE `3.2.5`**, **HTMX**, and **Tailwind CSS v3.4** (reusing the preserved design tokens in `tailwind.config.js`).

## Prerequisites

- **Java 27** with `--enable-preview` (enabling JEP 533 `StructuredTaskScope`; JDK 28 JEP 543 finalizes the same API, so removing `--enable-preview` later requires zero API changes). Maven plugins (`maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, `spring-boot-maven-plugin`) and the committed IntelliJ `.run/` configs already pass `--enable-preview`.
- **Docker** (for local PostgreSQL and the loopback-only `hapi-fhir` demo sidecar via `compose.yaml`, plus Testcontainers integration tests)
- **No global Node.js required** — `frontend-maven-plugin` caches Node/npm inside `.frontend-tools/` (survives `./mvnw clean`).

## First-Run Setup

```bash
export JAVA_HOME=/home/jac241/.sdkman/candidates/java/current
./mvnw generate-resources
```

This downloads local Node/npm into `.frontend-tools/`, installs frontend devDependencies (`tailwindcss@3.4`, `@tailwindcss/forms`, `@tailwindcss/container-queries`, self-hosted `@fontsource/*` + `material-symbols`, `htmx.org`), copies `.woff2` assets to `target/generated-resources/frontend/static/fonts/`, and compiles minified `target/generated-resources/frontend/static/css/app.css` (which Maven copies into `target/classes/static/` for packaging and `dev` serves directly so IntelliJ `Make` never wipes it).

## Running Locally (Orthogonal Runtime & Demo Mode)

Runtime environment profiles (`prod` default vs. `dev`) are kept separate from demo mode (`spine.demo.enabled` / `SPINE_DEMO_ENABLED`, defaulting to `true` in both `dev` and `prod`). On the same running server instance, live **Epic SMART on FHIR R4 OAuth2** (`MyChart Synced`) and **`/demo/login` personas** (`Demo Mode`: `Elena Vance`, `Jordan Ellis`, `Robert Chen`, `Dr. Marcus Thorne`, `Spine Care Coordinator`) run side-by-side through the single HAPI FHIR R4 gateway layer (`FhirClientFactory` + `FhirCallContext`). Live Epic sessions route to `SPINE_FHIR_BASE_URL` with their OAuth2 bearer token; Demo sessions route to the loopback-only `hapi-fhir` R4 sidecar (`SPINE_DEMO_FHIR_BASE_URL`, default `http://127.0.0.1:8088/fhir`) with **no** `Authorization` header. Set `SPINE_DEMO_ENABLED=false` for strict Epic-only deployments with no HAPI server.

| Profile / Flag | Patient Auth | Surgeon / Navigator Auth | Asset Fingerprinting | Session Timeout |
|---|---|---|---|---|
| Default (`prod`, `SPINE_DEMO_ENABLED=true`) | Epic OAuth2 **and** `/demo/login` (`Elena Vance`, `Jordan Ellis`, `Robert Chen`) | `/demo/login` (`Dr. Thorne`, `Navigator`) | ON (`365d` cache) | `15m` (HIPAA) |
| `dev` (`SPINE_DEMO_ENABLED=true`) | Epic OAuth2 **and** `/demo/login` (`Elena Vance`, `Jordan Ellis`, `Robert Chen`) | `/demo/login` (`Dr. Thorne`, `Navigator`) | OFF (`0` cache) | `30m` |
| `prod` + `SPINE_DEMO_ENABLED=false` | Epic OAuth2 only (`/demo/login`, `DemoFhirSeeder`, & demo routing disabled) | Disabled until Entra / Backend Services | ON (`365d` cache) | `15m` (HIPAA) |

### Starting the Loopback HAPI FHIR R4 Demo Sidecar

`compose.yaml` defines a Distroless **`hapiproject/hapi:v8.12.0-1`** R4 JPA sidecar (`hapi-fhir`) backed by embedded ephemeral H2 (completely isolated from `spine_dashboard`'s PostgreSQL database), with `hapi.fhir.client_id_strategy=ANY`, bound strictly to **`127.0.0.1:8088:8080`**, and labeled `org.springframework.boot.ignore=true` so Spring Boot boots immediately without waiting on HAPI startup:

```bash
docker compose up -d hapi-fhir
```

When a user first visits `/demo/login` (or submits a demo patient persona), `DemoFhirSeeder` lazily seeds the sidecar with an idempotent FHIR R4 transaction bundle covering all 10 Phase 1 read-only resource types (`Patient`, `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `MedicationRequest`, `DiagnosticReport`, `Procedure`, `Observation`) including deliberate non-spine/excluded noise for live `SpineVisitClassifier` filtering. If HAPI is still starting or temporarily unreachable, `/demo/login` renders a calm waiting notice while clinician demos and live MyChart sign-in remain unaffected.

> **Hosted demo deployments:** Because the demo HAPI FHIR R4 sidecar is unauthenticated, always keep it on a private loopback or internal container network — never publish port `8088` (or `8080`) on `0.0.0.0` or the public internet.

### CLI (Two Terminals)

```bash
# Terminal 1: Start Spring Boot on http://localhost:8085 (auto-starts PostgreSQL via Docker Compose; run `docker compose up -d hapi-fhir` for Demo patient personas)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# Terminal 2: Watch Tailwind CSS into target/generated-resources/frontend/static/css/app.css (served directly in dev)
./mvnw frontend:npm -Dfrontend.npm.arguments="run watch:css"
```

Edit any `.jte` template or CSS class and press **`F5` / `Cmd+R`** on `http://localhost:8085` — JTE dev mode and Tailwind watch reload with zero JVM restart and no reverse proxy.

The `dev` profile binds to `0.0.0.0:8085` (dual-stack IPv4/IPv6) so it can also be accessed from other computers on your LAN or Tailscale using:
- `http://fedora:8085` (or your machine's `<hostname>:8085` / `<hostname>.local:8085`)
- `http://<lan-or-tailscale-ip>:8085` (IPv4 or bracketed IPv6)
- `http://<hostname>.<tailnet>.ts.net:8085` (Tailnet MagicDNS)

When testing patient views from other devices over plain HTTP `:8085`, use `/demo/login` under the `dev` profile (`SpineDashboard (dev)`) so all personas work without Epic OAuth2 Redirect URI changes (Epic Sandbox restricts plain `http://` callbacks to `localhost`). PostgreSQL (`127.0.0.1:5432`) and `hapi-fhir` (`127.0.0.1:8088`) in `compose.yaml` stay bound to loopback so neither is exposed on LAN or Tailscale.

### IntelliJ IDEA (One-Click Compound Config)

Shareable run configurations are committed under `.run/`:
- **`Dev + Tailwind`** — runs `SpineDashboard (dev)` + `Tailwind Watch`
- Individual configs: `SpineDashboard (dev)`, `Tailwind Watch`

## Epic FHIR R4 Sandbox Setup

1. Register a **Patients** (Standalone Launch) app at `https://fhir.epic.com`.
2. **SMART Version / OAuth:** R4, **PKCE `S256`** (Confidential with `client_secret_basic` or Public PKCE-only).
3. **Redirect URI:** `http://localhost:8085/login/oauth2/code/epic-patient`
4. **Incoming R4 APIs (Phase 1 Read-Only — do NOT request `offline_access`):**
   `Patient.Read`, `Appointment.Search`, `Location.Read`, `Practitioner.Read`, `PractitionerRole.Search`, `ServiceRequest.Search`, `DiagnosticReport.Search`, `Procedure.Search`, `MedicationRequest.Search`, `Observation.Search`
   *(Note: `patient/Condition.read` intentionally remains excluded from runtime OAuth2 scopes until a feature reads `Condition`, following HIPAA least-privilege.)*
5. Export runtime environment variables (never commit secrets):

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `EPIC_CLIENT_ID` | For `epic` login | *(empty)* | Epic sandbox OAuth2 Client ID |
| `EPIC_CLIENT_SECRET` | Optional | *(empty)* | When set, uses `client_secret_basic`; when blank, uses public PKCE-only (`none`) |
| `SERVER_PORT` | Optional | `8085` | HTTP listen port |
| `SERVER_ADDRESS` | Optional | `0.0.0.0` (`dev`) | HTTP bind address (`0.0.0.0` in `dev` enables LAN/Tailscale access) |
| `SPINE_FHIR_BASE_URL` | Optional | `https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4` | FHIR R4 base URL (also sent as OAuth2 `aud=`) |
| `SPINE_FHIR_MRN_SYSTEM` | Optional | *(empty)* | Preferred MRN OID system; blank accepts any `MR` coding system |
| `SPINE_SESSION_TIMEOUT` | Optional | `15m` (`prod`) / `30m` (`dev`) | Idle HTTP session timeout (backed by PostgreSQL via Spring Session JDBC) |
| `SPINE_DEMO_ENABLED` | Optional | `true` (`dev` & `prod`) | Enables `/demo/login`, `/demo/session`, lazy seeding, and demo HAPI FHIR routing side-by-side with Epic OAuth2; set `false` for strict Epic-only deployments |
| `SPINE_DEMO_FHIR_BASE_URL` | Optional | `http://127.0.0.1:8088/fhir` | Loopback/private-network base URL of the unauthenticated demo HAPI FHIR R4 server (never receives `Authorization` headers) |
| `SPINE_DEMO_AUTO_SEED` | Optional | `true` | Lazily sends the idempotent seed transaction bundle on first demo login access (`false` in WireMock integration tests) |
| `SPINE_DEMO_SEED_CONNECT_TIMEOUT` | Optional | `2s` | Connect timeout for lazy demo seed requests so `/demo/login` stays responsive while HAPI starts |
| `SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED` | Optional | `${SPINE_DEMO_ENABLED:true}` | Shows/hides the 3-tab Demo Preview care-phase switcher on the patient header (follows `SPINE_DEMO_ENABLED` unless overridden) |
| `SPINE_MYCHART_PORTAL_URL` | Optional | *(empty)* | When set (`http://`/`https://`), renders booked `PreCheck-In` as an external link; blank renders calm non-link hint text |
| `SPINE_OUTPATIENT_CLINIC_TIMEZONE` | Optional | `America/New_York` | Clinic timezone for `date=ge{today}` queries and display formatting |
| `SPINE_OUTPATIENT_SCHEDULING_PHONE` | Optional | `1-800-JEFF-NOW` | Plain-text fallback CTA label for unscheduled/empty Spine Visits |
| `SPINE_OUTPATIENT_SCHEDULING_PHONE_HREF` | Optional | `18005333669` | Dialable `tel:` digits matching the scheduling phone label |
| `SPINE_OUTPATIENT_CLASSIFICATION_DEPARTMENT_NAMES` | Optional | `Spine,Neurosurgery,Orthopedic Spine` | OR-match substrings on location/department display names |
| `SPINE_OUTPATIENT_CLASSIFICATION_LOCATION_IDS` | Optional | *(empty)* | OR-match exact FHIR `Location.id` overrides |
| `SPINE_OUTPATIENT_CLASSIFICATION_SPECIALTIES` | Optional | `Spine,Neurosurgery,Spinal` | OR-match substrings on `PractitionerRole` / `Appointment.specialty` |
| `SPINE_OUTPATIENT_CLASSIFICATION_SERVICE_TYPES` | Optional | `Spine` | OR-match substrings on `Appointment.serviceType` |
| `SPINE_OUTPATIENT_CLASSIFICATION_PRACTITIONER_IDS` | Optional | *(empty)* | OR-match exact FHIR `Practitioner.id` overrides (helpful for Sandbox testing) |
| `SPINE_OUTPATIENT_CLASSIFICATION_PRACTITIONER_NAMES` | Optional | *(empty)* | OR-match substrings on practitioner display names |
| `SPINE_OUTPATIENT_CLASSIFICATION_REFERRAL_KEYWORDS` | Optional | `Spine,Neurosurgery,Lumbar,Cervical,Thoracic,Radiculopathy` | OR-match substrings on `ServiceRequest` code/category/performer |
| `SPINE_OUTPATIENT_CLASSIFICATION_EXCLUSIONS` | Optional | `Physical Therapy,PT,Occupational Therapy,Pain Management,Pain Center,Anesthesiology` | Higher-precedence exclusion list (tokens of length `<= 3` match on word boundaries) |
| `SPINE_OUTPATIENT_CLASSIFICATION_TELEHEALTH_KEYWORDS` | Optional | `Telehealth,Video,Virtual,Telemedicine` | Keywords identifying video/telehealth visits |

> **Why Backend Services (`private_key_jwt`) is deferred:** Live clinician-side FHIR reads require a second Epic Backend Services app registration (RSA keypair + JWKS). With `spine.demo.enabled=true` (default), both `dev` and `prod` serve real Epic Patient Standalone OAuth2 side-by-side with `/demo/login` personas (`Elena Vance`, `Jordan Ellis`, `Robert Chen`, `Dr. Marcus Thorne`, `Spine Care Coordinator`) so every role screen can be tested immediately on the same instance. Set `SPINE_DEMO_ENABLED=false` for strict Epic-only deployments.

For a detailed step-by-step walkthrough of the Epic SMART on FHIR OAuth 2.0 / OIDC login flow and the Spring Security filter chains, see [docs/authentication-workflow.md](docs/authentication-workflow.md).

## Production Asset Fingerprinting

Under default (`prod`) configuration:
- `spring.web.resources.chain.enabled=true` and `strategy.content.enabled=true` hash `/css/**`, `/js/**`, and `/fonts/**` (with `Cache-Control: max-age=31536000, public`).
- `CssLinkResourceTransformer` rewrites relative `url("../fonts/...")` references inside `app.css` to fingerprinted font URLs.
- JTE templates resolve all static assets explicitly through `${page.assets().url("/css/app.css")}` (`AssetUrlHelper` wrapping Spring's `ResourceUrlProvider`).
- Under `dev`, fingerprinting and long-term caching are disabled so Tailwind watch edits show up immediately.

## TDD & Verification Commands

See `AGENTS.md` for Javadoc provenance, JSpecify null-safety, linter, and security standards.

```bash
# Fast inner TDD loop (skips frontend Node/Tailwind step; excludes real HAPI container IT)
./mvnw test -Dskip.frontend=true

# Opt-in end-to-end test against a real hapiproject/hapi R4 Testcontainers container
./mvnw test -Phapi-it -Dskip.frontend=true

# Auto-format Java source/tests (Spotless + Palantir Java Format)
./mvnw spotless:apply

# Javadoc doclint validation
./mvnw javadoc:javadoc -Dskip.frontend=true

# Full verification (frontend build, JTE precompile, Error Prone + NullAway, Spotless check, ArchUnit, tests, Javadoc doclint)
./mvnw verify
```
