# demo-fhir-server Specification

## Purpose

Runs a loopback-only Distroless HAPI FHIR R4 JPA demo sidecar seeded programmatically with multi-specialty, `Clock`-relative synthetic clinical charts across all 10 Phase 1 read-only FHIR resource types, using simple lazy seeding and calm waiting/retry notices when the sidecar is starting or unavailable.

## Requirements

### Requirement: Loopback-Only HAPI FHIR R4 JPA Demo Sidecar
Local development and demo deployments SHALL define a Distroless `hapiproject/hapi` FHIR R4 JPA sidecar service (`hapi-fhir`) in `compose.yaml` using embedded ephemeral H2 storage (isolated from `spine_dashboard`'s PostgreSQL database), `hapi.fhir.fhir_version=R4`, and `hapi.fhir.client_id_strategy=ANY`. The container SHALL bind strictly to loopback (`127.0.0.1:8088:8080`, never `0.0.0.0`) and carry `org.springframework.boot.ignore=true` so Spring Boot starts immediately without waiting for HAPI to finish booting. Demo mode configuration (`DemoProperties`) SHALL expose `spine.demo.fhir-base-url` (default `http://127.0.0.1:8088/fhir`), `spine.demo.auto-seed` (default `true`), and `spine.demo.seed-connect-timeout` (default `2s`).

#### Scenario: Sidecar runs isolated on loopback with R4 client-assigned IDs
- **WHEN** `compose.yaml` is inspected or started
- **THEN** `hapi-fhir` uses a pinned `hapiproject/hapi` Distroless image configured with `hapi.fhir.fhir_version=R4`, `hapi.fhir.client_id_strategy=ANY`, embedded H2 storage, loopback port binding `127.0.0.1:8088:8080`, and label `org.springframework.boot.ignore=true`

#### Scenario: Spring Boot boots before the HAPI sidecar is reachable
- **WHEN** `hapi-fhir` is stopped or still starting and Spring Boot starts with `spine.demo.enabled=true`
- **THEN** the application finishes booting cleanly, serves `/login` and live Epic OAuth2 routes normally, and does not block startup on HAPI

### Requirement: Programmatic Multi-Specialty Demo FHIR Seed Bundle
`DemoFhirSeedBundleBuilder` SHALL programmatically construct a single atomic FHIR R4 `Bundle` (`BundleType.TRANSACTION`) using HAPI R4 model classes and an injected `Clock`, with idempotent `PUT` entries keyed by deterministic resource IDs and `Clock`-relative dates in the configured clinic timezone. The bundle SHALL populate HAPI JPA-searchable references (`Appointment.participant` including `Patient/{id}`, `Appointment.serviceCategory.coding.code` equal to `"appointment"` or `"surgery"`, `PractitionerRole.practitioner`, `ServiceRequest.subject` and `intent=ORDER`, and `subject` on clinical resources) and cover all 10 Phase 1 read-only FHIR resource types (`Patient`, `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `MedicationRequest`, `DiagnosticReport`, `Procedure`, `Observation`) with deliberate spine, PT, and non-spine/excluded noise for four patient charts:
- `Elena Vance` (`mock-elena-vance` / `MRN987654`): 2 matched upcoming spine visits (in-person MD + telehealth PA-C), excluded Primary Care, **2 upcoming Moss-Magee Spine PT** appointments, **12 completed (`fulfilled`) Moss-Magee Spine PT** appointments spread over the past ~90 days (3 pages of `5 + 5 + 2`), Pain Center, and `cancelled` spine appointments, 1 non-spine Ophthalmology surgery, plus spine and non-spine `MedicationRequest`, `DiagnosticReport`, `Observation`, and `Procedure` entries.
- `Jordan Ellis` (`mock-jordan-ellis` / `MRN654321`): 1 non-spine Primary Care appointment, older active spine referral, newest active Neurosurgery Spine referral, even-newer excluded Moss-Magee Spine PT referral, `completed` spine referral, plus spine and non-spine `MedicationRequest`, `DiagnosticReport`, `Observation`, and `Procedure` entries.
- `Robert Chen` (`mock-robert-chen` / `MRN445566`): 1 matched upcoming spine surgery (`service-category=surgery`), 1 non-spine Ophthalmology surgery, 1 matched pre-op spine clinic visit, excluded Moss-Magee Spine PT (upcoming only, zero completed) and Primary Care appointments, plus spine and non-spine `MedicationRequest` (including an anticoagulant, never auto-computed into holds), `DiagnosticReport`, `Observation`, and `Procedure` entries.
- `Maya Brooks` (`mock-maya-brooks` / `MRN778899`): 1 matched upcoming Spine Visit (`Dr. Marcus Thorne, MD`), 1 excluded Primary Care appointment, **zero PT appointments** (upcoming or completed), **zero PT referrals**, plus baseline non-PT spine/PCP `MedicationRequest`, `DiagnosticReport`, `Observation`, and `Procedure` entries.

#### Scenario: Transaction bundle is idempotent and HAPI JPA-searchable
- **WHEN** `DemoFhirSeedBundleBuilder.build()` generates the seed bundle for a fixed `Clock`
- **THEN** every entry uses `HTTPVerb.PUT` with a deterministic `{ResourceType}/{id}` URL, all `Appointment` entries include a `Patient/{id}` participant and `serviceCategory.coding.code` (`appointment` or `surgery`), all `PractitionerRole` entries reference `Practitioner/{id}`, all `ServiceRequest` entries carry `intent=ORDER` and `subject=Patient/{id}`, upcoming fixture dates are strictly after the injected `Clock`, and `Elena Vance`'s 12 `fulfilled` PT appointments fall within the past 90 days before the injected `Clock`

#### Scenario: Seed bundle populates all 10 Phase 1 read-only categories with filtering noise
- **WHEN** the seed bundle is inspected or loaded into a HAPI FHIR R4 JPA server
- **THEN** it contains `Patient`, `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, `MedicationRequest`, `DiagnosticReport`, `Procedure`, and `Observation` resources including deliberate non-spine and excluded records (Primary Care, PT, Pain Management, Ophthalmology surgery, `cancelled` visit, `completed` referral)

#### Scenario: Seed bundle includes expanded Elena PT history and zero-PT Maya Brooks chart
- **WHEN** the seed bundle is inspected for PT demo scenarios
- **THEN** `Elena Vance` includes 2 upcoming and 12 completed (`fulfilled`) Moss-Magee PT appointments over the past ~90 days, `Jordan Ellis` includes an active PT referral with 0 PT appointments, `Robert Chen` includes 1 upcoming PT appointment with 0 completed, and `Maya Brooks` (`mock-maya-brooks` / `MRN778899`) includes 1 upcoming Spine Visit with 0 PT appointments and 0 PT referrals

### Requirement: Simple Lazy Demo Seeding and Calm Outage Messaging
When `spine.demo.enabled=true` and `spine.demo.auto-seed=true`, `DemoFhirSeeder` SHALL seed the demo HAPI server lazily via a synchronized `ensureSeeded()` method guarded by an `AtomicBoolean` with zero background polling threads or `@Scheduled` loops. Once seeded, `ensureSeeded()` SHALL return `true` without issuing network calls; on a failed demo patient lookup in `POST /demo/session`, the seeder SHALL reset its seeded state (`markUnseeded()`) so the next retry can re-seed an ephemeral restarted HAPI container. When HAPI is starting or unreachable, the UI SHALL present calm, non-technical waiting/retry notices with zero stack traces or internal URLs: an inline status notice on `GET /demo/login`, a redirect to `/demo/login?error=demo_fhir_unavailable` on demo patient `POST /demo/session`, and the existing inline HTMX `Try Again` banner on `GET /patient/spine-visits`. When `spine.demo.enabled=false`, `DemoFhirSeeder` SHALL NOT be registered.

#### Scenario: Lazy seeding runs once and avoids background threads
- **WHEN** `DemoFhirSeeder.ensureSeeded()` succeeds against the demo FHIR endpoint
- **THEN** subsequent calls return `true` without sending additional `transaction` requests, and no background polling thread or scheduled task is created

#### Scenario: Demo login and session endpoints show calm notices when HAPI is unavailable
- **WHEN** the demo HAPI FHIR endpoint is unreachable during `GET /demo/login`
- **THEN** `GET /demo/login` returns HTTP `200` showing a calm waiting/retry notice (while clinician personas and live MyChart sign-in remain usable) without exposing internal URLs or stack traces
- **WHEN** a user submits `POST /demo/session` for a demo patient persona while HAPI is unreachable
- **THEN** the controller redirects to `/demo/login?error=demo_fhir_unavailable` with a localized alert banner instead of HTTP `500`, and resets seeded state so a later retry re-seeds cleanly

#### Scenario: Demo seeder is absent when demo mode is disabled
- **WHEN** `spine.demo.enabled=false`
- **THEN** `DemoFhirSeeder` is not registered as a Spring bean and no connection attempts are made to `spine.demo.fhir-base-url`

### Requirement: Pain Management Referral Seed Fixtures for Jordan Ellis
`DemoFhirSeedBundleBuilder` SHALL seed 1 active Pain Management `ServiceRequest` referral (`status=active`, targeting `Jefferson Pain Center`) and 1 `completed` Pain Management referral noise record (`status=completed`) for `Jordan Ellis` (`mock-jordan-ellis`) while keeping `Elena Vance`'s existing upcoming `Jefferson Pain Center` appointment (`Dr. Priya Nair, MD`) and leaving `Robert Chen` and `Maya Brooks` with zero Pain appointments or referrals.

#### Scenario: Demo personas cover all three Pain Management visit states
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainVisitService`
- **THEN** `Elena Vance` resolves to `VISIT_SCHEDULED` (1 upcoming `Jefferson Pain Center` visit), `Jordan Ellis` resolves to `READY_TO_SCHEDULE` (selecting the active Pain referral and ignoring the `completed` Pain referral), and `Robert Chen` and `Maya Brooks` resolve to `NOT_SCHEDULED` without affecting existing Spine Visits or Physical Therapy persona counts

### Requirement: Expanded Pain Management Procedure Seed Fixtures for Elena Vance
`DemoFhirSeedBundleBuilder` SHALL seed `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `status=completed`, `-45d`, performer `Dr. Priya Nair, MD`, location `Jefferson Pain Center`) for `Elena Vance` (`mock-elena-vance`) while preserving `mock-proc-elena-esi` and `mock-proc-elena-colonoscopy`, bringing her seeded `Procedure` count from 2 to 3.

#### Scenario: Demo personas cover populated and empty Pain Procedures states
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainProcedureService`
- **THEN** `Elena Vance` resolves to 2 matched pain procedures sorted newest-first (`Diagnostic L4–L5 Medial Branch Block` then `Lumbar Epidural Steroid Injection`, excluding `Screening Colonoscopy`), `Robert Chen` matches `Discogram` while excluding `Appendectomy`, and `Jordan Ellis` and `Maya Brooks` resolve to 0 matched pain procedures

### Requirement: Expanded Pain Management Medication Seed Fixtures
`DemoFhirSeedBundleBuilder` SHALL tag all seeded `MedicationRequest` resources with `category=community`, enrich `Elena Vance` with 2 active and 2 non-active pain medications with `Clock`-relative `authoredOn`, dosage instructions, and requester display while preserving `Apixaban` and `Atorvastatin`, and replace `Maya Brooks`'s `Ibuprofen` with `Vitamin D3 1000 IU` for empty-state demo coverage.

#### Scenario: Elena Vance exercises active, non-active, and excluded filtering while Maya Brooks exercises the empty state
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainMedicationService`
- **THEN** `Elena Vance` returns 2 matched active pain medications (`Gabapentin 300 mg oral capsule` and `Meloxicam 15 mg oral tablet`) sorted by descending `authoredOn` with dosage instructions, `authoredOn`, and prescriber display while filtering out `Methylprednisolone Dosepak` (`completed`), `Cyclobenzaprine 5 mg oral tablet` (`stopped`), `Apixaban (Eliquis) 5 mg oral tablet`, and `Atorvastatin 20 mg oral tablet`
- **AND** `Maya Brooks` carries `mock-med-maya-vitamind` (`Vitamin D3 1000 IU oral capsule`) and `mock-med-maya-cetirizine` (both `category=community`) and resolves to 0 matched active pain medications
