# Spec Delta

## ADDED Requirements

### Requirement: Procedure Relief and Current Status Rating Endpoints
`PatientPainProcedureRatingsController` SHALL expose `ROLE_PATIENT` singular rating endpoints `PUT /patient/pain-management/epic-procedures/{fhirProcedureId}/rating` and `PUT /patient/pain-management/procedures/{procedureId}/rating`. Epic rating upserts SHALL validate `fhirProcedureId` syntax (`^[A-Za-z0-9\-\.]{1,64}$`) and confirm ownership against the authenticated patient's matched FHIR `Procedure` list before writing (returning `404` otherwise).

#### Scenario: Rating an Epic procedure upserts locally without mutating Epic
- **WHEN** an authenticated patient saves `Still Active`, `Wore Off`, or `No Relief` (plus optional relief level, duration, and `<= 500` char notes) on one of their matched Epic pain procedures
- **THEN** `pain_management_epic_procedure_ratings` upserts strictly the rating overlay without copying Epic title/date/performer, commits `PAIN_MANAGEMENT_PROCEDURE_RATED` without note text, and returns HTTP `200` with the single updated procedure card partial + `@template.components.toastOob`

#### Scenario: Rating a foreign or invalid FHIR procedure ID returns 404 or 422
- **WHEN** a patient submits a rating for a `fhirProcedureId` not present in their own matched Epic pain procedures (or a missing/foreign manual `procedureId`)
- **THEN** the server returns HTTP `404` without creating or mutating any row
- **WHEN** a patient submits an invalid `currentStatus`, `reliefLevel`, `reliefDuration`, or `> 500` char notes
- **THEN** the server returns HTTP `422`

#### Scenario: Dirty-state explicit Save prevents accidental rating writes
- **WHEN** a patient clicks `Still Active`, `Wore Off`, or `No Relief` or adjusts relief/duration on a procedure card
- **THEN** external `/js/pain-management.js` enables the explicit `Save` button (with neutral `Cancel`) without auto-saving until submitted
