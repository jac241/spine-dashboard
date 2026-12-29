# Spec Delta

## ADDED Requirements

### Requirement: Manual Outside Pain Visit CRUD and Rails Endpoints
`PatientPainVisitsController` SHALL expose `ROLE_PATIENT` endpoints `POST /patient/pain-management/visits`, `GET /patient/pain-management/visits/{visitId}/edit`, `PATCH /patient/pain-management/visits/{visitId}`, and `DELETE /patient/pain-management/visits/{visitId}` backed by `pain_management_manual_visits`, resolving ownership strictly from server-side `SpineUserPrincipal.patientUuid()`.

#### Scenario: Create, edit, and hard-delete persist locally with non-PHI toasts
- **WHEN** an authenticated patient submits a valid outside pain visit (`UPCOMING` or `PAST`, required `visitDate`, optional `visitTime`, required trimmed `clinicName <= 255`, optional `specialistName <= 255`, optional `notes <= 500`)
- **THEN** the server persists the row in `pain_management_manual_visits`, records `PAIN_MANAGEMENT_VISIT_LOGGED` in `audit_events`, and returns HTTP `200` with the refreshed `#pain-visits` fragment plus a localized non-PHI `@template.components.toastOob`
- **WHEN** the patient updates or confirms inline two-step deletion of their own manual visit
- **THEN** the server updates or hard-deletes the row, records `PAIN_MANAGEMENT_VISIT_UPDATED` or `PAIN_MANAGEMENT_VISIT_DELETED`, and refreshes `#pain-visits` with a toast

#### Scenario: Validation failures return 422 and cross-patient or missing IDs return 404
- **WHEN** a patient submits a blank `clinicName`, invalid `visitTiming`, out-of-bounds `visitDate`, or oversized text fields
- **THEN** the server returns HTTP `422` with inline field errors
- **WHEN** `GET .../edit`, `PATCH`, or `DELETE` targets a missing or another patient's `visitId`
- **THEN** the server returns HTTP `404` without exposing or mutating the row

### Requirement: Merged Upcoming Visits, Embedded Clinic Autocomplete, and Unseeded Demo Persistence
`PainVisitService` SHALL merge upcoming `pain_management_manual_visits` (`visit_timing = 'UPCOMING'` on or after today in clinic timezone) with Epic upcoming Pain visits sorted chronologically, badge entries `Epic Synced` or `Outside Log`, reflect manual upcoming visits in `#pain-management-summary`, embed deduplicated clinic autocomplete suggestions filtered client-side by external `/js/pain-management.js` (zero inline scripts or per-keystroke network calls), and keep Demo Mode tables unseeded on startup while persisting live mutations.

#### Scenario: Past outside visit confirms save without crowding Next Pain Visit
- **WHEN** a patient logs an outside visit with timing `PAST`
- **THEN** the row persists in PostgreSQL, appears in the logged past-visits confirmation/list, and does NOT displace `Next Pain Visit` on `#pain-visits` or `#pain-management-summary`

#### Scenario: CSP-safe client-side clinic autocomplete and two-step delete
- **WHEN** rendered HTML for `/patient/pain-management/visits` is inspected
- **THEN** zero inline `<script>` blocks and zero `on*` event handler attributes exist, autocomplete filtering runs in external `/js/pain-management.js`, and deletion uses inline `Confirm Delete` / `Cancel` controls rather than `window.confirm()`
