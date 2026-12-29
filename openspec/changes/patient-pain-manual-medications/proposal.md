# Proposal

## Why

Many spine patients try over-the-counter NSAIDs (like ibuprofen or naproxen) or medications prescribed by outside clinics before seeing a Jefferson spine surgeon — records that never appear in Epic FHIR R4 `MedicationRequest` queries. Adding a local manual medications log lets patients record medications tried, dose, status, relief, and side effects prior to rooming, without mutating Epic or computing clinical holds.

## What Changes

- **Proposed schema change (`V8__create_pain_management_manual_medications.sql`, requires user approval before implementation):** Add PostgreSQL table `pain_management_manual_medications` storing patient-entered medications (`medication_name`, nullable `dose`, nullable `frequency`, `medication_status`, `relief_level`, nullable `side_effects_notes`, row-audit columns, and `(patient_id, created_at DESC)` index).
- Extend `AuditEventType` and `AuditService` non-PHI allowlist with `PAIN_MANAGEMENT_MEDICATION_LOGGED`, `PAIN_MANAGEMENT_MEDICATION_UPDATED`, and `PAIN_MANAGEMENT_MEDICATION_DELETED` (`medicationId`, `medicationSource`, `reliefLevel`; dropping `medicationName`, `dose`, and `sideEffectsNotes`).
- Extend `PatientPainMedicationsController` with Rails-style CRUD endpoints under `/patient/pain-management/medications`:
  - `POST /patient/pain-management/medications` (`#create`)
  - `GET /patient/pain-management/medications/{medicationId}/edit` (`#edit`)
  - `PATCH /patient/pain-management/medications/{medicationId}` (`#update`)
  - `DELETE /patient/pain-management/medications/{medicationId}` (`#destroy`)
  Returning `200` with refreshed `#pain-medications` + `toastOob`, `422` on validation error, and `404` on missing or cross-patient IDs.
- Add inline `+ Add Med` form (defaulting to Option A Quick-Pick from `html/AddMedAutocompleteCard.html` and `PainManagementEmptyView.html` — with Option B Guided Bottle Entry from `html/AddMedStructuredCard.html` and a Hybrid option documented in `design.md` as the primary refinement decision before apply), external CSP-safe autocomplete/dose-chip handling in `/js/pain-management.js`, inline edit, and two-step inline delete confirmation.
- Merge manual entries with Epic `MedicationRequest` cards (`Epic Synced` vs `Manual Entry`), keeping Demo Mode unseeded on startup while persisting live mutations, and **never** auto-computing anticoagulant or medication holds.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Add manual medications tried CRUD merged with Epic `MedicationRequest` reads, CSP-safe quick-pick autocomplete and dose chips, two-step inline delete confirmation, save toasts, clinical safety invariants, and unseeded Demo Mode persistence.
- `identity-and-audit-schema`: Add `pain_management_manual_medications` schema (`V8`) and non-PHI `PAIN_MANAGEMENT_MEDICATION_*` audit events.

## Impact

- **Database (approval required):** Proposed `src/main/resources/db/migration/V8__create_pain_management_manual_medications.sql` (never edits `V1`–`V7`).
- **Auditing (`edu.jefferson.spine.audit`):** 3 new `AuditEventType` values + allowlist keys (`medicationId`, `medicationSource`).
- **Domain (`edu.jefferson.spine.painmanagement`):** `PainMedicationStatus`, `PainMedicationSource`, `PainManagementManualMedicationEntity`, `PainManagementManualMedicationRepository`, `PainManagementManualMedicationInput`, exceptions, and updated `PainMedicationService`.
- **Web, JS & templates:** Updated `PatientPainMedicationsController`, `PainManagementManualMedicationForm`, `PainManagementPresenter`, `/js/pain-management.js`, `medications.jte`, new `medicationForm.jte`, and `messages.properties`.
- **Tests:** Testcontainers PostgreSQL repository test, service unit tests, `AuditServiceTest`, and `PatientPainManagementRequestTest` CRUD/validation/isolation/CSP assertions.
