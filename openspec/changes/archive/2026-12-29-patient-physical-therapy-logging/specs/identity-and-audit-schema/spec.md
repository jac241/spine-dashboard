# Spec Delta

## ADDED Requirements

### Requirement: Manual Physical Therapy Sessions Schema (`physical_therapy_manual_sessions`)
Flyway migrations `V3__create_physical_therapy_logging.sql` and `V4__rename_physical_therapy_tables.sql` SHALL create and expose table `physical_therapy_manual_sessions` for patient-entered PT sessions with UUID primary key, patient foreign key, visit date, modality, clinic, optional therapist, relief outcome and percent, and row-audit columns, enforcing relief rules by check constraint and indexing patient chronology.

#### Scenario: V3 and V4 migrations yield `physical_therapy_manual_sessions` with exact columns, check constraint, and index
- **WHEN** Flyway applies `V1__create_identity_and_audit.sql`, `V2__create_spring_session.sql`, `V3__create_physical_therapy_logging.sql`, and `V4__rename_physical_therapy_tables.sql` against an empty PostgreSQL database
- **THEN** `physical_therapy_manual_sessions` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `visit_date DATE NOT NULL`, `modality VARCHAR(64) NOT NULL` (no DB `CHECK`), `clinic_name VARCHAR(255) NOT NULL`, nullable `therapist_name VARCHAR(255)`, `relief_outcome VARCHAR(16) NOT NULL`, `relief_percent SMALLINT NOT NULL`, and NOT NULL row-audit columns (`created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`, `created_by VARCHAR(255)`, `updated_by VARCHAR(255)`)
- **THEN** `CONSTRAINT chk_physical_therapy_manual_relief` enforces `CHECK ((relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0) OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0))`, index `idx_physical_therapy_manual_sessions_patient_date` covers `(patient_id, visit_date DESC, created_at DESC)`, and no `pt_locations` or `pt_relief_checkins` tables are created

#### Scenario: Relief check constraint accepts valid pairs and rejects invalid pairs
- **WHEN** rows are inserted into `physical_therapy_manual_sessions` with `('IMPROVED', 5)`, `('IMPROVED', 40)`, `('IMPROVED', 100)`, `('NO_CHANGE', 0)`, or `('WORSE', 0)`
- **THEN** PostgreSQL persists every valid row
- **WHEN** rows are inserted with `('IMPROVED', 0)`, `('IMPROVED', 42)`, `('NO_CHANGE', 20)`, or `('WORSE', 10)`
- **THEN** PostgreSQL rejects each invalid insert with a check constraint violation

#### Scenario: Modality column stores enum values without rigid DB check constraint
- **WHEN** a row is inserted into `physical_therapy_manual_sessions` with a new `VARCHAR(64)` modality string such as `'FUTURE_MODALITY'`
- **THEN** PostgreSQL accepts the value (validation belongs to the application `PhysicalTherapyModality` enum)

#### Scenario: Automatic row-level metadata auditing applies to `physical_therapy_manual_sessions`
- **WHEN** a manual PT session entity is inserted or updated during an authenticated patient request
- **THEN** `created_at` and `updated_at` are populated automatically and `created_by` and `updated_by` record the authenticated principal's `actorSubject`

### Requirement: Epic Physical Therapy Session Ratings Schema (`physical_therapy_epic_session_ratings`)
Flyway migrations `V3__create_physical_therapy_logging.sql` and `V4__rename_physical_therapy_tables.sql` SHALL create and expose table `physical_therapy_epic_session_ratings` for relief-only ratings linked to read-only Epic FHIR appointments, duplicating zero clinic, therapist, or date fields, with unique `(patient_id, fhir_appointment_id)`, relief check constraint, and row-audit columns.

#### Scenario: V3 and V4 migrations yield `physical_therapy_epic_session_ratings` with exact columns, unique key, check constraint, and index
- **WHEN** Flyway applies `V3__create_physical_therapy_logging.sql` and `V4__rename_physical_therapy_tables.sql` against PostgreSQL
- **THEN** `physical_therapy_epic_session_ratings` exists with `id UUID PRIMARY KEY`, `patient_id UUID NOT NULL REFERENCES patients (id)`, `fhir_appointment_id VARCHAR(128) NOT NULL`, `relief_outcome VARCHAR(16) NOT NULL`, `relief_percent SMALLINT NOT NULL`, and NOT NULL row-audit columns (`created_at TIMESTAMPTZ`, `updated_at TIMESTAMPTZ`, `created_by VARCHAR(255)`, `updated_by VARCHAR(255)`)
- **THEN** `CONSTRAINT uq_physical_therapy_epic_session_ratings_patient_appt` enforces `UNIQUE (patient_id, fhir_appointment_id)`, `CONSTRAINT chk_physical_therapy_epic_relief` enforces `CHECK ((relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0) OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0))`, and index `idx_physical_therapy_epic_session_ratings_patient` covers `(patient_id)`

#### Scenario: Duplicate patient and FHIR appointment rating is rejected
- **WHEN** two rows attempt to store the same `(patient_id, fhir_appointment_id)` pair in `physical_therapy_epic_session_ratings`
- **THEN** PostgreSQL rejects the second insert with a unique constraint violation

#### Scenario: Different patients may rate identical FHIR appointment IDs independently
- **WHEN** two distinct `patient_id` rows store the same `fhir_appointment_id` value
- **THEN** both rows persist cleanly without colliding

#### Scenario: Relief check constraint rejects invalid outcome and percentage pairs
- **WHEN** rows are inserted into `physical_therapy_epic_session_ratings` with `('IMPROVED', 0)`, `('IMPROVED', 17)`, `('NO_CHANGE', 5)`, or `('WORSE', 15)`
- **THEN** PostgreSQL rejects each invalid insert with a check constraint violation

### Requirement: Physical Therapy Workflow Audit Events
The system SHALL record `PHYSICAL_THERAPY_SESSION_LOGGED`, `PHYSICAL_THERAPY_SESSION_UPDATED`, `PHYSICAL_THERAPY_SESSION_DELETED`, and `PHYSICAL_THERAPY_RELIEF_RATED` in the existing `audit_events` table without altering `audit_events` DDL, extending the non-PHI detail allowlist with `sessionId`, `fhirAppointmentId`, `reliefOutcome`, and `sessionSource` while dropping any clinic name, therapist name, or clinical text.

#### Scenario: Hard delete persists `PHYSICAL_THERAPY_SESSION_DELETED` with non-PHI identifier
- **WHEN** a patient deletes a manual PT session
- **THEN** the row is hard-deleted from `physical_therapy_manual_sessions` and an append-only `PHYSICAL_THERAPY_SESSION_DELETED` row commits to `audit_events` containing `sessionId`, `sessionSource`, and `patient_id` kept separate from `actor_subject`

#### Scenario: Non-allowlisted PHI fields are stripped from PT audit details
- **WHEN** an audit event for a PT workflow receives extra detail keys such as `clinicName`, `therapistName`, or `notes`
- **THEN** those non-allowlisted keys are dropped before persisting to `audit_events.details`
