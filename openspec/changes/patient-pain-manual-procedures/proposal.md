# Proposal

## Why

Patients frequently receive epidural steroid injections, medial branch blocks, radiofrequency ablations, sacroiliac joint injections, MILD, or Intracept procedures at outside pain centers that are missing from Jefferson's Epic FHIR R4 `Procedure` feed. Giving patients a structured local log for outside procedures — including exact relief duration so spine surgeons can spot waning relief across serial injections — ensures clinicians see the full interventional history before deciding on surgical vs. non-operative care. Unifying patient-entered badges across the dashboard to plain-English **`Entered by you`** also makes provenance immediately clear to patients.

## What Changes

- **Approved schema change (`V6__create_pain_management_manual_procedures.sql`, schema approved by user):** Add PostgreSQL table `pain_management_manual_procedures` storing patient-entered outside procedures (`procedure_type`, optional `spinal_level` and `laterality`, `procedure_date`, `relief_level`, structured exact duration `(relief_still_active, relief_duration_value, relief_duration_unit)`, optional `clinic_name` and `performer_name`, and row-audit columns), structural cross-column duration check `chk_pain_management_manual_procedure_duration` (without rigid `IN (...)` DB `CHECK` lists on evolving clinical enum columns), and index `(patient_id, procedure_date DESC, created_at DESC)`. Leaves `V1`–`V5` untouched and defers `current_status` / `patient_notes` to Change 6 (`V7`).
- Add closed Java enums in `edu.jefferson.spine.painmanagement`: `PainProcedureType` (9 options: `EPIDURAL_STEROID_INJECTION`, `MEDIAL_BRANCH_BLOCK`, `RADIOFREQUENCY_ABLATION`, `FACET_JOINT_INJECTION`, `SACROILIAC_JOINT_INJECTION`, `MILD_PROCEDURE`, `INTRACEPT_PROCEDURE`, `TRIGGER_POINT_OR_OTHER`, `UNSURE`), `SpinalLaterality`, `PainReliefLevel`, `PainReliefDurationUnit` (`DAYS`, `WEEKS`, `MONTHS`), and `PainProcedureSource`. Also extend `PainManagementProperties.Procedures.keywords` with `"Sacroiliac Joint Injection"`, `"Minimally Invasive Lumbar Decompression"`, `"MILD Procedure"`, `"Intracept"`, and `"Basivertebral Nerve Ablation"` (avoiding bare `"MILD"`).
- Extend `AuditEventType` and `AuditService` non-PHI allowlist with `PAIN_MANAGEMENT_PROCEDURE_LOGGED`, `PAIN_MANAGEMENT_PROCEDURE_UPDATED`, and `PAIN_MANAGEMENT_PROCEDURE_DELETED` (`procedureId`, `procedureSource`, `reliefLevel`; dropping `procedureType`, `spinalLevel`, `laterality`, `clinicName`, `performerName`, and duration fields), written atomically inside the short write `TransactionTemplate` via `AuditService.recordInCurrentTransaction` with shared `AuditActor`.
- Harden `PainProcedureService` writes with short DB-only `TransactionTemplate` scopes, `@Lock(LockModeType.PESSIMISTIC_WRITE)` (`findLockedByIdAndPatientId`), `@Observed` write spans (invoking `loadProcedures` on `this`), `FhirAppointments.stripToNull` / `normalizeClinicKey`, a pure package-private `PainProcedureAggregator`, and fail-closed `FhirDataUnavailableException` handling.
- Extend `PatientPainProceduresController` with Rails-style CRUD endpoints under `/patient/pain-management/procedures`:
  - `POST /patient/pain-management/procedures` (`#create`)
  - `GET /patient/pain-management/procedures/{procedureId}/edit` (`#edit`)
  - `PATCH /patient/pain-management/procedures/{procedureId}` (`#update`)
  - `DELETE /patient/pain-management/procedures/{procedureId}` (`#destroy`)
  Returning `200` with refreshed `#pain-procedures` + `toastOob` (including on post-commit FHIR outage), `303 See Other` on valid non-HTMX `POST`, `422` with `HX-Retarget` / `HX-Reswap: outerHTML` on validation error, and `404` ownership-before-validation on missing or cross-patient IDs.
- Merge manual procedures newest-first by clinic-local calendar date descending with Epic `Procedure` records (`Epic Synced` vs `Entered by you` badges), add a collapsed-by-default inline `+ Log Outside Procedure` form (populated and empty states) with native `<input type="radio">` relief pills, exact duration controls with JS/server cross-field enforcement (`NO_RELIEF` disables/clears duration), CSP-safe multi-level spinal-level autocomplete + quick-pick chips, decoupled `#pain-procedure-clinic-suggestions-store` with non-destructive paired `performerName` autofill, concise `Save` / neutral `Cancel`, and shared two-step inline delete in `/js/pain-management.js` (unseeded in Demo Mode, persisting live mutations).
- Standardize patient-entered source badges to **`Entered by you`** across Pain Procedures, Pain Visits (including `#pain-management-summary`), and Physical Therapy.
- Add concise living `docs/clinical-and-product-assumptions.md` linked from `AGENTS.md` to track clinical and product assumptions for surgeon and production implementation review.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add manual outside pain procedure CRUD with exact relief duration, optional performer, multi-level spinal-level autocomplete + quick-pick chips, decoupled clinic autocomplete, merged newest-first history, transactional write/audit hardening, MILD/Intracept/SI-joint Epic procedure keywords, fail-closed resilience + post-commit outage toasts, unseeded Demo Mode persistence, and friendly `"Entered by you"` badges across Pain Procedures, Pain Visits, and `#pain-management-summary`.
- `identity-and-audit-schema`: Add approved `pain_management_manual_procedures` schema (`V6`) with structural duration `CHECK` constraint and atomic non-PHI `PAIN_MANAGEMENT_PROCEDURE_*` audit events.
- `patient-physical-therapy`: Standardize patient-entered session badge and manual location subtitle copy to `"Entered by you"`.

## Impact

- **Database (approved):** `src/main/resources/db/migration/V6__create_pain_management_manual_procedures.sql` (new table only; never edits `V1`–`V5`).
- **Auditing (`edu.jefferson.spine.audit`):** 3 new `AuditEventType` values + allowlist keys (`procedureId`, `procedureSource`, `reliefLevel`).
- **Configuration (`edu.jefferson.spine.config`):** Extended `PainManagementProperties.Procedures.keywords` defaults.
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainProcedureType`, `SpinalLaterality`, `PainReliefLevel`, `PainReliefDurationUnit`, `PainProcedureSource`, `PainManagementManualProcedureEntity`, `PainManagementManualProcedureRepository`, `PainManagementManualProcedureInput`, `PainProcedureAggregator`, `PainProceduresOverview`, exceptions, and updated `PainProcedureService`.
- **Web, JS & templates:** Updated `PatientPainProceduresController`, `PainManagementManualProcedureForm`, `PainManagementPresenter`, `/js/pain-management.js`, `procedures.jte`, new `procedureForm.jte` and `procedureCard.jte`, and `messages.properties` (including `"Entered by you"` across Pain and PT).
- **Docs:** New concise `docs/clinical-and-product-assumptions.md` and brief pointer in `AGENTS.md`.
- **Tests:** Testcontainers PostgreSQL schema/repository/constraint tests, `PainProcedureAggregatorTest` unit tests, Spring-context `PainProcedureServiceTest` (`AbstractWebIntegrationTest`), `AuditServiceTest`, `PainManagementPropertiesTest`, `PainManagementPresenterTest`, `DemoModeDisabledTest`, `HapiFhirContainerIT`, `PatientPainManagementRequestTest`, and updated PT badge assertions.
