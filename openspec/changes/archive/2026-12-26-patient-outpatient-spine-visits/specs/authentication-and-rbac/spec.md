# Spec Delta

## Purpose

Expands Phase 1 read-only Epic SMART on FHIR R4 scopes to resolve appointment locations and provider roles, and adds a second distinct `dev,mock` patient persona for exercising the unscheduled spine referral flow offline.

## MODIFIED Requirements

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
