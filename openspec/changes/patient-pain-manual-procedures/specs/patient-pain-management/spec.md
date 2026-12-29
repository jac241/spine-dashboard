# Spec Delta

## ADDED Requirements

### Requirement: Manual Outside Pain Procedure CRUD and Merged History
`PatientPainProceduresController` SHALL expose `ROLE_PATIENT` endpoints `POST /patient/pain-management/procedures`, `GET /patient/pain-management/procedures/{procedureId}/edit`, `PATCH /patient/pain-management/procedures/{procedureId}`, and `DELETE /patient/pain-management/procedures/{procedureId}` backed by `pain_management_manual_procedures`. `PainProcedureService` SHALL merge manual procedures with Epic `Procedure` records newest-first by procedure date, badging `Epic Synced` or `Manual Entry`, and keeping Demo Mode tables unseeded on startup while persisting live mutations.

#### Scenario: Logging a valid outside procedure persists and refreshes `#pain-procedures`
- **WHEN** an authenticated patient submits a valid `PainProcedureType`, optional `spinalLevel` (`<= 64`) and `SpinalLaterality`, `procedureDate` (`<= today` in clinic timezone), `PainReliefDuration`, `PainReliefLevel`, and optional trimmed `clinicName` (`<= 255`)
- **THEN** the row persists in `pain_management_manual_procedures`, `PAIN_MANAGEMENT_PROCEDURE_LOGGED` commits to `audit_events` without PHI text, and the server returns HTTP `200` with refreshed `#pain-procedures` + `@template.components.toastOob`

#### Scenario: Unknown enum values or future dates return 422; foreign IDs return 404
- **WHEN** a patient submits an unknown `procedureType`, `reliefDuration`, `reliefLevel`, or a `procedureDate` after today
- **THEN** the server rejects the request with HTTP `422` and inline field errors
- **WHEN** `GET .../edit`, `PATCH`, or `DELETE` targets a missing or another patient's `procedureId`
- **THEN** the server returns HTTP `404` without exposing or mutating the row

#### Scenario: Inline edit and two-step delete follow strict CSP
- **WHEN** a patient edits or confirms deletion via inline `Confirm Delete` / `Cancel` in `/js/pain-management.js`
- **THEN** no `window.confirm()`, inline `<script>`, or `on*` attribute is used, and hard deletion commits `PAIN_MANAGEMENT_PROCEDURE_DELETED`
