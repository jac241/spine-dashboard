# Spec Delta

## ADDED Requirements

### Requirement: Manual Pain Medications CRUD and Merged List
`PatientPainMedicationsController` SHALL expose `ROLE_PATIENT` endpoints `POST /patient/pain-management/medications`, `GET /patient/pain-management/medications/{medicationId}/edit`, `PATCH /patient/pain-management/medications/{medicationId}`, and `DELETE /patient/pain-management/medications/{medicationId}` backed by `pain_management_manual_medications`. `PainMedicationService` SHALL merge manual rows with read-only Epic `MedicationRequest` items, badging `Epic Synced` or `Manual Entry`, keeping Demo Mode unseeded on startup while persisting live mutations, and never computing medication holds.

#### Scenario: Logging a manual medication persists locally with non-PHI toast
- **WHEN** an authenticated patient submits a valid `medicationName` (trimmed, `<= 255`), optional `dose` (`<= 128`), optional `frequency` (`<= 64`), `PainMedicationStatus`, `PainReliefLevel`, and optional `sideEffectsNotes` (`<= 500`)
- **THEN** the row persists in `pain_management_manual_medications`, `PAIN_MANAGEMENT_MEDICATION_LOGGED` commits without medication name or note text, and the server returns HTTP `200` with refreshed `#pain-medications` + `@template.components.toastOob`

#### Scenario: Validation errors return 422 and missing or foreign IDs return 404
- **WHEN** a patient submits a blank or oversized `medicationName`, unknown `medicationStatus` or `reliefLevel`, or oversized notes
- **THEN** the server returns HTTP `422` with inline field errors
- **WHEN** `GET .../edit`, `PATCH`, or `DELETE` targets a missing or another patient's `medicationId`
- **THEN** the server returns HTTP `404` without exposing or mutating the row

#### Scenario: Quick-pick autocomplete and two-step delete comply with strict CSP
- **WHEN** rendered HTML for `/patient/pain-management/medications` is inspected
- **THEN** zero inline `<script>` blocks and zero `on*` event handler attributes exist, quick-pick filtering and dose-chip selection execute in external `/js/pain-management.js`, and deletion uses inline `Confirm Delete` / `Cancel` controls
