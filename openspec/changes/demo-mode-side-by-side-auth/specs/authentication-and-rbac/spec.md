# Spec Delta

## MODIFIED Requirements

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

## RENAMED Requirements

- FROM: `### Requirement: Dev-Only Mock Persona Authentication`
- TO: `### Requirement: Side-by-Side Demo Persona Authentication`

## MODIFIED Requirements

### Requirement: Side-by-Side Demo Persona Authentication
When `spine.demo.enabled` is `true` (default in both `dev` and `prod`), the application SHALL expose `GET /demo/login` and CSRF-protected `POST /demo/session` alongside live Epic OAuth2 login, linking `/demo/login` from `/login` below the Epic CTA. Demo persona logins SHALL use the identical PostgreSQL-backed session principal and audit trail as Epic auth (recording `authMethod: "demo_persona"` in `audit_events.details`), offering all four personas: `patient` (`Elena Vance` with scheduled Spine Visits), `patient-unscheduled` (`Jordan Ellis` with an unscheduled spine referral using a separate synthetic `fhir_patient_id` and MRN), `surgeon` (`Dr. Marcus Thorne`), and `navigator` (`Spine Care Coordinator`). Downstream FHIR gateway routing SHALL derive strictly per session from `SpineUserPrincipal.isEpicAuthenticated()` via explicit `FhirDataSource` (`EPIC` vs. `DEMO`) so live Epic sessions and demo sessions operate concurrently on the same server without cross-talk. When `spine.demo.enabled` is `false`, `/demo/login`, `/demo/session`, and mock FHIR gateways SHALL NOT be registered, and `/login` SHALL omit the demo persona link. Legacy `/dev/login` and `/dev/session` routes SHALL NOT be mapped in any environment.

#### Scenario: Demo mode enables all four personas side-by-side with Epic OAuth2 in prod and dev
- **WHEN** `spine.demo.enabled` is `true` (default) under `prod` or `dev` and a user submits `POST /demo/session` with a valid CSRF token for `patient` (`Elena Vance`), `patient-unscheduled` (`Jordan Ellis`), `surgeon`, or `navigator`
- **THEN** the session receives the matching role, redirects to `/patient`, `/surgeon`, or `/navigator`, persists distinct `patients` rows for `Elena Vance` and `Jordan Ellis` without colliding on `fhir_patient_id` or MRN, records `LOGIN_SUCCESS` with `authMethod: "demo_persona"`, and `/oauth2/authorization/epic-patient` remains active on the same server

#### Scenario: Same running server routes Epic and Demo sessions to separate FHIR gateways
- **WHEN** an Epic-authenticated patient session and a demo persona patient session both request `GET /patient/spine-visits` on the same running server instance
- **THEN** the Epic session reads live from `EpicFhirOutpatientGateway` (`FhirDataSource.EPIC`) using its server-side OAuth2 token while the demo session reads seeded data from `MockFhirOutpatientGateway` (`FhirDataSource.DEMO`) with zero outbound Epic HTTP calls

#### Scenario: Demo persona endpoints and login link are absent when demo mode is disabled
- **WHEN** `spine.demo.enabled` is `false` (`SPINE_DEMO_ENABLED=false`)
- **THEN** `GET /login` omits any link to `/demo/login`, `GET /demo/login` and `POST /demo/session` are unmapped and redirect unauthenticated callers to `/login`, and mock FHIR gateways are not registered

#### Scenario: Legacy dev persona routes are always unmapped
- **WHEN** a user requests `GET /dev/login` or `POST /dev/session` under any environment or `spine.demo.enabled` setting
- **THEN** the routes are unmapped and cannot authenticate a session
