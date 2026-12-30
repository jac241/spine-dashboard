# Spec Delta

## ADDED Requirements

### Requirement: Manual Outside Pain Visits Schema (`pain_management_manual_visits`)
Flyway migration `V5__create_pain_management_manual_visits.sql` (schema approved) SHALL create table `pain_management_manual_visits` with UUID primary key, patient foreign key, visit date, optional visit time, required clinic name, optional specialist name and notes, and row-audit columns (`created_at`, `updated_at`, `created_by`, `updated_by`), indexing patient chronology. There SHALL be no `visit_timing` column or timing `CHECK` constraint — upcoming vs. past classification is derived at read time from `visit_date` (and optional `visit_time`). Already-applied migrations `V1`–`V4` SHALL remain untouched.

#### Scenario: V5 migration creates `pain_management_manual_visits` with expected columns and index
- **WHEN** Flyway applies `V5__create_pain_management_manual_visits.sql` after `V1`–`V4`
- **THEN** `pain_management_manual_visits` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `visit_date DATE NOT NULL`, nullable `visit_time TIME`, `clinic_name VARCHAR(255) NOT NULL`, nullable `specialist_name VARCHAR(255)`, nullable `notes VARCHAR(500)`, and NOT NULL row-audit columns (`created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`, `created_by VARCHAR(255)`, `updated_by VARCHAR(255)`)
- **THEN** no `visit_timing` column or `chk_pain_management_manual_visit_timing` constraint exists, and index `idx_pain_management_manual_visits_patient_date` covers `(patient_id, visit_date DESC, created_at DESC)`

#### Scenario: Automatic row-level metadata auditing applies to `pain_management_manual_visits`
- **WHEN** a manual outside pain visit entity is inserted or updated during an authenticated patient request
- **THEN** `created_at` and `updated_at` are populated automatically and `created_by` and `updated_by` record the authenticated principal's `actorSubject`

### Requirement: Pain Management Visit Workflow Audit Events
The system SHALL record `PAIN_MANAGEMENT_VISIT_LOGGED`, `PAIN_MANAGEMENT_VISIT_UPDATED`, and `PAIN_MANAGEMENT_VISIT_DELETED` in the existing `audit_events` table atomically within the short local write transaction (`Propagation.REQUIRED` via `AuditService.recordInCurrentTransaction`, keeping `REQUIRES_NEW` for security/failure events) without altering `audit_events` DDL, extending the non-PHI allowlist with `visitId`, derived `visitTiming` (`UPCOMING` or `PAST`), and `visitSource` while dropping `clinicName`, `specialistName`, and `notes`.

#### Scenario: Non-allowlisted PHI fields are stripped from visit audit details
- **WHEN** a manual pain visit audit event supplies `clinicName`, `specialistName`, or `notes`
- **THEN** those keys are dropped before persisting to `audit_events.details` while allowlisted `visitId`, derived `visitTiming`, and `visitSource` are preserved
