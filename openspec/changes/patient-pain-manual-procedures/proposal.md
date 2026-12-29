# Proposal

## Why

Patients frequently receive epidural steroid injections, medial branch blocks, or radiofrequency ablations at outside pain centers that are missing from Jefferson's Epic FHIR R4 `Procedure` feed. Giving patients a structured local log for outside procedures (matching `html/OutsideProcedureCard.html`) ensures spine surgeons see the full injection history and reported relief before deciding on surgical vs. non-operative care.

## What Changes

- **Proposed schema change (`V6__create_pain_management_manual_procedures.sql`, requires user approval before implementation):** Add PostgreSQL table `pain_management_manual_procedures` storing patient-entered outside procedures with row-audit columns and patient chronological index (avoiding rigid DB `CHECK` constraints on evolving clinical enum columns, matching `physical_therapy_manual_sessions.modality`).
- Add closed Java enums in `edu.jefferson.spine.painmanagement`: `PainProcedureType` (including `UNSURE`), `SpinalLaterality`, `PainReliefDuration`, and `PainReliefLevel` (4 levels matching the Stitch mockup).
- Extend `AuditEventType` and `AuditService` non-PHI allowlist with `PAIN_MANAGEMENT_PROCEDURE_LOGGED`, `PAIN_MANAGEMENT_PROCEDURE_UPDATED`, and `PAIN_MANAGEMENT_PROCEDURE_DELETED` (`procedureId`, `procedureSource`, `reliefLevel`; dropping clinic name, spinal level, and other clinical text).
- Extend `PatientPainProceduresController` with Rails-style CRUD endpoints under `/patient/pain-management/procedures`:
  - `POST /patient/pain-management/procedures` (`#create`)
  - `GET /patient/pain-management/procedures/{procedureId}/edit` (`#edit`)
  - `PATCH /patient/pain-management/procedures/{procedureId}` (`#update`)
  - `DELETE /patient/pain-management/procedures/{procedureId}` (`#destroy`)
  Returning `200` with refreshed `#pain-procedures` + `toastOob`, `422` on validation failure, and `404` on missing or cross-patient IDs.
- Merge manual procedures newest-first with Epic `Procedure` records (`Epic Synced` vs `Manual Entry` badges), add inline `+ Log Outside Procedure` form, inline edit, and two-step inline delete confirmation in `/js/pain-management.js` (unseeded in Demo Mode, persisting live mutations).

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add manual outside pain procedure CRUD merged chronologically with Epic `Procedure` reads, closed clinical enums, two-step inline delete confirmation, save toasts, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add `pain_management_manual_procedures` schema (`V6`) and non-PHI `PAIN_MANAGEMENT_PROCEDURE_*` audit events.

## Impact

- **Database (approval required):** Proposed `src/main/resources/db/migration/V6__create_pain_management_manual_procedures.sql` (new table only; never edits `V1`–`V5`).
- **Auditing (`edu.jefferson.spine.audit`):** 3 new `AuditEventType` values + allowlist keys (`procedureId`, `procedureSource`, `reliefLevel`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainProcedureType`, `SpinalLaterality`, `PainReliefDuration`, `PainReliefLevel`, `PainProcedureSource`, `PainManagementManualProcedureEntity`, `PainManagementManualProcedureRepository`, `PainManagementManualProcedureInput`, exceptions, and updated `PainProcedureService`.
- **Web, JS & templates:** Updated `PatientPainProceduresController`, `PainManagementManualProcedureForm`, `PainManagementPresenter`, `/js/pain-management.js`, `procedures.jte`, new `procedureForm.jte`, and `messages.properties`.
- **Tests:** Testcontainers PostgreSQL repository test, service unit tests, `AuditServiceTest`, and `PatientPainManagementRequestTest` CRUD/validation/isolation/CSP assertions.
