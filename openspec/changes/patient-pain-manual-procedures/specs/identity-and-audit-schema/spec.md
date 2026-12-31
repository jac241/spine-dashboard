# Spec Delta

## ADDED Requirements

### Requirement: Manual Outside Pain Procedures Schema (`pain_management_manual_procedures`)
Flyway migration `V6__create_pain_management_manual_procedures.sql` (schema approved) SHALL create `pain_management_manual_procedures` storing patient-entered outside procedures, exact relief duration columns (`relief_still_active`, `relief_duration_value`, `relief_duration_unit`), optional anatomy/clinic/performer fields, `chk_pain_management_manual_procedure_duration`, row-audit columns, and a patient chronological index without altering `V1`–`V5`.

#### Scenario: V6 migration creates `pain_management_manual_procedures` with expected columns, check constraint, and index
- **WHEN** Flyway applies `V6__create_pain_management_manual_procedures.sql` after `V1`–`V5`
- **THEN** `pain_management_manual_procedures` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `procedure_type VARCHAR(64) NOT NULL`, nullable `spinal_level VARCHAR(64)`, nullable `laterality VARCHAR(16)`, `procedure_date DATE NOT NULL`, `relief_level VARCHAR(32) NOT NULL`, `relief_still_active BOOLEAN NOT NULL`, nullable `relief_duration_value SMALLINT`, nullable `relief_duration_unit VARCHAR(16)`, nullable `clinic_name VARCHAR(255)`, nullable `performer_name VARCHAR(255)`, and NOT NULL row-audit columns (`created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`, `created_by VARCHAR(255)`, `updated_by VARCHAR(255)`), constraint `chk_pain_management_manual_procedure_duration`, and index `idx_pain_management_manual_procedures_patient_date`

#### Scenario: Duration check constraint enforces cross-column invariants while allowing evolving enum strings
- **WHEN** rows are inserted with `('NO_RELIEF', FALSE, NULL, NULL)`, `('SIGNIFICANT', TRUE, NULL, NULL)`, `('PARTIAL', FALSE, NULL, NULL)`, `('MINIMAL', FALSE, 6, 'WEEKS')`, or a future `procedure_type` string such as `'FUTURE_PROCEDURE'`
- **THEN** PostgreSQL persists every valid row
- **WHEN** rows are inserted with `('NO_RELIEF', TRUE, NULL, NULL)`, `('NO_RELIEF', FALSE, 2, 'WEEKS')`, `('SIGNIFICANT', TRUE, 3, 'WEEKS')`, `('PARTIAL', FALSE, 0, 'DAYS')`, `('PARTIAL', FALSE, 4, NULL)`, or `('PARTIAL', FALSE, NULL, 'MONTHS')`
- **THEN** PostgreSQL rejects each invalid insert with a check constraint violation

#### Scenario: Automatic row-level metadata auditing applies to `pain_management_manual_procedures`
- **WHEN** a manual outside pain procedure entity is inserted or updated during an authenticated patient request
- **THEN** `created_at` and `updated_at` are populated automatically and `created_by` and `updated_by` record the authenticated principal's `actorSubject`

### Requirement: Pain Management Procedure Workflow Audit Events
The system SHALL record `PAIN_MANAGEMENT_PROCEDURE_LOGGED`, `PAIN_MANAGEMENT_PROCEDURE_UPDATED`, and `PAIN_MANAGEMENT_PROCEDURE_DELETED` in `audit_events` atomically within the short local write transaction (`Propagation.REQUIRED` via `AuditService.recordInCurrentTransaction` with shared `AuditActor`) without altering `audit_events` DDL, allowlisting only `procedureId`, `procedureSource`, and `reliefLevel` while dropping all clinical, clinician, facility, and duration fields.

#### Scenario: Non-allowlisted clinical and provider fields are stripped from procedure audit details
- **WHEN** a manual procedure audit event supplies `procedureType`, `spinalLevel`, `laterality`, `clinicName`, `performerName`, or duration keys alongside `procedureId`, `procedureSource`, and `reliefLevel`
- **THEN** all non-allowlisted keys are dropped before persisting to `audit_events.details` while `procedureId`, `procedureSource`, and `reliefLevel` are preserved
