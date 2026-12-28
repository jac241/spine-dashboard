# Spec Delta

## MODIFIED Requirements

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
