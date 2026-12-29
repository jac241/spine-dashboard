# Spec Delta

## ADDED Requirements

### Requirement: Medication Relief Rating Endpoints and Ownership Verification
`PatientPainMedicationRatingsController` SHALL expose `ROLE_PATIENT` singular rating endpoints `PUT /patient/pain-management/epic-medications/{fhirMedicationRequestId}/rating` and `PUT /patient/pain-management/medications/{medicationId}/rating`. Epic rating upserts SHALL validate `fhirMedicationRequestId` syntax (`^[A-Za-z0-9\-\.]{1,64}$`) and verify ownership against the authenticated patient's matched FHIR `MedicationRequest` list before writing (returning `404` otherwise).

#### Scenario: Rating an Epic medication upserts locally without mutating Epic
- **WHEN** an authenticated patient submits a valid `PainReliefLevel` and optional `sideEffectsNotes` (`<= 500` chars) on one of their matched Epic pain medications
- **THEN** `pain_management_epic_medication_ratings` upserts strictly the rating overlay without copying Epic name/dosage, commits `PAIN_MANAGEMENT_MEDICATION_RATED` without note text, and returns HTTP `200` with the updated single medication card partial + `@template.components.toastOob`

#### Scenario: Foreign or invalid medication IDs return 404 or 422
- **WHEN** a patient submits a rating for a `fhirMedicationRequestId` not present in their own matched Epic pain medications (or a missing/foreign manual `medicationId`)
- **THEN** the server returns HTTP `404` without creating or mutating any row
- **WHEN** a patient submits an invalid `reliefLevel` or `> 500` char `sideEffectsNotes`
- **THEN** the server returns HTTP `422`

#### Scenario: Explicit Save prevents accidental click-cycling writes
- **WHEN** a patient selects a relief pill or edits notes on a medication card
- **THEN** external `/js/pain-management.js` enables an explicit `Save` button (paired with neutral `Cancel`) instead of immediately mutating the server on pill click
