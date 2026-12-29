# Proposal

## Why

Epic FHIR R4 `Procedure` resources record that an epidural injection or medial branch block occurred, not whether it helped, how long relief lasted, or whether the effect is still active today. Adding patient-reported procedure ratings in a separate local table linked by `fhir_procedure_id` (plus forward-adding `current_status` to manual procedures) surfaces the highest-signal clinical feedback surgeons need without duplicating or modifying Epic records.

## What Changes

- **Proposed schema change (`V7__create_pain_management_epic_procedure_ratings.sql`, requires user approval before implementation):**
  - Add table `pain_management_epic_procedure_ratings` storing only `(id, patient_id, fhir_procedure_id, relief_level, relief_duration, current_status, patient_notes)` + row-audit columns, `UNIQUE (patient_id, fhir_procedure_id)`, `CHECK` on `current_status IN ('STILL_ACTIVE', 'WORE_OFF', 'NO_RELIEF')`, and index `(patient_id)` — copying zero Epic procedure, clinician, or date fields.
  - Forward-alter `pain_management_manual_procedures` to add nullable `current_status VARCHAR(32)` with matching `CHECK` constraint (never editing already-applied `V6`).
- Add `AuditEventType.PAIN_MANAGEMENT_PROCEDURE_RATED` (non-PHI allowlist: `procedureId`, `fhirProcedureId`, `currentStatus`, `reliefLevel`, `procedureSource`; dropping `patientNotes`).
- Add Rails-style singular rating controller `PatientPainProcedureRatingsController`:
  - `PUT /patient/pain-management/epic-procedures/{fhirProcedureId}/rating` (`#updateEpic`, validates FHIR ID format, verifies ownership via FHIR `Procedure` search against the authenticated patient, returns `404` otherwise).
  - `PUT /patient/pain-management/procedures/{procedureId}/rating` (`#updateManual`, returns `404` on missing/cross-patient UUID).
- Add inline `Still Active` / `Wore Off` / `No Relief` status buttons plus relief/duration/optional-note controls with an explicit `Save` button on dirty state (single-card HTMX `outerHTML` swap + `@template.components.toastOob`), leaving Demo Mode unseeded on startup while persisting live ratings.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add patient-reported procedure relief/duration/status ratings across Epic-synced and manual procedures with FHIR ownership verification, single-card HTMX swaps, save toasts, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add `pain_management_epic_procedure_ratings` table, forward `current_status` column on `pain_management_manual_procedures` (`V7`), and `PAIN_MANAGEMENT_PROCEDURE_RATED` audit event.

## Impact

- **Database (approval required):** Proposed `src/main/resources/db/migration/V7__create_pain_management_epic_procedure_ratings.sql` (never edits `V1`–`V6`).
- **Auditing (`edu.jefferson.spine.audit`):** `PAIN_MANAGEMENT_PROCEDURE_RATED` + allowlist keys (`fhirProcedureId`, `currentStatus`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainProcedureCurrentStatus`, `PainManagementEpicProcedureRatingEntity`, `PainManagementEpicProcedureRatingRepository`, `PainProcedureRatingInput`, and rating upsert methods on `PainProcedureService`.
- **Web, JS & templates:** New `PatientPainProcedureRatingsController`, `PainProcedureRatingForm`, updated `PainManagementPresenter`, `procedures.jte`, new `procedureCard.jte`, `/js/pain-management.js`, and `messages.properties`.
- **Tests:** Testcontainers PostgreSQL constraint/uniqueness test, service unit tests, `AuditServiceTest`, and `PatientPainManagementRequestTest` rating/ownership/404/422 tests.
