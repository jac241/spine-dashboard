# patient-physical-therapy Specification

## Purpose

Delivers the read-only Patient Physical Therapy experience across a live summary card on `/patient` and a dedicated `/patient/physical-therapy/sessions` view backed by live Epic FHIR R4 `Appointment` and `ServiceRequest` reads (with demo HAPI parity), stateless completed-session pagination, configurable outpatient PT classification, and disabled write/relief preview controls without fabricated clinical data.

## Requirements

### Requirement: Rails-Style Physical Therapy REST Endpoints and Content Negotiation
The system SHALL expose two `ROLE_PATIENT` endpoints under `/patient/physical-therapy`: singular resource `GET /patient/physical-therapy/summary` for the `/patient` summary card HTMX fragment (redirecting non-HTMX direct requests to `/patient`) and collection resource `GET /patient/physical-therapy/sessions` with content negotiation. Both endpoints SHALL resolve patient identity strictly from the server-side session principal and ignore any client-supplied `patientId`.

#### Scenario: Summary endpoint returns HTMX fragment and redirects direct browser visits
- **WHEN** an authenticated patient requests `GET /patient/physical-therapy/summary` with `HX-Request: true`
- **THEN** the server responds with HTTP `200` and the `#pt-summary` card fragment linking to `/patient/physical-therapy/sessions`
- **WHEN** an authenticated patient navigates directly to `GET /patient/physical-therapy/summary` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient`

#### Scenario: Sessions endpoint serves instant shell on direct navigation and hydrates via HTMX
- **WHEN** an authenticated patient opens `GET /patient/physical-therapy/sessions` without `HX-Request: true`
- **THEN** the server responds immediately with HTTP `200`, the contextual sub-page shell, and an accessible loading skeleton carrying `hx-get="/patient/physical-therapy/sessions"` and `hx-trigger="load"` without executing outbound FHIR calls
- **WHEN** the browser requests `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** the server runs the FHIR PT read pipeline and returns the full PT content fragment (summary card, disabled log form, upcoming visits, first page of completed sessions, or referral/empty state)

#### Scenario: Unauthenticated HTMX calls emit 401 and client patientId is ignored
- **WHEN** an unauthenticated caller sends `HX-Request: true` to `GET /patient/physical-therapy/summary` or `GET /patient/physical-therapy/sessions`
- **THEN** the server responds with HTTP `401` and `HX-Redirect: /login`
- **WHEN** an authenticated patient sends `GET /patient/physical-therapy/sessions?patientId=other-patient` with `HX-Request: true`
- **THEN** the server ignores the query parameter and loads data strictly for the session principal's `fhirPatientId`

### Requirement: Stateless Pagination of Completed Physical Therapy Sessions
`GET /patient/physical-therapy/sessions?completed=true&page={n}` (with `HX-Request: true`) SHALL return the next stateless page of completed (`fulfilled`) PT session cards (default page size `5`, configurable via `spine.outpatient.pt.completed-page-size`) sorted newest-first and numbered reverse-chronologically from the total completed sessions in the lookback window (`Visit #N` down to `Visit #1`), plus an updated `"Show More (N remaining)"` button that is omitted on the final page.

#### Scenario: First page renders up to 5 newest sessions with Show More count
- **WHEN** an authenticated patient has 12 completed (`fulfilled`) PT appointments in the lookback window and loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Completed Sessions displays `Visit #12` through `Visit #8` newest-first alongside a `"Show More (7 remaining)"` button targeting `GET /patient/physical-therapy/sessions?completed=true&page=2`

#### Scenario: Subsequent page appends next slice and removes Show More on final page
- **WHEN** the patient requests `GET /patient/physical-therapy/sessions?completed=true&page=2` with `HX-Request: true`
- **THEN** the server returns `Visit #7` through `Visit #3` and a `"Show More (2 remaining)"` button targeting `page=3`
- **WHEN** the patient requests `GET /patient/physical-therapy/sessions?completed=true&page=3` with `HX-Request: true`
- **THEN** the server returns `Visit #2` and `Visit #1` with no `"Show More"` button

#### Scenario: Invalid or out-of-range page numbers degrade safely
- **WHEN** a caller supplies `page=0`, a negative page, or a page beyond the last slice on `?completed=true&page={n}`
- **THEN** the server treats non-positive values as page `1` and returns an empty slice with no `"Show More"` button beyond the final page

### Requirement: Concurrent Live Epic FHIR R4 Physical Therapy Read Strategy
All PT FHIR reads SHALL route through `FhirOutpatientGateway` and `FhirCallContext` using existing Phase 1 read-only scopes (no `patient/Encounter.read`, no `Procedure` queries). `Appointment` searches SHALL query `service-category=appointment` with `status=booked,arrived,checked-in,fulfilled` and `date=ge{today - lookbackDays}` (default `180`), cancelling siblings on HTTP `401` and rendering calm retry banners on non-`401` failures.

#### Scenario: Upcoming and completed PT appointments split and enrich concurrently
- **WHEN** a patient loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Stage 1 fetches `Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in,fulfilled&date=ge{today - lookbackDays}`, splits matched PT visits into upcoming (`booked`/`arrived`/`checked-in` with effective end strictly after `Clock`, sorted ascending) and completed (`fulfilled`, sorted newest-first, ignoring `cancelled`/`noshow`), Stage 2 deduplicates `Practitioner` and `PractitionerRole` reads, and Stage 3 fetches `Location` only for visible upcoming and current-page completed PT visits

#### Scenario: ServiceRequest fallback runs only when no upcoming PT appointment exists
- **WHEN** a patient has one or more upcoming matched PT appointments
- **THEN** `ServiceRequest` is not queried
- **WHEN** a patient has zero upcoming matched PT appointments
- **THEN** `ServiceRequest?patient={id}&status=active` is queried to detect an active matching PT referral

#### Scenario: HTTP 401 invalidates session and non-401 failure renders calm retry banner
- **WHEN** any PT FHIR sub-call returns HTTP `401` (or an Epic session token is missing/expired)
- **THEN** in-flight sibling calls are cancelled, stored OAuth2 tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** any PT FHIR call fails with HTTP `500`, `503`, or a timeout
- **THEN** the endpoint renders a calm inline error banner with a `Try Again` HTMX button without leaking tokens, PHI, or raw exception messages

### Requirement: Configurable Outpatient Physical Therapy Classification and Exclusions
The system SHALL classify PT appointments and active referrals using configurable OR-match lists (`spine.outpatient.pt.classification.*`) matching all outpatient PT without requiring `"Spine"`, including exact ID overrides. Higher-precedence exclusions (`Occupational Therapy`, `OT`, `Physical Medicine`, `PM&R`, word-boundary matched when length `<= 3`) SHALL reject non-PT rehab or physiatry records.

#### Scenario: Generic outpatient Physical Therapy matches without a Spine keyword
- **WHEN** an appointment or referral mentions `"Physical Therapy"`, `"PT"`, or `"Moss-Magee"` without the word `"Spine"` and hits no PT exclusion
- **THEN** it is classified as Physical Therapy while remaining excluded from Spine Visits

#### Scenario: Higher-precedence PT exclusions reject Occupational Therapy and PM&R
- **WHEN** an appointment or referral matches `"Occupational Therapy"`, `"OT"`, `"Physical Medicine"`, or `"PM&R"` even alongside a PT keyword
- **THEN** it is excluded from Physical Therapy results
- **WHEN** a location or description contains words such as `"Total"` or `"Other"`
- **THEN** word-boundary matching for `"OT"` does not falsely exclude it

### Requirement: Contextual Sub-Page Header, Disabled Preview Controls, and Four PT States
`/patient/physical-therapy/sessions` SHALL display a contextual detail header (`<-` back to `/patient`, `Physical Therapy` title + patient subtitle, sync pill, Sign Out, and no 3-tab Demo Care-Phase Switcher). Write and relief controls (`Log PT Session` form, `+ Log Visit` button, and per-session Symptom Relief row/slider) SHALL remain visible and `disabled` with `Coming Soon` / `Not yet rated` labels and zero fabricated clinical percentages.

#### Scenario: Upcoming and completed PT state displays both sections and disabled controls
- **WHEN** a patient has upcoming and completed PT appointments (such as `Elena Vance`)
- **THEN** the summary card shows the next PT visit date/time and completed visit count with zero fabricated relief percentage, the `Log PT Session` form and `+ Log Visit` button render `disabled` with a `Coming Soon` badge and empty values, **Upcoming PT Visits** shows address/`Open in Maps`/telehealth/`PreCheck-In` conventions, and **Completed Sessions** shows paginated `Visit #N` cards with `Epic Synced` pills and disabled `Not yet rated` relief sliders

#### Scenario: Upcoming-only PT state avoids empty-records banner
- **WHEN** a patient has at least one upcoming PT visit and zero completed PT visits (such as `Robert Chen`)
- **THEN** **Upcoming PT Visits** renders the scheduled appointment and **Completed Sessions** displays `"No completed PT sessions yet"` rather than `"No Epic PT Records Found"`

#### Scenario: Unscheduled active PT referral state shows Call to Schedule CTA
- **WHEN** a patient has zero upcoming PT visits and an active matching PT referral (such as `Jordan Ellis`)
- **THEN** both the `/patient` PT summary card and `/patient/physical-therapy/sessions` show `Ready to Schedule`, the newest matching active PT referral (referring clinician and target clinic), and a `"Call to Schedule"` `tel:` link using the clinic phone or configured `spine.outpatient.pt.scheduling-phone` (defaulting to `1-800-JEFF-NOW` / `18005333669`)

#### Scenario: Zero Epic PT records state shows calm empty guidance
- **WHEN** a patient has zero upcoming PT visits, zero completed PT visits, and zero active matching PT referrals (such as `Maya Brooks`)
- **THEN** `/patient/physical-therapy/sessions` shows `Not Scheduled`, `0` visits logged, and a calm `"No Epic PT Records Found"` notice explaining that manual logging for outside PT clinics is coming soon alongside the disabled `Log PT Session` form
