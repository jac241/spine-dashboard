# Proposal

## Why

Epic FHIR R4 `MedicationRequest` records show what was prescribed, not whether a medication actually relieved the patient's back or leg pain or caused side effects. Adding patient-reported relief ratings and optional side-effect notes in a separate local table linked by `fhir_medication_request_id` completes the Pain Management phase without copying or modifying Epic medication records — and replaces accidental click-cycling from the mockup with intentional, accessible save controls.

## What Changes

- **Proposed schema change (`V9__create_pain_management_epic_medication_ratings.sql`, requires user approval before implementation):** Add PostgreSQL table `pain_management_epic_medication_ratings` storing only `(id, patient_id, fhir_medication_request_id, relief_level, side_effects_notes)` + row-audit columns, `UNIQUE (patient_id, fhir_medication_request_id)`, and index `(patient_id)` — copying zero Epic medication names, dosages, or prescribers.
- Add `AuditEventType.PAIN_MANAGEMENT_MEDICATION_RATED` (non-PHI allowlist: `medicationId`, `fhirMedicationRequestId`, `reliefLevel`, `medicationSource`; dropping `sideEffectsNotes`).
- Add Rails-style singular rating controller `PatientPainMedicationRatingsController`:
  - `PUT /patient/pain-management/epic-medications/{fhirMedicationRequestId}/rating` (`#updateEpic`, validates FHIR ID format, verifies ownership against the authenticated patient's matched FHIR `MedicationRequest` list, returns `404` otherwise).
  - `PUT /patient/pain-management/medications/{medicationId}/rating` (`#updateManual`, returns `404` on missing/cross-patient UUID).
- Add inline relief rating + optional side-effects/notes controls on Epic and manual medication cards with an explicit `Save` button and neutral `Cancel` (single-card HTMX `outerHTML` swap + `@template.components.toastOob`), leaving Demo Mode unseeded on startup while persisting live ratings and never computing medication holds.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add patient-reported medication relief ratings and optional side-effect notes across Epic-synced and manual medications with FHIR ownership verification, explicit `Save` / `Cancel`, single-card HTMX swaps, save toasts, clinical safety invariants, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add `pain_management_epic_medication_ratings` table (`V9`) and non-PHI `PAIN_MANAGEMENT_MEDICATION_RATED` audit event.

## Impact

- **Database (approval required):** Proposed `src/main/resources/db/migration/V9__create_pain_management_epic_medication_ratings.sql` (never edits `V1`–`V8`).
- **Auditing (`edu.jefferson.spine.audit`):** `PAIN_MANAGEMENT_MEDICATION_RATED` + allowlist key (`fhirMedicationRequestId`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainManagementEpicMedicationRatingEntity`, `PainManagementEpicMedicationRatingRepository`, `PainMedicationRatingInput`, and rating upsert methods on `PainMedicationService`.
- **Web, JS & templates:** New `PatientPainMedicationRatingsController`, `PainMedicationRatingForm`, updated `PainManagementPresenter`, `medications.jte`, new `medicationCard.jte`, `/js/pain-management.js`, and `messages.properties`.
- **Tests:** Testcontainers PostgreSQL uniqueness/audit test, service unit tests, `AuditServiceTest`, and `PatientPainManagementRequestTest` rating/ownership/404/422 tests.
