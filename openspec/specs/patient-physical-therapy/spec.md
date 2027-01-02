# patient-physical-therapy Specification

## Purpose

Delivers the read-only Patient Physical Therapy experience across a live summary card on `/patient` and a dedicated `/patient/physical-therapy/sessions` view backed by live Epic FHIR R4 `Appointment` and `ServiceRequest` reads (with demo HAPI parity), stateless completed-session pagination, configurable outpatient PT classification, and disabled write/relief preview controls without fabricated clinical data.

## Requirements

### Requirement: Rails-Style Physical Therapy REST Endpoints and Content Negotiation
The system SHALL expose `ROLE_PATIENT` Rails-style endpoints under `/patient/physical-therapy`: `GET /summary` (`#show`), `GET /sessions` (`#index`), manual CRUD (`POST /sessions`, `GET /sessions/{sessionId}/edit`, `PATCH /sessions/{sessionId}`, `DELETE /sessions/{sessionId}`), and nested rating PUT endpoints (`/sessions/{sessionId}/rating`, `/epic-sessions/{fhirAppointmentId}/rating`). All routes resolve identity strictly from the server-side principal and ignore client `patientId`.

#### Scenario: Summary endpoint returns HTMX fragment and redirects direct browser visits
- **WHEN** an authenticated patient requests `GET /patient/physical-therapy/summary` with `HX-Request: true`
- **THEN** the server responds with HTTP `200` and the `#pt-summary` card fragment showing combined Epic + manual counts, latest rated relief (when present), and a link to `/patient/physical-therapy/sessions`
- **WHEN** an authenticated patient navigates directly to `GET /patient/physical-therapy/summary` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient`

#### Scenario: Sessions endpoint serves instant shell on direct navigation and hydrates via HTMX
- **WHEN** an authenticated patient opens `GET /patient/physical-therapy/sessions` without `HX-Request: true`
- **THEN** the server responds immediately with HTTP `200`, the contextual sub-page shell, and an accessible loading skeleton carrying `hx-get="/patient/physical-therapy/sessions"` and `hx-trigger="load"` without executing outbound FHIR calls
- **WHEN** the browser requests `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** the server runs the FHIR PT read pipeline merged with local PostgreSQL rows and returns the full PT content fragment (summary card, interactive log form, embedded location autocomplete suggestions, upcoming visits, first page of merged completed sessions, or referral/empty state)

#### Scenario: Manual session CRUD routes swap full `#pt-sessions` fragment or return `422`/`404`
- **WHEN** an authenticated patient submits valid `POST /patient/physical-therapy/sessions`, `PATCH /patient/physical-therapy/sessions/{sessionId}`, or `DELETE /patient/physical-therapy/sessions/{sessionId}` with `HX-Request: true`
- **THEN** the server returns HTTP `200` with the refreshed `#pt-sessions` content fragment so visit numbering, summary stats, status, and location autocomplete stay consistent
- **WHEN** validation fails on `POST /sessions` or `PATCH /sessions/{sessionId}`
- **THEN** the server returns HTTP `422` with the form partial containing inline field errors
- **WHEN** `GET /sessions/{sessionId}/edit`, `PATCH /sessions/{sessionId}`, `DELETE /sessions/{sessionId}`, or `PUT /sessions/{sessionId}/rating` targets a missing or another patient's `sessionId`
- **THEN** the server returns HTTP `404` without exposing or mutating the row

#### Scenario: Nested rating endpoints swap single card plus out-of-band overview relief stat
- **WHEN** an authenticated patient sends a valid `PUT /patient/physical-therapy/sessions/{sessionId}/rating` or `PUT /patient/physical-therapy/epic-sessions/{fhirAppointmentId}/rating` with `HX-Request: true`
- **THEN** the server returns HTTP `200` with the updated completed session card partial and an `hx-swap-oob` fragment refreshing the top overview card's latest rated relief readout without resetting scroll position or pagination

#### Scenario: Unauthenticated HTMX calls emit 401 and client patientId is ignored
- **WHEN** an unauthenticated caller sends `HX-Request: true` to any `/patient/physical-therapy/**` endpoint
- **THEN** the server responds with HTTP `401` and `HX-Redirect: /login`
- **WHEN** an authenticated patient sends `GET /patient/physical-therapy/sessions?patientId=other-patient` with `HX-Request: true`
- **THEN** the server ignores the query parameter and loads data strictly for the session principal's `patientUuid` and `fhirPatientId`

### Requirement: Stateless Pagination of Completed Physical Therapy Sessions
`GET /patient/physical-therapy/sessions?completed=true&page={n}` (with `HX-Request: true`) SHALL return the next page (default `5`) of merged Epic `fulfilled` and local `physical_therapy_manual_sessions` within `spine.outpatient.pt.lookback-days` (default `180`), sorted newest-first, numbered `Visit #N` down to `Visit #1`, badged `Epic Synced` or `Entered by you`, with an updated `"Show More"` button omitted on the final page.

#### Scenario: First page renders up to 5 newest sessions with Show More count
- **WHEN** an authenticated patient has 12 completed (`fulfilled`) PT appointments in the lookback window and zero manual sessions and loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Completed Sessions displays `Visit #12` through `Visit #8` newest-first alongside a `"Show More (7 remaining)"` button targeting `GET /patient/physical-therapy/sessions?completed=true&page=2`

#### Scenario: Merged first page mixes Epic and manual sessions newest-first with Show More count
- **WHEN** an authenticated patient has 12 completed (`fulfilled`) Epic PT appointments and 2 manual PT sessions within the 180-day lookback window and loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Completed Sessions displays `Visit #14` through `Visit #10` sorted newest-first across both sources (clinic-local date descending, then start/`created_at` descending, then deterministic ID) with `Epic Synced` or `Entered by you` pills alongside a `"Show More (9 remaining)"` button targeting `GET /patient/physical-therapy/sessions?completed=true&page=2`

#### Scenario: Subsequent page appends next slice and removes Show More on final page
- **WHEN** the patient requests `GET /patient/physical-therapy/sessions?completed=true&page=2` with `HX-Request: true`
- **THEN** the server returns the next 5 sessions and a `"Show More (N remaining)"` button targeting `page=3`
- **WHEN** the patient requests the final page with `HX-Request: true`
- **THEN** the server returns the remaining sessions ending at `Visit #1` with no `"Show More"` button

#### Scenario: Manual sessions older than the lookback window are excluded from pagination
- **WHEN** a patient has a manual session row with `visit_date` older than `today - lookbackDays` in PostgreSQL
- **THEN** that row is excluded from the merged count, numbering, pagination, and latest-rated relief readout

#### Scenario: Invalid or out-of-range page numbers degrade safely
- **WHEN** a caller supplies `page=0`, a negative page, or a page beyond the last slice on `?completed=true&page={n}`
- **THEN** the server treats non-positive values as page `1` and returns an empty slice with no `"Show More"` button beyond the final page

### Requirement: Concurrent Live Epic FHIR R4 Physical Therapy Read Strategy
All PT FHIR reads SHALL route through `FhirOutpatientGateway` using Phase 1 read-only scopes (no `Encounter.read` or `Procedure` queries) and merge with local `physical_therapy_manual_sessions` and `physical_therapy_epic_session_ratings`. `Appointment` searches query `service-category=appointment`, `status=booked,arrived,checked-in,fulfilled`, and `date=ge{today - lookbackDays}`; `401` cancels siblings and non-`401` errors fail the full PT fragment with a retry banner.

#### Scenario: Upcoming and completed PT appointments split and enrich concurrently
- **WHEN** a patient loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Stage 1 fetches `Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in,fulfilled&date=ge{today - lookbackDays}`, splits matched PT visits into upcoming (`booked`/`arrived`/`checked-in` with effective end strictly after `Clock`, sorted ascending) and completed (`fulfilled`, ignoring `cancelled`/`noshow`), merges completed visits with `physical_therapy_manual_sessions` in the same lookback window and overlays `physical_therapy_epic_session_ratings`, Stage 2 deduplicates `Practitioner` and `PractitionerRole` reads, and Stage 3 fetches `Location` only for visible upcoming, current-page completed Epic PT visits, and unique Epic PT location references needed for autocomplete street addresses

#### Scenario: ServiceRequest fallback runs only when no upcoming PT appointment exists
- **WHEN** a patient has one or more upcoming matched PT appointments
- **THEN** `ServiceRequest` is not queried
- **WHEN** a patient has zero upcoming matched PT appointments
- **THEN** `ServiceRequest?patient={id}&status=active` is queried to detect an active matching PT referral

#### Scenario: HTTP 401 invalidates session and non-401 failure renders calm retry banner
- **WHEN** any PT FHIR sub-call returns HTTP `401` (or an Epic session token is missing/expired)
- **THEN** in-flight sibling calls are cancelled, stored OAuth2 tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** any PT FHIR call fails with HTTP `500`, `503`, or a timeout
- **THEN** the endpoint fails the entire PT fragment with a calm inline error banner and `Try Again` HTMX button (no degraded manual-only fallback) without leaking tokens, PHI, or raw exception messages

### Requirement: Configurable Outpatient Physical Therapy Classification and Exclusions
The system SHALL classify PT appointments and active referrals using configurable OR-match lists (`spine.outpatient.pt.classification.*`) matching all outpatient PT without requiring `"Spine"`, including exact ID overrides. Higher-precedence exclusions (`Occupational Therapy`, `OT`, `Physical Medicine`, `PM&R`, `PMR`, `Physiatry`, word-boundary matched when length `<= 3`) SHALL reject non-PT rehab or physiatry records.

#### Scenario: Generic outpatient Physical Therapy matches without a Spine keyword
- **WHEN** an appointment or referral mentions `"Physical Therapy"`, `"PT"`, or `"Moss-Magee"` without the word `"Spine"` and hits no PT exclusion
- **THEN** it is classified as Physical Therapy while remaining excluded from Spine Visits

#### Scenario: Higher-precedence PT exclusions reject Occupational Therapy and PM&R
- **WHEN** an appointment or referral matches `"Occupational Therapy"`, `"OT"`, `"Physical Medicine"`, `"PM&R"`, `"PMR"`, or `"Physiatry"` even alongside a PT keyword
- **THEN** it is excluded from Physical Therapy results
- **WHEN** a location or description contains words such as `"Total"` or `"Other"`
- **THEN** word-boundary matching for `"OT"` does not falsely exclude it

### Requirement: Contextual Sub-Page Header, Interactive Logging Controls, and Five PT States
`/patient/physical-therapy/sessions` SHALL render a contextual header (back link to `/patient`, title, subtitle, sync pill, Sign Out, no 3-tab Demo Care-Phase Switcher) and active manual logging and relief controls across five statuses: `UPCOMING_AND_COMPLETED`, `UPCOMING_ONLY`, `COMPLETED_ONLY`, `REFERRAL_ACTIVE`, and `NO_RECORDS`. `"No Epic PT Records Found"` renders only on `NO_RECORDS` with zero fabricated default percentages.

#### Scenario: Upcoming and completed PT state displays interactive controls without fake percentages
- **WHEN** a patient has upcoming and completed PT visits (such as `Elena Vance` with zero saved ratings)
- **THEN** the summary card shows the next PT visit date/time and completed visit count with no fabricated relief percentage, the `+ Log Visit` button and inline `Log PT Session` form are active, **Upcoming PT Visits** shows address/`Open in Maps`/telehealth/`PreCheck-In` conventions, and **Completed Sessions** shows paginated `Visit #N` cards with `Epic Synced` pills and unrated interactive Symptom Relief controls

#### Scenario: Upcoming-only PT state avoids empty-records banner
- **WHEN** a patient has at least one upcoming PT visit and zero Epic or manual completed visits (such as `Robert Chen`)
- **THEN** **Upcoming PT Visits** renders the scheduled appointment and **Completed Sessions** displays `"No completed PT sessions yet"` rather than `"No Epic PT Records Found"`

#### Scenario: Completed-only state transitions away from No Epic PT Records Found
- **WHEN** a patient with zero upcoming visits and zero active referrals has at least one completed Epic or manual session in the 180-day window (such as `Maya Brooks` after logging her first manual session)
- **THEN** the status resolves to `COMPLETED_ONLY`, displaying `Not Scheduled`, the completed visit count, latest rated relief (when rated), and the Completed Sessions list without showing `"No Epic PT Records Found"`

#### Scenario: Unscheduled active PT referral state shows Call to Schedule CTA
- **WHEN** a patient has zero upcoming PT visits and an active matching PT referral (such as `Jordan Ellis`)
- **THEN** both the `/patient` PT summary card and `/patient/physical-therapy/sessions` show `Ready to Schedule`, the newest matching active PT referral (referring clinician and target clinic), and a `"Call to Schedule"` `tel:` link using the clinic phone or configured `spine.outpatient.pt.scheduling-phone` (defaulting to `1-800-JEFF-NOW` / `18005333669`)

#### Scenario: Zero PT records state shows calm empty guidance alongside active log form
- **WHEN** a patient has zero upcoming PT visits, zero completed Epic or manual PT sessions in the window, and zero active matching PT referrals (such as `Maya Brooks` initially)
- **THEN** `/patient/physical-therapy/sessions` resolves to `NO_RECORDS`, shows `Not Scheduled`, `0` visits, the calm `"No Epic PT Records Found"` notice, and the active `Log PT Session` form

### Requirement: Local PostgreSQL Persistence Contract for Physical Therapy Logging
PT logging SHALL persist exclusively to the two `V3__create_physical_therapy_logging.sql` tables matching `identity-and-audit-schema` with zero drift: `physical_therapy_manual_sessions` (local manual visits) and `physical_therapy_epic_session_ratings` (relief-only ratings linked to read-only Epic `Appointment.id` references).

#### Scenario: Schema provenance separates manual sessions from read-only Epic appointments
- **WHEN** a patient logs a manual PT session
- **THEN** `id`, `patient_id`, `visit_date`, `modality`, `clinic_name`, optional `therapist_name`, `relief_outcome`, `relief_percent`, and row-audit columns are persisted solely in `physical_therapy_manual_sessions` under `chk_physical_therapy_manual_relief` and `idx_physical_therapy_manual_sessions_patient_date`
- **WHEN** a patient saves a relief rating on an Epic-synced appointment
- **THEN** only `(id, patient_id, fhir_appointment_id, relief_outcome, relief_percent)` plus row-audit columns are persisted in `physical_therapy_epic_session_ratings` under `uq_physical_therapy_epic_session_ratings_patient_appt`, `chk_physical_therapy_epic_relief`, and `idx_physical_therapy_epic_session_ratings_patient` without copying Epic clinic, therapist, or date fields

#### Scenario: Deferred tables are absent
- **WHEN** the database schema is inspected after applying `V3__create_physical_therapy_logging.sql`
- **THEN** neither `pt_locations` nor `pt_relief_checkins` exists

### Requirement: Manual Physical Therapy Session Logging, Editing, and Hard Deletion
The inline `Log PT Session` form SHALL stay visible (`+ Log Visit` scrolls/focuses it), defaulting `Visit Date` to today (clinic timezone) with other fields blank/unselected. It SHALL validate the closed 8-value `PhysicalTherapyModality` enum (including `UNSURE`), `today - lookbackDays <= visit_date <= today`, required `clinicName` (`<= 255` chars), optional `therapistName` (`<= 255` chars), inline editing, and hard deletion with two-step inline confirmation.

#### Scenario: Closed 8-value modality enum includes Unsure
- **WHEN** the `Log PT Session` or edit form renders modality choices
- **THEN** it presents exactly these 8 enum-backed options: `MCKENZIE_EXTENSION_CORE` (`McKenzie Extension & Core`), `LUMBAR_STABILIZATION` (`Lumbar Stabilization`), `MANUAL_THERAPY_TRACTION` (`Manual Therapy & Traction`), `NERVE_GLIDING_SCIATIC` (`Nerve Gliding / Sciatic Mobility`), `AQUATIC_THERAPY` (`Aquatic Therapy`), `DRY_NEEDLING_SOFT_TISSUE` (`Dry Needling / Soft Tissue`), `OTHER_HOME_PROGRAM` (`Other / Home Program`), and `UNSURE` (`Unsure`)
- **WHEN** a client submits an unknown modality string
- **THEN** the server rejects the request with HTTP `422`

#### Scenario: Visit date enforces both future bound and lookback lower bound
- **WHEN** a patient submits a `visit_date` after today or earlier than `today - lookbackDays` (clinic timezone) on create or edit
- **THEN** the server rejects the submission with HTTP `422` and a clear inline validation error (matching HTML `min`/`max` attributes)

#### Scenario: Clinic name required, therapist optional, whitespace trimmed
- **WHEN** a patient submits a blank or `> 255`-character `clinicName`, or a `> 255`-character `therapistName`
- **THEN** the server returns HTTP `422` with inline field errors
- **WHEN** a patient submits a valid `clinicName` with leading/trailing spaces and a blank `therapistName`
- **THEN** `clinic_name` is saved trimmed and `therapist_name` is saved as `NULL`

#### Scenario: Inline edit and hard delete with two-step confirmation
- **WHEN** a patient clicks `Edit` on a manual session card, updates fields, and submits `PATCH /patient/physical-therapy/sessions/{sessionId}`
- **THEN** `physical_therapy_manual_sessions` is updated, `PHYSICAL_THERAPY_SESSION_UPDATED` is audited, and `#pt-sessions` refreshes
- **WHEN** a patient clicks `Delete` on a manual session card
- **THEN** external `/js/pt-logging.js` reveals inline `Confirm Delete` and `Cancel` controls (no native `window.confirm()`), and confirming issues `DELETE /patient/physical-therapy/sessions/{sessionId}`, hard-deletes the row, commits `PHYSICAL_THERAPY_SESSION_DELETED`, and refreshes `#pt-sessions`

### Requirement: Per-Session Symptom Relief Ratings and Latest-Rated Summary Metric
Epic and manual completed cards SHALL expose inline Symptom Relief controls: `IMPROVED` (`5-100%`, step `5`), `NO_CHANGE` (`0%`, slider disabled), and `WORSE` (`0%`, slider disabled). Changes save only via an explicit `Save Relief` button on dirty cards. Summary cards SHALL display the most recent rated session's relief across the merged 180-day window and omit it when zero sessions are rated.

#### Scenario: Outcome buttons couple to slider state and explicit Save Relief button
- **WHEN** a patient selects `Improved` on an unrated card or changes a rated card's outcome or slider value
- **THEN** the `Save Relief` button becomes visible and enabled without auto-saving on click or drag
- **WHEN** a patient selects `No Change` or `Worse`
- **THEN** the slider is disabled and locked to `0%`, and the server rejects any `NO_CHANGE`/`WORSE` payload with non-zero percent or `IMPROVED` payload outside `5..100` step `5` with HTTP `422`

#### Scenario: Epic rating upsert verifies FHIR ownership and keeps visit title read-only
- **WHEN** a patient submits `PUT /patient/physical-therapy/epic-sessions/{fhirAppointmentId}/rating`
- **THEN** the server validates `fhirAppointmentId` format (`[A-Za-z0-9\-\.]{1,64}`), confirms via FHIR that `{fhirAppointmentId}` is one of the authenticated patient's matched `fulfilled` PT appointments (returning `404` otherwise), upserts `physical_therapy_epic_session_ratings` without modifying the FHIR visit title, records `PHYSICAL_THERAPY_RELIEF_RATED`, and returns the updated card plus `hx-swap-oob` summary relief stat

#### Scenario: Summary cards reflect latest rated session or omit when unrated
- **WHEN** a patient has zero rated sessions in the 180-day window
- **THEN** both `/patient/physical-therapy/sessions` and `/patient` `#pt-summary` omit the relief headline readout
- **WHEN** the most recent rated session (Epic or manual, by merged chronological order) is `IMPROVED` at `40%`, `NO_CHANGE`, or `WORSE`
- **THEN** both summary cards display `+40%`, `0%`, or `Worse` respectively rather than an arithmetic average

### Requirement: Embedded Client-Side PT Location Autocomplete
Hydrated `GET /patient/physical-therapy/sessions` responses SHALL embed deduplicated `Previous PT Locations` from Epic PT appointments and `physical_therapy_manual_sessions` in the 180-day window (`Epic` winning on normalized clinic name, sorted newest-first, attaching latest therapist). Filtering, selection, and therapist auto-fill SHALL run client-side in external `/js/pt-logging.js` under strict CSP with zero per-keystroke FHIR calls.

#### Scenario: Deduplication prefers Epic entry, sorts newest-first, and auto-fills therapist
- **WHEN** a patient has visits at `"Moss-Magee PT — Center City"` in both Epic (with street address) and a manual session, plus an outside clinic `"Ivy Rehab — South Philly"`
- **THEN** the embedded autocomplete renders `"Moss-Magee PT — Center City"` once with the `Epic` badge and street address alongside `"Ivy Rehab — South Philly"` with the `Recent` badge and `Entered by you` subtitle, ordered by most recent visit date
- **WHEN** the patient focuses the clinic input, types to filter, and selects a suggestion in the browser
- **THEN** `/js/pt-logging.js` filters options client-side with zero network requests, fills `PT Clinic / Location`, and auto-fills `Therapist / Provider` with that clinic's most recent therapist

#### Scenario: Badge reflects suggestion availability and CSP forbids inline scripts
- **WHEN** at least one autocomplete suggestion exists
- **THEN** the `Log PT Session` form displays the `Epic Auto-Fill Ready` badge
- **WHEN** rendered PT HTML templates are inspected
- **THEN** zero inline `<script>` blocks and zero inline `on*` event handler attributes exist

### Requirement: Unseeded Demo Mode Persistence
When `spine.demo.enabled=true`, application startup SHALL leave `physical_therapy_manual_sessions` and `physical_therapy_epic_session_ratings` unseeded with zero fabricated relief ratings or manual visits, while persisting live mutations made during demo sessions in PostgreSQL.

#### Scenario: Demo persona starts clean and persists live logging across reloads
- **WHEN** the application starts in Demo Mode and a user signs in as `Maya Brooks`
- **THEN** `/patient/physical-therapy/sessions` initially shows `NO_RECORDS` (`0` visits, zero ratings)
- **WHEN** the user logs a manual PT session and reloads `/patient/physical-therapy/sessions`
- **THEN** the saved manual session persists from PostgreSQL and `Maya Brooks` transitions to `COMPLETED_ONLY`

### Requirement: Shared FHIR Visit Classification and Upcoming PT Card Contract
Outpatient Physical Therapy SHALL delegate appointment, referral, specialty-label, and telehealth classification to the shared `FhirVisitClassificationRules` and `FhirVisitClassifier` in `edu.jefferson.spine.fhir` (preserving `role.roles()` and `appointment.appointmentType()` inclusion matching and higher-precedence PT exclusions) and render upcoming PT visit cards through the shared `patient/components/upcomingVisitCard.jte` partial without altering routes, completed session cards, pagination, or manual logging behavior.

#### Scenario: Physical Therapy classification preserves exact inclusion and exclusion behavior
- **WHEN** `PhysicalTherapyVisitClassifier` evaluates PT appointments and active PT referrals through `FhirVisitClassifier`
- **THEN** matching results are identical to pre-refactor behavior (including `role.roles()` in specialty checks, `appointment.appointmentType()` in service-type checks, generic outpatient PT matching without `"Spine"`, and word-boundary exclusions for `OT` and `PM&R`)

#### Scenario: Upcoming PT visit card renders identically via shared JTE partial
- **WHEN** `GET /patient/physical-therapy/sessions` renders an upcoming PT appointment
- **THEN** the rendered HTML preserves the `data-pt-upcoming-card` marker and all existing address, Maps, telehealth, phone, and `MyChart PreCheck-In` conventions while completed PT session cards remain unchanged
