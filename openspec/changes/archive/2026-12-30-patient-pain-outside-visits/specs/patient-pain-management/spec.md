# Spec Delta

## ADDED Requirements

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
`PainVisitService` SHALL classify `pain_management_manual_visits` at read time in `clinicTimezone` (`visit_date > today` → upcoming; `visit_date < today` → past; `visit_date == today` → upcoming when `visit_time == null` or `visit_time >= currentClinicTime`, else past). Upcoming manual visits SHALL merge chronologically ascending with Epic upcoming Pain visits (timeless manual visits sorting first on their date and displaying date-only without fabricating a time), badged `Epic Synced` or `Outside Log` and never showing `"Jefferson Pain Management Team"` as a fallback on outside visits. Any upcoming visit (Epic or outside) SHALL transition status uniformly to `VISIT_SCHEDULED` and hide any active Jefferson referral card on both `#pain-visits` and `#pain-management-summary` (deleting the outside visit restores the referral card). Past outside visits SHALL render in a dedicated unpaginated `Past Outside Visits` subsection beneath the Upcoming/Referral/Empty block (only when ≥ 1 exists), ordered newest-first (`visit_date DESC, visit_time DESC NULLS LAST, created_at DESC`), with `Edit` and two-step `Delete`. `#pain-management-summary` SHALL retain `Visit Scheduled` / `N Scheduled`, display a compact `Outside Log` badge next to `"Next Pain Visit"` when the earliest upcoming visit is manual (date-only when `visit_time == null`, omitting blank specialist), and switch the footer note to `"Synced from Epic · outside visits logged"` whenever ≥ 1 outside visit exists (otherwise `"Visits synced via Epic Appointment R4"`). Embedded clinic autocomplete SHALL run strictly client-side in external `/js/pain-management.js` (zero inline scripts/`on*` handlers, zero outbound NPI calls), keeping a hidden suggestion store intact across `422` swaps and inline edits, deduplicating on normalized clinic name with precedence `Epic` > `Recent` > `Suggested` using `spine.outpatient.pain.suggested-clinics`, showing honest badges (`Epic`, `Recent`, `Suggested`), and auto-filling `Specialist / Provider` non-destructively when known. On Epic FHIR outage (`FhirDataUnavailableException`), both `#pain-visits` and `#pain-management-summary` SHALL fail closed to the calm `Try Again` banner. Demo Mode SHALL leave `pain_management_manual_visits` unseeded on startup while persisting live mutations.

#### Scenario: Same-day timeless and past outside visits classify cleanly without displacing Next Pain Visit
- **WHEN** a patient logs an outside visit dated before `today` (or dated `today` with `visit_time` earlier than `currentClinicTime`)
- **THEN** the row persists in PostgreSQL, appears newest-first in the `Past Outside Visits` subsection with inline `Edit` and two-step `Delete`, and does NOT displace `Next Pain Visit` on `#pain-visits` or `#pain-management-summary`
- **WHEN** a patient logs an outside visit dated `today` with no `visit_time` (or dated after `today`)
- **THEN** it merges into upcoming visits sorted before timed visits on the same date, displays date-only when `visit_time` is absent, transitions status to `VISIT_SCHEDULED`, and hides any active Jefferson referral until removed

#### Scenario: Summary card reflects outside visits with compact badge and dynamic footer note
- **WHEN** a patient's earliest upcoming Pain visit is a manual outside log
- **THEN** `#pain-management-summary` shows status pill `Visit Scheduled` (or `N Scheduled`), a compact `Outside Log` badge next to `"Next Pain Visit"`, clinic name (plus specialist only when provided, date-only when `visit_time` is absent), and footer note `"Synced from Epic · outside visits logged"`

#### Scenario: CSP-safe client-side clinic autocomplete, collapsed form, and two-step delete
- **WHEN** rendered HTML for `/patient/pain-management/visits` is inspected
- **THEN** `+ Outside Visit` appears in every visit state with the inline form collapsed by default and containing no `Upcoming`/`Past Visit` toggle, zero inline `<script>` blocks and zero `on*` event handler attributes exist, autocomplete filtering runs in external `/js/pain-management.js` with honest `Epic` / `Recent` / `Suggested` badges (no `NPI` or `Hybrid Lookup` badges), and deletion uses inline `Confirm Delete` / `Cancel` controls rather than `window.confirm()`

#### Scenario: Epic FHIR outage fails closed on both visits and summary fragments
- **WHEN** upstream Epic FHIR fails with `FhirDataUnavailableException` for a patient who also has saved manual outside visits
- **THEN** `#pain-visits` and `#pain-management-summary` fail closed to the calm inline `Try Again` banner rather than presenting manual-only visits as the complete schedule
