# patient-pain-management Specification

## Purpose

Delivers the patient Pain Management experience across a live summary card on /patient and a contextual /patient/pain-management detail view backed by live Epic FHIR R4 reads (with loopback HAPI demo parity), configurable Pain Management and PM&R classification, and strictly read-only clinical fidelity.

## Requirements

### Requirement: Rails-Style Pain Management Shell, Visits, and Summary Endpoints
The system SHALL expose `ROLE_PATIENT` endpoints under `/patient/pain-management`: `GET /patient/pain-management` (instant contextual shell, zero outbound FHIR calls), `GET /patient/pain-management/visits` (HTMX `#pain-visits` fragment, `302` redirect to `/patient/pain-management` on direct non-HTMX requests), and `GET /patient/pain-management/summary` (HTMX `#pain-management-summary` fragment, `302` redirect to `/patient` on direct non-HTMX requests). All routes SHALL resolve patient identity strictly from the server-side `SpineUserPrincipal` via `PatientFhirCallContextResolver` and ignore client-supplied `patientId` parameters.

#### Scenario: Sub-page shell renders instantly with contextual header and Coming Soon roadmap cards
- **WHEN** an authenticated patient requests `GET /patient/pain-management`
- **THEN** the server validates the Epic session via `PatientFhirCallContextResolver` with zero outbound FHIR calls and responds immediately with HTTP `200`, `layout/patient.jte` in contextual mode (`<-` back link to `/patient`, title `Pain Management`, subtitle, sync pill, Sign Out, no 3-tab Demo Care-Phase Switcher), `#pain-visits` and `#pain-procedures` skeletons carrying `hx-trigger="load"` (with a single page-level calm `<noscript>` notice linking back to `/patient`), and only the muted `Coming Soon` card for `Medications Tried` below with zero fabricated clinical data

#### Scenario: Visits and summary endpoints return HTMX fragments and redirect direct browser hits
- **WHEN** an authenticated patient sends `HX-Request: true` to `GET /patient/pain-management/visits` or `GET /patient/pain-management/summary`
- **THEN** the server returns HTTP `200` with the `#pain-visits` or `#pain-management-summary` HTML fragment respectively
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/visits` or `GET /patient/pain-management/summary` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management` or `/patient` respectively

#### Scenario: Unauthenticated HTMX calls emit 401 and client patientId is ignored
- **WHEN** an unauthenticated caller sends `HX-Request: true` to any `/patient/pain-management/**` endpoint
- **THEN** the server responds with HTTP `401` and `HX-Redirect: /login`
- **WHEN** an authenticated patient sends `GET /patient/pain-management/visits?patientId=other-patient` with `HX-Request: true`
- **THEN** the server ignores the query parameter and loads data strictly for the session principal's `fhirPatientId`

### Requirement: Upcoming-Only Pain Management FHIR Read Pipeline and Error Handling
`PainVisitService` SHALL reuse Phase 1 read-only scopes and the existing 5-method `FhirOutpatientGateway` (no `Procedure`, `MedicationRequest`, or `Encounter` reads) to fetch upcoming Pain Management appointments only (`service-category=appointment`, `status=booked,arrived,checked-in`, `date=ge{today}` in the configured clinic timezone, effective end strictly after `Clock`, sorted ascending). `ServiceRequest?patient={id}&status=active` SHALL be queried only when zero upcoming matched Pain Management visits exist.

#### Scenario: Upcoming visits skip ServiceRequest fallback and enrich locations only for matches
- **WHEN** a patient has one or more upcoming matched Pain Management or PM&R visits
- **THEN** `ServiceRequest` is not queried and `Location` reads execute only for the matched upcoming Pain Management visits

#### Scenario: Zero upcoming visits trigger conditional ServiceRequest fallback
- **WHEN** a patient has zero upcoming matched Pain Management visits
- **THEN** `ServiceRequest?patient={id}&status=active` is queried and the newest active matching Pain Management referral (`authoredOn` descending) is selected while ignoring `completed` and non-pain referrals

#### Scenario: HTTP 401 invalidates session and non-401 failure renders calm retry banner
- **WHEN** any Pain Management FHIR sub-call returns HTTP `401` (or an Epic session token is missing/expired)
- **THEN** in-flight sibling calls are cancelled, stored OAuth2 tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** any Pain Management FHIR call fails with HTTP `500`, `503`, or a timeout
- **THEN** the affected `#pain-visits` or `#pain-management-summary` fragment renders a calm inline error banner with an HTMX `Try Again` button (`hx-disabled-elt="this"` and spinner) without leaking tokens, PHI, or raw exception messages

### Requirement: Configurable Pain Management and PM&R Classification with Exclusions
`PainManagementVisitClassifier` SHALL delegate to `FhirVisitClassifier` using `spine.outpatient.pain.classification.*` defaults that match Pain Management, Pain Center, Pain Medicine, Pain Clinic, Interventional Pain, Pain, PM&R, PMR, Physical Medicine, and Physiatry (plus exact `locationIds` / `practitionerIds` / `practitionerNames` overrides), while keeping raw `Anesthesiology` out of default inclusions and applying higher-precedence exclusions (`Physical Therapy`, `PT`, `Occupational Therapy`, `OT`, `Pre-Admission`, `PAT`, `Palliative`, `Hospice`, `Obstetric`).

#### Scenario: Jefferson Pain Center and PM&R injection visits match Pain Management
- **WHEN** an appointment or active referral references `"Jefferson Pain Center"`, `"Pain Management"`, `"PM&R"`, `"PMR"`, `"Physical Medicine"`, or `"Physiatry"` without hitting any exclusion
- **THEN** it is classified as a Pain Management visit or referral

#### Scenario: Raw Anesthesiology and excluded rehab/palliative visits do not match
- **WHEN** an appointment references `"Anesthesiology"` without any Pain/PM&R inclusion term
- **THEN** it is excluded from Pain Management
- **WHEN** an appointment references `"Physical Therapy"`, `"PT"`, `"Occupational Therapy"`, `"OT"`, `"Pre-Admission"`, `"PAT"`, `"Palliative"`, `"Hospice"`, or `"Obstetric"` even alongside `"Pain"`
- **THEN** higher-precedence exclusions reject it from Pain Management

### Requirement: Strictly Read-Only Visit Cards, Multi-Visit Display, and Summary Slot
Pain Management visit views SHALL remain strictly read-only in this slice (no disabled `+ Outside Visit` button and zero placeholder procedure or medication counts), reuse `upcomingVisitCard.jte` (plain-text address, `Open in Maps`, `Video / Telehealth Visit`, `MyChart PreCheck-In`, clinic phone link), and display `Call to Schedule` (`spine.outpatient.pain.scheduling-phone`, defaulting to `1-800-JEFF-NOW` / `18005333669`) on referral and empty states.

#### Scenario: Single and multiple upcoming visits display appropriate headings and badges
- **WHEN** a patient has 1 upcoming matched Pain Management visit (such as `Elena Vance`)
- **THEN** `#pain-visits` uses the heading `Next Pain Visit` and renders the card via `upcomingVisitCard.jte`, and `#pain-management-summary` displays status pill `Visit Scheduled` with the visit date/time, clinician, and clinic and a link to `/patient/pain-management`
- **WHEN** a patient has `N > 1` upcoming matched Pain Management visits
- **THEN** `#pain-visits` displays heading `Upcoming Pain Visits` with a count badge and lists all `N` visits chronologically ascending, and `#pain-management-summary` highlights the earliest visit with badge `N Scheduled`

#### Scenario: Active referral and empty states show patient-friendly guidance without fake counts
- **WHEN** a patient has zero upcoming Pain Management visits and an active matching referral (such as `Jordan Ellis`)
- **THEN** both `#pain-visits` and `#pain-management-summary` show `Ready to Schedule`, the newest active referral details, and a `"Call to Schedule"` `tel:` link with zero procedure or medication counts
- **WHEN** a patient has zero upcoming visits and zero active referrals (such as `Robert Chen` or `Maya Brooks`)
- **THEN** both fragments show `Not Scheduled`, `"No upcoming pain management visits scheduled"`, and the `"Call to Schedule"` `tel:` link with no disabled write buttons and no placeholder procedure/medication counts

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
