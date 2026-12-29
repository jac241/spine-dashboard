# Spec Delta

## ADDED Requirements

### Requirement: Epic Procedure Ratings Schema (`pain_management_epic_procedure_ratings`) and Manual Status Column
Flyway migration `V7__create_pain_management_epic_procedure_ratings.sql` (subject to explicit user approval prior to creation) SHALL create table `pain_management_epic_procedure_ratings` storing only patient-reported rating overlays linked to read-only Epic `Procedure.id` references, AND SHALL forward-alter `pain_management_manual_procedures` to add nullable `current_status`.

#### Scenario: V7 migration enforces unique patient-procedure rating and status check constraints
- **WHEN** Flyway applies `V7__create_pain_management_epic_procedure_ratings.sql` after `V1`–`V6`
- **THEN** `pain_management_epic_procedure_ratings` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `fhir_procedure_id VARCHAR(128) NOT NULL`, nullable `relief_level VARCHAR(32)`, nullable `relief_duration VARCHAR(32)`, `current_status VARCHAR(32) NOT NULL`, nullable `patient_notes VARCHAR(500)`, NOT NULL row-audit columns, `UNIQUE (patient_id, fhir_procedure_id)` (`uq_pain_management_epic_procedure_ratings_patient_proc`), `CHECK (current_status IN ('STILL_ACTIVE', 'WORE_OFF', 'NO_RELIEF'))` (`chk_pain_management_epic_procedure_status`), and index `idx_pain_management_epic_procedure_ratings_patient`
- **THEN** `pain_management_manual_procedures` gains nullable `current_status VARCHAR(32)` with `CHECK (current_status IS NULL OR current_status IN ('STILL_ACTIVE', 'WORE_OFF', 'NO_RELIEF'))` without modifying `V6`

### Requirement: Procedure Rating Audit Event
The system SHALL record `PAIN_MANAGEMENT_PROCEDURE_RATED` in `audit_events` using the non-PHI allowlist (`procedureId`, `fhirProcedureId`, `currentStatus`, `reliefLevel`, `procedureSource`) while dropping `patientNotes`.

#### Scenario: Rating notes are stripped before audit persistence
- **WHEN** a procedure rating audit event supplies `patientNotes`
- **THEN** `patientNotes` is dropped from `audit_events.details`
