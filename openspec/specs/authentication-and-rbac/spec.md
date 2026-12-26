# authentication-and-rbac Specification

## Purpose

Enforces orthogonal environment and auth profiles, strict three-namespace RBAC with CSRF and HTMX error handling, HIPAA-aligned session hygiene, Epic FHIR R4 Sandbox SMART Standalone OAuth2 patient sign-in with JIT patient/MRN linking, and strictly dev-only mock persona authentication.

## Requirements

### Requirement: Orthogonal Profile Taxonomy and Three-Namespace RBAC
The application SHALL separate environment profiles (`prod` default vs. `dev`) from auth/FHIR backend profiles (`epic` default vs. `mock`), failing fast on startup if `mock` is active without `dev`. It SHALL enforce separate authorization boundaries for `/patient/**` (`ROLE_PATIENT`), `/surgeon/**` (`ROLE_SURGEON`), and `/navigator/**` (`ROLE_NAVIGATOR`), with `GET /` redirecting unauthenticated users to `/login` and authenticated users to their role home.

#### Scenario: Startup fails fast if mock profile runs without dev
- **WHEN** the application starts with the `mock` profile active and `dev` inactive (e.g., `prod,mock` or `mock` alone)
- **THEN** startup fails immediately with a clear configuration error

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
- **WHEN** a client sends a `POST` request (such as `/logout` or `/dev/session`) without a valid CSRF token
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
Under `epic`, patient login SHALL use SMART Standalone OAuth2/OIDC against configurable Epic R4 endpoints with `EPIC_CLIENT_ID`, optional `EPIC_CLIENT_SECRET`, OIDC JWKS validation, `aud=<fhir-base-url>`, PKCE `S256`, and read-only scopes without `offline_access`. Phase 1 read-only scopes SHALL cover `openid`, `fhirUser`, `launch/patient`, `patient/Patient.read`, `patient/Appointment.read`, `patient/Location.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, `patient/ServiceRequest.read`, `patient/DiagnosticReport.read`, `patient/Procedure.read`, `patient/MedicationRequest.read`, and `patient/Observation.read` (keeping `patient/Condition.read` unrequested until a feature reads `Condition`). It SHALL use `client_secret_basic` when a secret is set or public PKCE-only (`none`) when blank. Tokens SHALL stay server-side, and failures SHALL redirect to `/login?error=<safe_code>` and audit `LOGIN_FAILURE`.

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

### Requirement: Dev-Only Mock Persona Authentication
Under the `dev` profile, the application SHALL expose `GET /dev/login` and `POST /dev/session` using the identical session principal and audit trail as production auth. Under `dev,mock`, it SHALL permit two distinct mock patient personas (`Elena Vance` with scheduled Spine Visits and `Jordan Ellis` with an unscheduled spine referral using a separate synthetic `fhir_patient_id` and MRN), plus Surgeon (`Dr. Marcus Thorne`) and Nurse Navigator (`Spine Care Coordinator`) personas. Under `dev,epic`, it SHALL permit mock Surgeon and Navigator personas alongside real Epic Patient OAuth2 (rejecting both mock patient personas). Outside `dev`, `/dev/**` routes SHALL NOT be mapped or reachable.

#### Scenario: dev,mock enables scheduled and unscheduled patient personas plus clinicians
- **WHEN** `dev,mock` is active and a user submits `POST /dev/session` with a valid CSRF token for `patient` (`Elena Vance`), `patient-unscheduled` (`Jordan Ellis`), `surgeon`, or `navigator`
- **THEN** the session receives the matching role, redirects to `/patient`, `/surgeon`, or `/navigator`, persists distinct `patients` rows for `Elena Vance` and `Jordan Ellis` without colliding on `fhir_patient_id` or MRN, and records `LOGIN_SUCCESS`

#### Scenario: dev,epic enables mock clinicians alongside Epic Patient OAuth2
- **WHEN** `dev,epic` is active
- **THEN** `/dev/login` offers only the mock Surgeon and Navigator personas (neither mock patient persona), `POST /dev/session` rejects mock patient personas with HTTP `403`, and real Epic Patient sign-in remains available via `/oauth2/authorization/epic-patient`

#### Scenario: Dev persona endpoints are absent outside dev profile
- **WHEN** the `dev` profile is not active (e.g., default `prod` or `epic`)
- **THEN** `GET /dev/login` and `POST /dev/session` are unmapped and cannot authenticate a session
