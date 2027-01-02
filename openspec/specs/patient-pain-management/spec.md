# patient-pain-management Specification

## Purpose

Delivers the patient Pain Management experience across a live summary card on /patient and a contextual /patient/pain-management detail view backed by live Epic FHIR R4 reads (with loopback HAPI demo parity), configurable Pain Management and PM&R classification, and strictly read-only clinical fidelity.

## Requirements

### Requirement: Rails-Style Pain Management Shell, Visits, and Summary Endpoints
The system SHALL expose `ROLE_PATIENT` endpoints under `/patient/pain-management`: `GET /patient/pain-management` (instant contextual shell, zero outbound FHIR calls), `GET /patient/pain-management/visits` (HTMX `#pain-visits` fragment, `302` redirect to `/patient/pain-management` on direct non-HTMX requests), and `GET /patient/pain-management/summary` (HTMX `#pain-management-summary` fragment, `302` redirect to `/patient` on direct non-HTMX requests). All routes SHALL resolve patient identity strictly from the server-side `SpineUserPrincipal` via `PatientFhirCallContextResolver` and ignore client-supplied `patientId` parameters.

#### Scenario: Sub-page shell renders instantly with contextual header and Coming Soon roadmap cards
- **WHEN** an authenticated patient requests `GET /patient/pain-management`
- **THEN** the server validates the Epic session via `PatientFhirCallContextResolver` with zero outbound FHIR calls and responds immediately with HTTP `200`, `layout/patient.jte` in contextual mode (`<-` back link to `/patient`, title `Pain Management`, subtitle, sync pill, Sign Out, no 3-tab Demo Care-Phase Switcher), `#pain-visits`, `#pain-procedures`, and `#pain-medications` skeletons carrying `hx-trigger="load"`, a single page-level calm `<noscript>` notice linking back to `/patient`, and zero muted `Coming Soon` cards (`data-pain-coming-soon-section` removed) with zero fabricated clinical data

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
`PainProcedureClassifier` SHALL filter FHIR R4 `Procedure` resources using configurable inclusions (`spine.outpatient.pain.procedures.keywords`, including Sacroiliac Joint Injection, MILD, and Intracept phrases without bare `"MILD"`) and higher-precedence exclusions, sorting matches newest-first. Epic-synced cards SHALL badge `Epic Synced` without fabricated relief metrics, durations, pain deltas, or Epic rating buttons.

#### Scenario: Spine pain injections match while non-spine procedures are excluded
- **WHEN** `GET /Procedure?patient={id}` returns `Lumbar Epidural Steroid Injection`, `Diagnostic L4–L5 Medial Branch Block`, `Minimally Invasive Lumbar Decompression`, `Intracept Basivertebral Nerve Ablation`, `Sacroiliac Joint Injection`, `Mild Sedation for Screening`, `Screening Colonoscopy`, `Appendectomy`, `Screening Electrocardiogram`, and `Physical Therapy Evaluation`
- **THEN** only the lumbar epidural steroid injection, medial branch block, MILD, Intracept, and sacroiliac joint injection are displayed, sorted newest-first, while `Mild Sedation for Screening`, Colonoscopy, Appendectomy, ECG, and Physical Therapy Evaluation are excluded

#### Scenario: Procedure cards display authentic FHIR data with zero fabricated relief metrics
- **WHEN** `Elena Vance` loads `#pain-procedures`
- **THEN** each Epic-synced card renders procedure title, performed date (`font-label` + `tabular-nums`), performer/location (when present in FHIR), and `Epic Synced` badge, with zero fabricated `"60% Relief"`, `"3 Weeks"`, `"8/10 -> 3/10"`, or Epic rating controls
- **WHEN** a patient has zero matched Epic pain procedures and zero manual procedures (such as `Jordan Ellis` or `Maya Brooks` initially)
- **THEN** `#pain-procedures` displays a calm empty state (`"No epidural injections or nerve blocks recorded yet"`) alongside the active `+ Log Outside Procedure` button with zero fake rows

### Requirement: Independent Read-Only Pain Medications Endpoint and Slot
The system SHALL expose `GET /patient/pain-management/medications` (`ROLE_PATIENT`, `PatientPainMedicationsController#index`) returning the `#pain-medications` HTMX fragment for `HX-Request: true` and redirecting (`302`) to `/patient/pain-management` otherwise. `shell.jte` SHALL render `#pain-medications` (`hx-trigger="load"`) with no Coming Soon card, resolving identity strictly from the server session and ignoring client `patientId`.

#### Scenario: Shell loads Active Pain Medications independently from Visits and Procedures
- **WHEN** an authenticated patient opens `GET /patient/pain-management`
- **THEN** the instant shell renders `#pain-medications` wired to `hx-get="/patient/pain-management/medications"` (`hx-trigger="load"`) alongside `#pain-visits` and `#pain-procedures` without executing outbound FHIR calls during shell render

#### Scenario: Medication outage isolates failure to `#pain-medications`
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` fails with HTTP `500`, `503`, or a timeout
- **THEN** `#pain-medications` renders a calm inline error banner with an HTMX `Try Again` button (`hx-disabled-elt="this"` and spinner) without failing `#pain-visits` or `#pain-procedures` or leaking tokens, PHI, or raw exception text

#### Scenario: Multi-page MedicationRequest search results are collected completely
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns a paginated FHIR `Bundle` with `link[rel=next]` pages
- **THEN** all `match` entries across pages are collected and deduplicated by resource ID (skipping `include`/`outcome` entries), while `null` pages or blank `next.url` values fail closed to the calm inline error banner

#### Scenario: HTTP 401 invalidates session and direct non-HTMX requests redirect
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns HTTP `401` (or Epic token is missing/expired)
- **THEN** tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/medications` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management`

### Requirement: Configurable Spine Pain Medication Classification and Clinical Safety
`PainMedicationClassifier` SHALL filter active, non-negated (`doNotPerform != true`) `community`/`discharge` `MedicationRequest` resources using configurable `keywords` (including Schedule II opioids) and higher-precedence `exclusions`, excluding inpatient/outpatient orders (including text-only categories), skipping numeric-only displays, and never auto-computing holds. Cards SHALL show title, verbatim dosage, `authoredOn`, and prescriber without badges, pills, or ratings.

#### Scenario: Generic, brand, and Schedule II opioid pain meds match while aspirin combos, blood thinners, and maintenance meds are excluded
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns `Gabapentin 300 mg`, `Mobic 15 mg`, `Medrol Dosepak`, `Oxycodone 5 mg`, `Oxycodone-Acetaminophen 5 mg-325 mg`, `Apixaban (Eliquis) 5 mg`, `Acetaminophen / Aspirin / Caffeine`, `Dabigatran`, `Enoxaparin`, and `Atorvastatin 20 mg`
- **THEN** only `Gabapentin 300 mg`, `Mobic 15 mg`, `Medrol Dosepak`, `Oxycodone 5 mg`, and `Oxycodone-Acetaminophen 5 mg-325 mg` are displayed while `Apixaban`, aspirin combos, `Dabigatran`, `Enoxaparin`, and `Atorvastatin` are excluded, and zero app-computed hold/stop instructions are generated

#### Scenario: Non-active statuses, doNotPerform negations, inpatient/outpatient categories (including text-only), and proposal/option intents are excluded while active plan intents and 1:1 renewals are preserved
- **WHEN** upstream responses include `completed`, `stopped`, `on-hold`, `cancelled`, `draft`, or `entered-in-error` pain meds, an active `doNotPerform=true` pain med, `inpatient`-only or `outpatient`-only pain meds (including text-only `{"text":"Inpatient"}` without coding codes), `proposal`/`option` intents, an active `plan`-intent pain med, and two separate active `Gabapentin` orders (`100 mg` and `300 mg`)
- **THEN** only the active `plan`-intent pain med and both active `Gabapentin` orders (1:1 without name collapsing) are displayed, ordered by `authoredOn` descending (nulls last) then FHIR ID

#### Scenario: Contained Medication references resolve in memory without GET /Medication reads and numeric-only displays are skipped
- **WHEN** a `MedicationRequest` omits `medicationCodeableConcept` and references `#med1` inside `contained` (with or without `medicationReference.display`), or carries numeric-only `text`/`display` values (such as RxNorm `"310431"`) alongside a human-readable `coding.display`
- **THEN** classification labels and patient-facing display text resolve from `medicationReference.display` and `contained[id=med1].code` in memory without issuing `GET /Medication/{id}`
- **AND** numeric-only display candidates are skipped in favor of the next human-readable label (or omitted when none exist)

#### Scenario: Active Pain Medications cards display authentic FHIR fields without badges, pills, or fabricated ratings
- **WHEN** `Elena Vance` loads `#pain-medications`
- **THEN** the section renders heading `Active Pain Medications` with a count badge when `> 1`, and each card shows medication title, verbatim prescriber dosage instruction (`patientInstruction` preferring over `text`, when present), `authoredOn` date (`tabular-nums`, when present), and prescriber (`requesterDisplay`, when present), with zero `Epic Synced` badges, zero `Active` pills, zero fabricated relief ratings, and zero rating-cycle buttons
- **WHEN** a patient has zero matched active Epic pain medications (such as `Maya Brooks`)
- **THEN** `#pain-medications` displays a calm empty notice (`"No active pain medications synced from Epic"`)

### Requirement: Manual Outside Pain Visit CRUD and Rails Endpoints
`PatientPainVisitsController` SHALL expose `ROLE_PATIENT` endpoints `POST /patient/pain-management/visits`, `GET /patient/pain-management/visits/{visitId}/edit`, `PATCH /patient/pain-management/visits/{visitId}`, and `DELETE /patient/pain-management/visits/{visitId}` backed by `pain_management_manual_visits`, resolving ownership strictly from server-side `SpineUserPrincipal.patientUuid()`. The `+ Outside Visit` action SHALL be available in all visit states (`VISIT_SCHEDULED`, `READY_TO_SCHEDULE`, `NOT_SCHEDULED`), toggling a collapsed-by-default inline form with no `Upcoming`/`Past Visit` mode toggle — accepting `visitDate` (single range `[today - 730 days, today + 365 days]` in `clinicTimezone`, defaulting to `today`), optional `visitTime`, required trimmed `clinicName <= 255`, optional `specialistName <= 255`, and optional `notes <= 500`, with concise `Save` and neutral `Cancel` buttons carrying `hx-disabled-elt` and `@template.components.buttonSpinner()`. Manual cards SHALL omit hardcoded `"Shared with Dr. Thorne"` copy and expose inline `Edit` and two-step inline `Confirm Delete` / `Cancel` controls.

#### Scenario: Create, edit, and hard-delete persist locally with non-PHI toasts and non-HTMX redirect
- **WHEN** an authenticated patient submits a valid outside pain visit via HTMX (`visitDate` within `[today - 730d, today + 365d]`, optional `visitTime`, required trimmed `clinicName <= 255`, optional `specialistName <= 255`, optional `notes <= 500`)
- **THEN** the server persists the row in `pain_management_manual_visits`, records `PAIN_MANAGEMENT_VISIT_LOGGED` in `audit_events` with derived `visitTiming`, and returns HTTP `200` with the refreshed `#pain-visits` fragment plus a localized non-PHI `@template.components.toastOob`
- **WHEN** an authenticated patient submits a valid `POST /patient/pain-management/visits` without `HX-Request: true`
- **THEN** the server persists the row and responds with HTTP `303 See Other` redirecting to `/patient/pain-management`
- **WHEN** the patient updates or confirms inline two-step deletion of their own manual visit
- **THEN** the server updates or hard-deletes the row, records `PAIN_MANAGEMENT_VISIT_UPDATED` or `PAIN_MANAGEMENT_VISIT_DELETED`, and refreshes `#pain-visits` with a toast

#### Scenario: Validation failures return 422 and cross-patient or missing IDs return 404 before validation
- **WHEN** a patient submits a blank `clinicName`, out-of-bounds `visitDate`, malformed `visitTime`, or oversized text fields
- **THEN** the server returns HTTP `422` with inline field errors targeted at the form partial (`HX-Retarget` / `HX-Reswap`) without replacing the whole `#pain-visits` section
- **WHEN** `GET .../edit`, `PATCH`, or `DELETE` targets a missing or another patient's `visitId` (even with invalid form payload on `PATCH`)
- **THEN** ownership is checked before input validation and the server returns HTTP `404` without exposing or mutating the row

### Requirement: Date-Derived Visit Merging, Summary Integration, Embedded Autocomplete, Resilience, and Unseeded Demo Persistence
`PainVisitService` SHALL classify `pain_management_manual_visits` at read time in `clinicTimezone`, merge upcoming manual visits with Epic visits (`Epic Synced` or `Entered by you`, hiding active referrals), list past outside visits newest-first, badge manual next visits `Entered by you` on `#pain-management-summary` with a dynamic footer note, run CSP-safe clinic autocomplete, fail closed on FHIR outages, and keep Demo Mode unseeded on startup.

#### Scenario: Same-day timeless and past outside visits classify cleanly without displacing Next Pain Visit
- **WHEN** a patient logs an outside visit dated before `today` (or dated `today` with `visit_time` earlier than `currentClinicTime`)
- **THEN** the row persists in PostgreSQL, appears newest-first in the `Past Outside Visits` subsection with inline `Edit` and two-step `Delete`, and does NOT displace `Next Pain Visit` on `#pain-visits` or `#pain-management-summary`
- **WHEN** a patient logs an outside visit dated `today` with no `visit_time` (or dated after `today`)
- **THEN** it merges into upcoming visits sorted before timed visits on the same date, displays date-only when `visit_time` is absent, transitions status to `VISIT_SCHEDULED`, and hides any active Jefferson referral until removed

#### Scenario: Summary card reflects outside visits with compact badge and dynamic footer note
- **WHEN** a patient's earliest upcoming Pain visit is a manual outside log
- **THEN** `#pain-management-summary` shows status pill `Visit Scheduled` (or `N Scheduled`), a compact `Entered by you` badge next to `"Next Pain Visit"`, clinic name (plus specialist only when provided, date-only when `visit_time` is absent), and footer note `"Synced from Epic · outside visits logged"`

#### Scenario: CSP-safe client-side clinic autocomplete, collapsed form, and two-step delete
- **WHEN** rendered HTML for `/patient/pain-management/visits` is inspected
- **THEN** `+ Outside Visit` appears in every visit state with the inline form collapsed by default and containing no `Upcoming`/`Past Visit` toggle, zero inline `<script>` blocks and zero `on*` event handler attributes exist, autocomplete filtering runs in external `/js/pain-management.js` with honest `Epic` / `Recent` / `Suggested` badges (no `NPI` or `Hybrid Lookup` badges), and deletion uses inline `Confirm Delete` / `Cancel` controls rather than `window.confirm()`

#### Scenario: Epic FHIR outage fails closed on both visits and summary fragments
- **WHEN** upstream Epic FHIR fails with `FhirDataUnavailableException` for a patient who also has saved manual outside visits
- **THEN** `#pain-visits` and `#pain-management-summary` fail closed to the calm inline `Try Again` banner rather than presenting manual-only visits as the complete schedule

### Requirement: Manual Outside Pain Procedure CRUD, Exact Relief Duration, and Merged History
`PatientPainProceduresController` SHALL expose `ROLE_PATIENT` CRUD endpoints (`POST`, `GET .../edit`, `PATCH`, `DELETE`) under `/patient/pain-management/procedures` backed by short DB-only `TransactionTemplate` scopes, `PESSIMISTIC_WRITE` row locks, and atomic non-PHI audits. `PainProcedureService` SHALL merge manual and Epic procedures newest-first (`Epic Synced` vs `Entered by you`), fail closed on FHIR outages, and leave Demo Mode unseeded on startup.

#### Scenario: Logging, updating, and deleting an outside procedure persists with non-PHI toasts and non-HTMX redirect
- **WHEN** an authenticated patient submits a valid outside procedure via HTMX using any of the 9 `PainProcedureType` options (including `SACROILIAC_JOINT_INJECTION`, `MILD_PROCEDURE`, `INTRACEPT_PROCEDURE`, and `UNSURE`), `procedureDate` in `[1990-01-01, today]` (`clinicTimezone`), `PainReliefLevel`, exact duration (`Still active`, `Wore off after [N] [DAYS|WEEKS|MONTHS]`, `Not sure`, or `NO_RELIEF`), and optional `spinalLevel` (`<= 64`, trailing commas trimmed), `laterality`, `clinicName` (`<= 255`), and `performerName` (`<= 255`)
- **THEN** the row persists in `pain_management_manual_procedures`, `PAIN_MANAGEMENT_PROCEDURE_LOGGED` commits atomically in `audit_events` without PHI text, and the server returns HTTP `200` with refreshed `#pain-procedures` (merged newest-first by clinic-local calendar date descending, null Epic dates last, tie-breakers `EPIC` before `MANUAL`, timestamp desc, ID asc) + `@template.components.toastOob`
- **WHEN** an authenticated patient submits a valid `POST /patient/pain-management/procedures` without `HX-Request: true`
- **THEN** the server persists the row and responds with HTTP `303 See Other` redirecting to `/patient/pain-management`
- **WHEN** a patient edits or hard-deletes their own manual procedure
- **THEN** the server locks the row with `PESSIMISTIC_WRITE`, updates or hard-deletes it atomically with `PAIN_MANAGEMENT_PROCEDURE_UPDATED` or `PAIN_MANAGEMENT_PROCEDURE_DELETED`, and returns refreshed `#pain-procedures` + `@template.components.toastOob`

#### Scenario: Contradictory relief/duration pairs, unknown enums, or out-of-range dates return 422; foreign IDs return 404 before validation
- **WHEN** a patient submits an unknown `procedureType` or `reliefLevel`, a `procedureDate` before `1990-01-01` or after `today`, `NO_RELIEF` paired with `stillActive=true` or a duration value, `stillActive=true` paired with a duration value, a `Wore off` duration outside bounds (`DAYS 1..365`, `WEEKS 1..104`, `MONTHS 1..120`), or oversized text fields
- **THEN** the server returns HTTP `422` with inline field errors targeted at the form partial via `HX-Retarget` and `HX-Reswap: outerHTML` without clobbering `#pain-procedures`
- **WHEN** `GET .../edit`, `PATCH`, or `DELETE` targets a missing or another patient's `procedureId` (even with invalid form payload on `PATCH`)
- **THEN** ownership is checked before input validation and the server returns HTTP `404` without exposing or mutating the row

#### Scenario: Epic FHIR outage fails closed on read and still emits toast after a committed mutation
- **WHEN** upstream Epic `Procedure` FHIR fails with `FhirDataUnavailableException` on `GET /patient/pain-management/procedures` for a patient who has saved manual procedures
- **THEN** `#pain-procedures` fails closed to the calm inline `Try Again` banner rather than showing manual-only procedures as the complete history
- **WHEN** a manual procedure create, update, or delete commits to PostgreSQL and the subsequent Epic FHIR refresh throws `FhirDataUnavailableException`
- **THEN** the server renders the calm retry fragment alongside the localized non-PHI save/update/delete `@template.components.toastOob`

### Requirement: CSP-Safe Multi-Level Spinal Autocomplete, Decoupled Clinic Autofill, and Inline Controls
`#pain-procedures` SHALL show `+ Log Outside Procedure` in populated and empty states toggling a collapsed-by-default inline form with native radio relief pills, concise `Save` and neutral `Cancel` buttons, and shared two-step inline delete under strict CSP. External `/js/pain-management.js` SHALL toggle duration inputs on `No Relief`, support multi-level spinal autocomplete + quick-pick chips, and drive decoupled clinic/performer autofill.

#### Scenario: Multi-level spinal autocomplete, quick-pick chips, and decoupled clinic/performer autofill work under strict CSP
- **WHEN** rendered HTML for `/patient/pain-management/procedures` is inspected
- **THEN** `+ Log Outside Procedure` renders with the inline form collapsed by default, relief options use native radio inputs, `#pain-procedure-clinic-suggestions-store` (`Epic Procedure` > `Recent` local manual procedures + manual pain visits > `Suggested`) sits outside `#new-pain-procedure-form`, spinal-level comma-tokenized combobox attributes and quick-pick chips (`aria-pressed`) are present, two-step inline delete markers match `/js/pain-management.js`, and zero inline `<script>` blocks or `on*` attributes exist
