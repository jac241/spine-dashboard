# Spec Delta

## ADDED Requirements

### Requirement: Epic Medication Ratings Schema (`pain_management_epic_medication_ratings`)
Flyway migration `V9__create_pain_management_epic_medication_ratings.sql` (subject to explicit user approval prior to creation) SHALL create table `pain_management_epic_medication_ratings` storing only patient-reported rating overlays linked to read-only Epic `MedicationRequest.id` references with zero duplicated medication or dosage columns.

#### Scenario: V9 migration enforces unique patient and FHIR medication rating pair
- **WHEN** Flyway applies `V9__create_pain_management_epic_medication_ratings.sql` after `V1`–`V8`
- **THEN** `pain_management_epic_medication_ratings` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `fhir_medication_request_id VARCHAR(128) NOT NULL`, `relief_level VARCHAR(32) NOT NULL`, nullable `side_effects_notes VARCHAR(500)`, NOT NULL row-audit columns, `UNIQUE (patient_id, fhir_medication_request_id)` (`uq_pain_management_epic_med_ratings_patient_med`), and index `idx_pain_management_epic_medication_ratings_patient`

### Requirement: Medication Rating Audit Event
The system SHALL record `PAIN_MANAGEMENT_MEDICATION_RATED` in `audit_events` using the non-PHI allowlist (`medicationId`, `fhirMedicationRequestId`, `reliefLevel`, `medicationSource`) while dropping `sideEffectsNotes`.

#### Scenario: Side-effect notes are stripped from rating audit details
- **WHEN** a medication rating audit event supplies `sideEffectsNotes`
- **THEN** `sideEffectsNotes` is dropped before persisting to `audit_events.details`
