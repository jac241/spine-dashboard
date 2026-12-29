# Proposal

## Why

Patients frequently receive pain management care at non-Jefferson clinics (such as Rothman Orthopaedics or Penn Pain Medicine) that never appear in Epic FHIR R4 `Appointment` queries. Allowing patients to log, edit, and delete outside upcoming and past pain management visits locally in PostgreSQL—with embedded clinic autocomplete matching the Stitch mockups—gives spine surgeons a complete picture before clinic visits without mutating Epic.

## What Changes

- **Proposed schema change (`V5__create_pain_management_manual_visits.sql`, requires user approval before implementation):** Add PostgreSQL table `pain_management_manual_visits` storing patient-entered upcoming and past outside pain clinic visits with row-audit columns, timing check constraint, and patient chronological index.
- Extend `AuditEventType` and `AuditService` non-PHI detail allowlist with `PAIN_MANAGEMENT_VISIT_LOGGED`, `PAIN_MANAGEMENT_VISIT_UPDATED`, and `PAIN_MANAGEMENT_VISIT_DELETED` (allowlisting `visitId`, `visitTiming`, and `visitSource`; dropping clinic names, specialist names, and free-text notes).
- Extend `PatientPainVisitsController` with Rails-style manual CRUD endpoints under `/patient/pain-management/visits`:
  - `POST /patient/pain-management/visits` (`#create`)
  - `GET /patient/pain-management/visits/{visitId}/edit` (`#edit`)
  - `PATCH /patient/pain-management/visits/{visitId}` (`#update`)
  - `DELETE /patient/pain-management/visits/{visitId}` (`#destroy`)
  Returning `200` with refreshed `#pain-visits` + `toastOob` (+ `hx-swap-oob` refresh for summary when applicable), `422` on validation errors, and `404` on missing or cross-patient IDs.
- Add inline `+ Outside Visit` toggleable form per `html/OutsidePainVisitCard.html` and `screens/patient-outpatient-pain-empty/PainManagementEmptyView.html` / `PainManagementManualLoggedView.html`, external CSP-safe `/js/pain-management.js` for embedded client-side clinic autocomplete (zero per-keystroke external calls), inline editing, and two-step inline delete confirmation (no native `window.confirm()`).
- Merge manual upcoming outside visits with Epic upcoming Pain visits in `PainVisitService` (including `#pain-management-summary`), badged `Epic Synced` vs `Outside Log`, while leaving Demo Mode tables unseeded on startup and persisting live mutations.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add manual outside pain visit CRUD, `Upcoming`/`Past Visit` timing, embedded CSP-safe clinic autocomplete, two-step delete confirmation, save toasts, summary integration, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add `pain_management_manual_visits` schema (`V5`) and non-PHI `PAIN_MANAGEMENT_VISIT_*` audit events.

## Impact

- **Database (approval required):** Proposed `src/main/resources/db/migration/V5__create_pain_management_manual_visits.sql` (new table only; never modifies `V1`–`V4`).
- **Auditing (`edu.jefferson.spine.audit`):** 3 new `AuditEventType` enum values + allowlist keys (`visitId`, `visitTiming`, `visitSource`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainVisitTiming`, `PainVisitSource`, `PainManagementManualVisitEntity`, `PainManagementManualVisitRepository`, `PainManagementManualVisitInput`, `PainManagementVisitNotFoundException`, `PainManagementVisitValidationException`, and updated `PainVisitService`.
- **Web, JS & templates:** Updated `PatientPainVisitsController`, `PainManagementManualVisitForm`, `PainManagementPresenter`, new `src/main/resources/static/js/pain-management.js`, updated `visits.jte` and `shell.jte` (loads `/js/pain-management.js`), new `visitForm.jte`, and `messages.properties`.
- **Tests:** Migration/constraint repository tests, service unit tests, and `MockMvcTester`/Jsoup CRUD, validation (`422`), isolation (`404`), CSP, and audit allowlist tests.
