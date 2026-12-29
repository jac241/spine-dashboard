# Spec Delta

## ADDED Requirements

### Requirement: Manual Outside Pain Procedures Schema (`pain_management_manual_procedures`)
Flyway migration `V6__create_pain_management_manual_procedures.sql` (subject to explicit user approval prior to creation) SHALL create table `pain_management_manual_procedures` with UUID primary key, patient foreign key, procedure type, optional spinal level and laterality, procedure date, relief duration, relief level, optional clinic name, and row-audit columns, indexed by `(patient_id, procedure_date DESC, created_at DESC)` without rigid DB `CHECK` constraints on evolving enum string columns.

#### Scenario: V6 migration creates `pain_management_manual_procedures` with expected columns and index
- **WHEN** Flyway applies `V6__create_pain_management_manual_procedures.sql` after `V1`–`V5`
- **THEN** `pain_management_manual_procedures` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `procedure_type VARCHAR(64) NOT NULL`, nullable `spinal_level VARCHAR(64)`, nullable `laterality VARCHAR(16)`, `procedure_date DATE NOT NULL`, `relief_duration VARCHAR(32) NOT NULL`, `relief_level VARCHAR(32) NOT NULL`, nullable `clinic_name VARCHAR(255)`, and NOT NULL row-audit columns, indexed by `idx_pain_management_manual_procedures_patient_date`

### Requirement: Pain Management Procedure Workflow Audit Events
The system SHALL record `PAIN_MANAGEMENT_PROCEDURE_LOGGED`, `PAIN_MANAGEMENT_PROCEDURE_UPDATED`, and `PAIN_MANAGEMENT_PROCEDURE_DELETED` in `audit_events` without altering `audit_events` DDL, extending the non-PHI allowlist with `procedureId`, `procedureSource`, and `reliefLevel` while dropping `clinicName` and `spinalLevel`.

#### Scenario: Non-allowlisted clinical fields are stripped from procedure audit details
- **WHEN** a manual procedure audit event supplies `clinicName` or `spinalLevel`
- **THEN** those keys are dropped before persisting to `audit_events.details`
