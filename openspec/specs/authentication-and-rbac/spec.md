# authentication-and-rbac Specification

## Purpose

Enforces orthogonal environment and auth profiles, strict three-namespace RBAC with CSRF and HTMX error handling, HIPAA-aligned session hygiene, Epic FHIR R4 Sandbox SMART Standalone OAuth2 patient sign-in with JIT patient/MRN linking, and strictly dev-only mock persona authentication.

## Requirements

### Requirement: Orthogonal Profile Taxonomy and Three-Namespace RBAC
The application SHALL separate runtime environment profiles (`prod` default vs. `dev` for JTE precompilation, asset fingerprinting, `Secure` cookies, session timeout, Docker Compose, and logging) from demo-mode configuration (`spine.demo.enabled` / `SPINE_DEMO_ENABLED`, defaulting to `true` in both `dev` and `prod` with `false` opt-out for strict Epic-only deployments). It SHALL NOT reject startup based on combining demo mode with `prod`. It SHALL enforce separate authorization boundaries for `/patient/**` (`ROLE_PATIENT`), `/surgeon/**` (`ROLE_SURGEON`), and `/navigator/**` (`ROLE_NAVIGATOR`), with `GET /` redirecting unauthenticated users to `/login` and authenticated users to their role home.

#### Scenario: Demo mode runs cleanly in both dev and prod environments
- **WHEN** the application starts under default `prod` or `dev` with `spine.demo.enabled=true` (or unset)
- **THEN** startup succeeds with both Epic OAuth2 login and demo persona authentication active side-by-side on the same server

#### Scenario: Demo mode can be disabled explicitly for strict Epic-only deployments
- **WHEN** the application starts with `SPINE_DEMO_ENABLED=false` (`spine.demo.enabled=false`)
- **THEN** startup succeeds with only Epic OAuth2 login and live Epic FHIR gateways active, and demo persona routes and mock gateways are absent

#### Scenario: Root route redirects based on authentication state and role
- **WHEN** a user requests `GET /`
- **THEN** unauthenticated visitors redirect to `/login`, and authenticated users redirect to `/patient`, `/surgeon`, or `/navigator` according to their role

#### Scenario: Unauthenticated visitor is redirected to login
- **WHEN** an unauthenticated user requests `GET /patient`, `GET /surgeon`, or `GET /navigator`
- **THEN** the response redirects to `/login`

#### Scenario: Cross-role access is denied with HTTP 403
- **WHEN** an authenticated `ROLE_PATIENT` user requests `GET /surgeon` or `GET /navigator`, or a `ROLE_SURGEON` user requests `GET /patient`
- **THEN** the application responds with HTTP `403 Forbidden` and emits an `ACCESS_DENIED` audit event

#### Scenario: Patient routes never trust client-supplied patient identifiers
- **WHEN** a patient accesses `/patient` or any future `/patient/**` endpoint
- **THEN** the active patient identity is resolved strictly from the server-side session principal rather than URL query or path parameters

### Requirement: CSRF Protection, HTMX Error Contract, and HTTP Method Support
State-changing requests (`POST`, `PUT`, `PATCH`, `DELETE`) SHALL enforce CSRF tokens for forms and HTMX headers, and support hidden `_method` overrides. For `HX-Request: true` calls, `401` SHALL return `HX-Redirect: /login`, `403` SHALL return `HX-Retarget: #global-alert` with `HX-Reswap: innerHTML` and an inline alert, and validation failures SHALL return HTTP `422` for client-side swap.

#### Scenario: State-changing request without CSRF token is rejected
- **WHEN** a client sends a `POST` request (such as `/logout` or `/demo/session`) without a valid CSRF token
- **THEN** the application rejects the request with HTTP `403 Forbidden`

#### Scenario: Valid CSRF header succeeds for HTMX requests
- **WHEN** an authenticated page submits a state-changing request carrying the CSRF token in the configured HTTP header
- **THEN** Spring Security accepts the request and processes the controller handler

#### Scenario: Expired session on HTMX request emits HX-Redirect
- **WHEN** an unauthenticated or expired client sends a request with `HX-Request: true` to a protected route
- **THEN** the response returns HTTP `401` with header `HX-Redirect: /login` instead of a `302` redirect body

#### Scenario: Forbidden HTMX request retargets to global alert container
- **WHEN** an authenticated user with the wrong role or a stale CSRF token sends a request with `HX-Request: true`
- **THEN** the response returns HTTP `403` with `HX-Retarget: #global-alert`, `HX-Reswap: innerHTML`, and an inline alert HTML fragment

### Requirement: Session Lifecycle, Security Headers, and Logout Cleanup
Idle sessions SHALL expire after `SPINE_SESSION_TIMEOUT` (`15m` in `prod`, `30m` in `dev`), using `HttpOnly` and `SameSite=Lax` cookies (`Secure` outside `dev`). Sessions and server-side Epic OAuth2 tokens SHALL be stored in PostgreSQL via Spring Session JDBC (`HttpSessionOAuth2AuthorizedClientRepository` + `Serializable` `SpineUserPrincipal`) in both `dev` and `prod` so sessions survive DevTools restarts and rolling deploys while automatically purging abandoned sessions and tokens on idle expiration. Responses SHALL send `X-Frame-Options: DENY` and a CSP restricting scripts to `'self'` and disallowing framing. Upstream FHIR `401` responses SHALL invalidate the session, delete it from PostgreSQL, and redirect to `/login?error=session_expired`. `POST /logout` SHALL purge OAuth2 tokens, delete the PostgreSQL session row, audit `LOGOUT`, and redirect to `/login?loggedOut`.

#### Scenario: Security headers and cookie flags match environment
- **WHEN** a user loads `GET /login` under `prod` (or `dev`)
- **THEN** responses include `X-Frame-Options: DENY` and `Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'`, and session cookies set `JSESSIONID`, `HttpOnly`, `SameSite=Lax`, and `Secure=true` outside `dev`

#### Scenario: Session principal and OAuth2 token round-trip cleanly through PostgreSQL
- **WHEN** an authenticated session holding a `SpineUserPrincipal` and `OAuth2AuthorizedClient` is saved via `JdbcIndexedSessionRepository` and reloaded from PostgreSQL
- **THEN** both the principal and the authorized client deserialize cleanly without loss of identity or access token

#### Scenario: Upstream FHIR 401 invalidates and deletes the persisted session
- **WHEN** an authenticated patient's Epic FHIR call returns HTTP `401`
- **THEN** the server deletes the PostgreSQL session and stored OAuth2 token, and redirects the browser to `/login?error=session_expired` (emitting HTTP `401` with `HX-Redirect: /login?error=session_expired` when `HX-Request: true`)

#### Scenario: Logout purges PostgreSQL session and tokens and audits event
- **WHEN** an authenticated user submits `POST /logout` with a valid CSRF token
- **THEN** the PostgreSQL session row and stored `OAuth2AuthorizedClient` token are deleted, a `LOGOUT` audit event is persisted, and the user is redirected to `/login?loggedOut`

### Requirement: Epic FHIR R4 Sandbox SMART Standalone Patient Launch
Epic SMART Standalone OAuth2/OIDC patient login SHALL remain registered and available regardless of `spine.demo.enabled`, targeting configurable Epic R4 endpoints with `EPIC_CLIENT_ID`, optional `EPIC_CLIENT_SECRET`, OIDC JWKS validation, `aud=<fhir-base-url>`, PKCE `S256`, and read-only scopes without `offline_access`. Phase 1 read-only scopes SHALL cover `openid`, `fhirUser`, `launch/patient`, `patient/Patient.read`, `patient/Appointment.read`, `patient/Location.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, `patient/ServiceRequest.read`, `patient/DiagnosticReport.read`, `patient/Procedure.read`, `patient/MedicationRequest.read`, and `patient/Observation.read` (keeping `patient/Condition.read` unrequested until a feature reads `Condition`). It SHALL use `client_secret_basic` when a secret is set or public PKCE-only (`none`) when blank. Tokens SHALL stay server-side, and failures SHALL redirect to `/login?error=<safe_code>` and audit `LOGIN_FAILURE`.

#### Scenario: Confidential login redirect includes PKCE S256, aud, and read-only scopes
- **WHEN** `EPIC_CLIENT_SECRET` is configured and a user visits `GET /oauth2/authorization/epic-patient`
- **THEN** the redirect targets the configured Epic authorize URL with `aud` equal to the FHIR R4 base URL, `code_challenge_method=S256`, a `code_challenge`, and read-only scopes covering `openid`, `fhirUser`, `launch/patient`, `patient/Location.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, and the other Phase 1 R4 read resources (excluding `offline_access` and `patient/Condition.read`), using `client_secret_basic` at the token endpoint

#### Scenario: Public PKCE-only mode works when client secret is blank
- **WHEN** `EPIC_CLIENT_SECRET` is blank or unset
- **THEN** the `epic-patient` OAuth2 client still enforces PKCE `S256` and authenticates to the token endpoint using client authentication method `none`

#### Scenario: Auth or callback failure redirects with safe error code
- **WHEN** Epic returns consent denial (`error=access_denied`) or the FHIR Patient lookup fails during callback
- **THEN** the user is redirected to `/login?error=<safe_code>` displaying a non-technical message without raw OAuth or FHIR exception details, and a `LOGIN_FAILURE` audit row is recorded

#### Scenario: Tokens stay server-side
- **WHEN** a patient completes the Epic OAuth2 callback and loads `GET /patient`
- **THEN** neither the rendered HTML nor any client-readable cookie contains the Epic `access_token`, `refresh_token`, or raw `id_token`

### Requirement: Just-In-Time Patient Provisioning and MRN Linking
During the Epic OAuth2 callback, the system SHALL require a top-level `patient` claim in the token response, keep the `id_token` caller identity (`iss`, `sub`, `fhirUser`) separate from the patient chart subject for MyChart proxy logins, and link the session to a local `patients` row by `fhir_patient_id` or `(mrn_system, mrn_value)`. When calling `GET /Patient/{id}` with the bearer token, it SHALL populate or refresh `display_name` and extract any `MR` identifier.

#### Scenario: Missing patient claim rejects authentication
- **WHEN** the Epic token endpoint responds without a top-level `patient` claim
- **THEN** authentication fails, redirects to `/login?error=missing_patient_context`, creates no session or `patients` row, and records a `LOGIN_FAILURE` audit event

#### Scenario: First-time login fetches FHIR Patient and inserts local row
- **WHEN** an unknown `fhir_patient_id` authenticates successfully and `GET /Patient/{id}` returns an MRN identifier and name
- **THEN** a new `patients` row is inserted with a fresh UUID, `fhir_patient_id`, `mrn_system`, `mrn_value`, `display_name`, and `last_login_at`, `PATIENT_PROVISIONED` and `LOGIN_SUCCESS` are audited, and the session principal exposes the internal UUID

#### Scenario: Pre-existing MRN row converges on patient sign-in
- **WHEN** a `patients` row already exists with the same `(mrn_system, mrn_value)` and a null `fhir_patient_id`
- **THEN** the system attaches the `fhir_patient_id` to the existing row and refreshes `display_name` rather than inserting a duplicate

#### Scenario: Proxy login separates caller identity from patient subject
- **WHEN** `id_token` carries a proxy `sub`/`fhirUser` that differs from the token response's `patient` claim
- **THEN** the session's `patientUuid` resolves to the `patient` claim's row while `audit_events` records the proxy's `sub` and `fhirUser` in actor columns

#### Scenario: Missing MRN in sandbox Patient resource still succeeds
- **WHEN** `GET /Patient/{id}` returns no identifier with coding `MR`
- **THEN** the patient row is still provisioned with null `mrn_system`/`mrn_value` and authentication completes

### Requirement: Side-by-Side Demo Persona Authentication
When `spine.demo.enabled` is `true` (default in both `dev` and `prod`), the application SHALL expose `GET /demo/login` and CSRF-protected `POST /demo/session` alongside live Epic OAuth2 login, linking `/demo/login` from `/login` below the Epic CTA. Demo persona logins SHALL use the identical PostgreSQL-backed session principal and audit trail as Epic auth (recording `authMethod: "demo_persona"` in `audit_events.details`), offering all six personas: `patient` (`Elena Vance` — scheduled Spine Visits and PT history), `patient-unscheduled` (`Jordan Ellis` — unscheduled spine and PT referrals), `patient-surgery` (`Robert Chen` — scheduled spine surgery and upcoming PT), `patient-no-pt` (`Maya Brooks` — scheduled Spine Visit, no Epic PT records), `surgeon` (`Dr. Marcus Thorne`), and `navigator` (`Spine Care Coordinator`), each patient persona using a distinct synthetic `fhir_patient_id` and MRN. Demo patient provisioning and downstream FHIR reads SHALL route through `FhirClientFactory` using `FhirCallContext.demo()` targeting `spine.demo.fhir-base-url` and SHALL NEVER attach an `Authorization: Bearer` header to demo requests. Before provisioning a demo patient, `GET /demo/login` and `POST /demo/session` SHALL call `DemoFhirSeeder.ensureSeeded()`, showing a calm waiting notice on `/demo/login` or redirecting to `/demo/login?error=demo_fhir_unavailable` if HAPI is starting or unreachable (resetting seeded state on failure so the next retry can re-seed). When `spine.demo.enabled` is `false`, `/demo/login`, `/demo/session`, and `DemoFhirSeeder` SHALL NOT be registered, `FhirClientFactory` SHALL reject `FhirDataSource.DEMO` with `IllegalStateException`, startup SHALL succeed with no HAPI server running, and `/login` SHALL omit the demo persona link. Legacy `/dev/login` and `/dev/session` routes SHALL NOT be mapped in any environment.

#### Scenario: Demo mode enables all five personas side-by-side with Epic OAuth2 and routes without bearer tokens
- **WHEN** `spine.demo.enabled` is `true` (default) under `prod` or `dev` and a user submits `POST /demo/session` with a valid CSRF token for `patient` (`Elena Vance`), `patient-unscheduled` (`Jordan Ellis`), `patient-surgery` (`Robert Chen`), `surgeon`, or `navigator`
- **THEN** the session receives the matching role, redirects to `/patient`, `/surgeon`, or `/navigator`, persists distinct `patients` rows for `Elena Vance`, `Jordan Ellis`, and `Robert Chen` without colliding on `fhir_patient_id` or MRN, records `LOGIN_SUCCESS` with `authMethod: "demo_persona"`, sends zero `Authorization` headers to the demo FHIR endpoint, and keeps `/oauth2/authorization/epic-patient` active on the same server

#### Scenario: Sixth demo persona supports Maya Brooks with zero PT records
- **WHEN** `spine.demo.enabled` is `true` and a user submits `POST /demo/session` with a valid CSRF token for `patient-no-pt` (`Maya Brooks`)
- **THEN** the session receives `ROLE_PATIENT`, redirects to `/patient`, persists a distinct `patients` row (`mock-maya-brooks` / `MRN778899`) without colliding with the other demo patients, records `LOGIN_SUCCESS` with `authMethod: "demo_persona"`, and sends zero `Authorization` headers to the demo FHIR endpoint

#### Scenario: Same running server routes Epic and Demo sessions to separate FHIR base URLs
- **WHEN** an Epic-authenticated patient session and a demo persona patient session both request `GET /patient/spine-visits` on the same running server instance
- **THEN** the Epic session calls `spine.fhir.base-url` via `FhirCallContext.epic(bearerToken)` with its server-side OAuth2 token while the demo session calls `spine.demo.fhir-base-url` via `FhirCallContext.demo()` with zero `Authorization` header

#### Scenario: Demo patient login degrades cleanly when HAPI demo server is down or restarting
- **WHEN** the demo FHIR server is unreachable or returns a connection/server error during `POST /demo/session` for any demo patient persona
- **THEN** the application redirects to `/demo/login?error=demo_fhir_unavailable` with a calm non-technical banner, resets the seeder flag for retry, and emits no HTTP `500` or raw error details

#### Scenario: Demo persona endpoints, seeder, and demo routing are rejected when demo mode is disabled
- **WHEN** `spine.demo.enabled` is `false` (`SPINE_DEMO_ENABLED=false`)
- **THEN** startup succeeds with no HAPI server running, `GET /login` omits `/demo/login`, `GET /demo/login` and `POST /demo/session` are unmapped and redirect unauthenticated callers to `/login`, `DemoFhirSeeder` is absent, and `FhirClientFactory.newClient(FhirCallContext.demo())` throws `IllegalStateException`

#### Scenario: Legacy dev persona routes are always unmapped
- **WHEN** a user requests `GET /dev/login` or `POST /dev/session` under any environment or `spine.demo.enabled` setting
- **THEN** the routes are unmapped and cannot authenticate a session
