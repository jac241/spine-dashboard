# Spec Delta

## ADDED Requirements

### Requirement: Independent Read-Only Pain Procedures Endpoint and Slot
The system SHALL expose `GET /patient/pain-management/procedures` (`ROLE_PATIENT`, `PatientPainProceduresController#index`) returning the `#pain-procedures` HTMX fragment for `HX-Request: true` and redirecting (`302`) to `/patient/pain-management` for direct non-HTMX visits. `patient/painManagement/shell.jte` SHALL render an independent `#pain-procedures` HTMX slot (`hx-trigger="load"`) in place of the muted Procedures Coming Soon card, resolving identity strictly via `PatientFhirCallContextResolver` and ignoring client `patientId`.

#### Scenario: Shell loads Procedures independently from Pain Visits
- **WHEN** an authenticated patient opens `GET /patient/pain-management`
- **THEN** the instant shell renders `#pain-procedures` wired to `hx-get="/patient/pain-management/procedures"` (`hx-trigger="load"`) alongside `#pain-visits` without executing outbound FHIR calls during shell render

#### Scenario: Procedure outage isolates failure to `#pain-procedures`
- **WHEN** `GET /Procedure?patient={id}` fails with HTTP `500`, `503`, or a timeout
- **THEN** `#pain-procedures` renders a calm inline error banner with an HTMX `Try Again` button (`hx-disabled-elt="this"` and spinner) without failing `#pain-visits` or leaking raw exception details, tokens, or PHI

#### Scenario: HTTP 401 invalidates session and direct non-HTMX requests redirect
- **WHEN** `GET /Procedure?patient={id}` returns HTTP `401` (or Epic token is missing/expired)
- **THEN** tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/procedures` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management`

### Requirement: Configurable Spine Pain Procedure Classification and Read-Only Fidelity
`PainProcedureClassifier` SHALL filter FHIR R4 `Procedure` resources using configurable OR-match inclusions (`spine.outpatient.pain.procedures.keywords`) and higher-precedence exclusions (`spine.outpatient.pain.procedures.exclusions`), sorting matched procedures newest-first by performed date/period. Cards SHALL badge `Epic Synced` and SHALL NOT fabricate relief percentages, durations, pain deltas, or interactive rating buttons.

#### Scenario: Spine pain injections match while non-spine procedures are excluded
- **WHEN** `GET /Procedure?patient={id}` returns `Lumbar Epidural Steroid Injection`, `Diagnostic L4–L5 Medial Branch Block`, `Screening Colonoscopy`, `Appendectomy`, `Screening Electrocardiogram`, and `Physical Therapy Evaluation`
- **THEN** only the lumbar epidural steroid injection and medial branch block are displayed, sorted newest-first, while Colonoscopy, Appendectomy, ECG, and Physical Therapy Evaluation are excluded

#### Scenario: Procedure cards display authentic FHIR data with zero fabricated relief metrics
- **WHEN** `Elena Vance` loads `#pain-procedures`
- **THEN** each card renders procedure title, performed date (`font-label` + `tabular-nums`), performer/location (when present in FHIR), and `Epic Synced` badge, with zero fabricated `"60% Relief"`, `"3 Weeks"`, `"8/10 -> 3/10"`, or disabled write/rating controls
- **WHEN** a patient has zero matched Epic pain procedures (such as `Jordan Ellis` or `Maya Brooks`)
- **THEN** `#pain-procedures` displays a calm empty state (`"No epidural injections or nerve blocks recorded yet"`) with zero fake rows
