# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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
