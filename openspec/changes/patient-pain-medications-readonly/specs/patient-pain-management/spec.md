# Spec Delta

## ADDED Requirements

### Requirement: Independent Read-Only Pain Medications Endpoint and Slot
The system SHALL expose `GET /patient/pain-management/medications` (`ROLE_PATIENT`, `PatientPainMedicationsController#index`) returning the `#pain-medications` HTMX fragment for `HX-Request: true` and redirecting (`302`) to `/patient/pain-management` for direct non-HTMX visits. `patient/painManagement/shell.jte` SHALL render an independent `#pain-medications` HTMX slot (`hx-trigger="load"`) in place of the muted Medications Coming Soon card, resolving identity strictly via `PatientFhirCallContextResolver` and ignoring client `patientId`.

#### Scenario: Shell loads Medications independently from Visits and Procedures
- **WHEN** an authenticated patient opens `GET /patient/pain-management`
- **THEN** the instant shell renders `#pain-medications` wired to `hx-get="/patient/pain-management/medications"` (`hx-trigger="load"`) alongside `#pain-visits` and `#pain-procedures` without executing outbound FHIR calls during shell render

#### Scenario: Medication outage isolates failure to `#pain-medications`
- **WHEN** `GET /MedicationRequest?patient={id}` fails with HTTP `500`, `503`, or a timeout
- **THEN** `#pain-medications` renders a calm inline error banner with an HTMX `Try Again` button (`hx-disabled-elt="this"` and spinner) without failing `#pain-visits` or `#pain-procedures` or leaking tokens, PHI, or raw exception text

#### Scenario: HTTP 401 invalidates session and direct non-HTMX requests redirect
- **WHEN** `GET /MedicationRequest?patient={id}` returns HTTP `401` (or Epic token is missing/expired)
- **THEN** tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/medications` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management`

### Requirement: Configurable Spine Pain Medication Classification and Clinical Safety
`PainMedicationClassifier` SHALL filter FHIR R4 `MedicationRequest` resources using configurable keyword lists (`spine.outpatient.pain.medications.keywords` and higher-precedence `exclusions`), exclude non-pain maintenance medications, and SHALL NEVER auto-compute anticoagulant or medication holds solely from `MedicationRequest` records. Medication cards SHALL badge `Epic Synced` with status (`Active`, `Completed`, `Stopped`) and SHALL NOT fabricate relief ratings or side-effect notes.

#### Scenario: Pain medications match while statins, antihistamines, and anticoagulants are excluded
- **WHEN** `GET /MedicationRequest?patient={id}` returns `Gabapentin 300 mg`, `Methylprednisolone Dosepak`, `Meloxicam 15 mg`, `Cyclobenzaprine 5 mg`, `Apixaban (Eliquis) 5 mg`, and `Atorvastatin 20 mg`
- **THEN** only the four spine pain medications are displayed while `Apixaban` and `Atorvastatin` are excluded, and zero hold/stop instructions are computed or rendered

#### Scenario: Read-only medication cards display authentic FHIR fields without fabricated ratings
- **WHEN** `Elena Vance` loads `#pain-medications`
- **THEN** each card shows medication display text, dosage instruction (when present in FHIR), status pill (`Active`, `Completed`, or `Stopped`), and `Epic Synced` badge, with zero fabricated `"Partial Relief"` / `"Significant"` ratings or clickable rating-cycle buttons
- **WHEN** a patient has zero matched Epic pain medications
- **THEN** `#pain-medications` displays a calm empty notice (`"No pain medications synced from Epic yet"`)
