# Proposal

## Why

Patients frequently receive pain management care at non-Jefferson clinics (such as Rothman Orthopaedics or Penn Pain Medicine) that never appear in Epic FHIR R4 `Appointment` queries. Allowing patients to log, edit, and delete outside upcoming and past pain management visits locally in PostgreSQL—with embedded clinic autocomplete matching the Stitch mockups—gives spine surgeons a complete picture before clinic visits without mutating Epic.

## What Changes

- **Approved schema change (`V5__create_pain_management_manual_visits.sql`, approved by user):** Add PostgreSQL table `pain_management_manual_visits` storing patient-entered outside pain clinic visits (`visit_date`, nullable `visit_time`, `clinic_name`, nullable `specialist_name`, nullable `notes`, row-audit columns, and chronological index `(patient_id, visit_date DESC, created_at DESC)`). Intentionally omits a stored `visit_timing` column or timing `CHECK` constraint; upcoming vs. past is derived at read time from `visit_date` (and optional `visit_time`) in `clinicTimezone`.
- Extend `AuditEventType` and `AuditService` non-PHI detail allowlist with `PAIN_MANAGEMENT_VISIT_LOGGED`, `PAIN_MANAGEMENT_VISIT_UPDATED`, and `PAIN_MANAGEMENT_VISIT_DELETED` (allowlisting `visitId`, derived `visitTiming`, and `visitSource`; dropping clinic names, specialist names, and free-text notes).
- Extend `PatientPainVisitsController` with Rails-style manual CRUD endpoints under `/patient/pain-management/visits`:
  - `POST /patient/pain-management/visits` (`#create`)
  - `GET /patient/pain-management/visits/{visitId}/edit` (`#edit`)
  - `PATCH /patient/pain-management/visits/{visitId}` (`#update`)
  - `DELETE /patient/pain-management/visits/{visitId}` (`#destroy`)
  Returning `200` with refreshed `#pain-visits` + `toastOob` for HTMX, `303 See Other` to `/patient/pain-management` for non-HTMX `POST`, `422` with inline field errors on validation failure, and `404` on missing or cross-patient IDs (ownership verified before validation on `PATCH`).
- Add `+ Outside Visit` in all visit states toggling a **collapsed-by-default** inline form (per `html/OutsidePainVisitCard.html` and `screens/patient-outpatient-pain-empty/PainManagementEmptyView.html` / `PainManagementManualLoggedView.html`) with **no** `Upcoming`/`Past Visit` mode toggle — just `Visit Date` (`[today - 730d, today + 365d]`, defaulting to `today`), `Time (Optional)`, `Pain Clinic / Location`, optional `Specialist / Provider`, optional `Visit Focus / Notes`, and concise `Save` / neutral `Cancel` buttons. Add external CSP-safe `/js/pain-management.js` for purely embedded client-side clinic autocomplete (`Epic` > `Recent` > `Suggested` using 3 configurable Philadelphia defaults, honest badges, non-destructive specialist auto-fill, zero external NPI calls), form toggle, inline editing, and two-step inline delete confirmation (no `window.confirm()`, no hardcoded `"Shared with Dr. Thorne"`). Render a dedicated unpaginated `Past Outside Visits` list (newest-first, shown when non-empty) with inline edit and two-step delete.
- Merge date-derived upcoming outside visits with Epic upcoming Pain visits in `PainVisitService` (and `#pain-management-summary`, adding a compact `Outside Log` badge when the earliest upcoming visit is manual and switching the footer note to `"Synced from Epic · outside visits logged"` when ≥ 1 outside visit exists), transitioning uniformly to `VISIT_SCHEDULED` (hiding any active Jefferson referral while an upcoming visit exists; deleting restores it), badging upcoming cards `Epic Synced` vs `Outside Log` (never showing `"Jefferson Pain Management Team"` fallback on outside visits), failing closed on Epic FHIR outages (`Try Again` banner), and leaving Demo Mode tables unseeded on startup while persisting live mutations.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add manual outside pain visit CRUD, date-derived upcoming/past classification (no stored timing column or form toggle), dedicated `Past Outside Visits` list, purely embedded CSP-safe clinic autocomplete, two-step delete confirmation, save toasts, uniform `VISIT_SCHEDULED` summary integration, fail-closed FHIR resilience, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add approved `pain_management_manual_visits` schema (`V5`, no `visit_timing` column) and non-PHI `PAIN_MANAGEMENT_VISIT_*` audit events.

## Impact

- **Database (approved):** `src/main/resources/db/migration/V5__create_pain_management_manual_visits.sql` (new table only; never modifies `V1`–`V4`).
- **Configuration:** `PainManagementProperties` (`spine.outpatient.pain.suggested-clinics`) and `src/main/resources/application.properties` (3 configurable Philadelphia defaults).
- **Auditing (`edu.jefferson.spine.audit`):** 3 new `AuditEventType` enum values + allowlist keys (`visitId`, derived `visitTiming`, `visitSource`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainVisitTiming` (derived transient enum, not a DB column), `PainVisitSource`, `PainClinicSuggestion`, `PainManagementManualVisitEntity`, `PainManagementManualVisitRepository`, `PainManagementManualVisitInput`, `PainManagementVisitNotFoundException`, `PainManagementVisitValidationException`, and updated `PainVisitService`.
- **Web, JS & templates:** Updated `PatientPainVisitsController`, `PatientPainManagementSummaryController`, `PainManagementManualVisitForm`, `PainManagementPresenter`, new `src/main/resources/static/js/pain-management.js`, updated `visits.jte`, `summary.jte`, and `shell.jte` (loads `/js/pain-management.js` via `extraScript`), new `visitForm.jte`, and `messages.properties`.
- **Tests:** Migration/constraint repository tests, service unit tests, `AuditServiceTest`, and `MockMvcTester`/Jsoup CRUD, validation (`422`), isolation (`404`), CSP, and audit allowlist tests.
