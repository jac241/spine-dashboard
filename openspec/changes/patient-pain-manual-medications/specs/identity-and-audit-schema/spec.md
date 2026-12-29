# Spec Delta

## ADDED Requirements

### Requirement: Manual Pain Medications Schema (`pain_management_manual_medications`)
Flyway migration `V8__create_pain_management_manual_medications.sql` (subject to explicit user approval prior to creation) SHALL create table `pain_management_manual_medications` with UUID primary key, patient foreign key, medication name, optional dose and frequency, medication status, relief level, optional side effects/notes, and row-audit columns, indexed by `(patient_id, created_at DESC)`.

#### Scenario: V8 migration creates `pain_management_manual_medications` with expected columns and index
- **WHEN** Flyway applies `V8__create_pain_management_manual_medications.sql` after `V1`–`V7`
- **THEN** `pain_management_manual_medications` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `medication_name VARCHAR(255) NOT NULL`, nullable `dose VARCHAR(128)`, nullable `frequency VARCHAR(64)`, `medication_status VARCHAR(32) NOT NULL`, `relief_level VARCHAR(32) NOT NULL`, nullable `side_effects_notes VARCHAR(500)`, and NOT NULL row-audit columns, indexed by `idx_pain_management_manual_medications_patient_created`

### Requirement: Pain Management Medication Workflow Audit Events
The system SHALL record `PAIN_MANAGEMENT_MEDICATION_LOGGED`, `PAIN_MANAGEMENT_MEDICATION_UPDATED`, and `PAIN_MANAGEMENT_MEDICATION_DELETED` in `audit_events` without altering `audit_events` DDL, extending the non-PHI allowlist with `medicationId` and `medicationSource` (plus existing `reliefLevel`) while dropping `medicationName`, `dose`, and `sideEffectsNotes`.

#### Scenario: Medication names and notes are stripped from audit details
- **WHEN** a manual medication audit event supplies `medicationName`, `dose`, or `sideEffectsNotes`
- **THEN** those keys are dropped before persisting to `audit_events.details`
