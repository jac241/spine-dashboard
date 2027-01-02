# identity-and-audit-schema Specification

## Purpose

Defines the initial PostgreSQL identity and append-only audit schema, automatic row-level metadata auditing, and transactional event-driven security audit logging that separates actor identity from patient chart subject.

## Requirements

### Requirement: Initial Identity Schema for Patient Linking
The initial Flyway migration (`V1__create_identity_and_audit.sql`) SHALL create a `patients` table keyed by a surrogate UUID primary key while storing unique `fhir_patient_id`, unique `(mrn_system, mrn_value)`, FHIR-refreshed `display_name`, `last_login_at`, and row-audit columns (`created_at`, `updated_at`, `created_by`, `updated_by`). No clinical workflow tables SHALL be created in `V1`.

#### Scenario: Migration applies cleanly on empty PostgreSQL database
- **WHEN** Flyway runs `V1__create_identity_and_audit.sql` against an empty PostgreSQL database
- **THEN** only `patients` and `audit_events` (plus Flyway's schema history table) are created with expected primary keys, nullable MRN columns, and unique constraints on `fhir_patient_id` and `(mrn_system, mrn_value)`

#### Scenario: Duplicate external identifiers are rejected
- **WHEN** two rows attempt to store the same non-null `fhir_patient_id` or the same non-null `(mrn_system, mrn_value)` pair
- **THEN** PostgreSQL rejects the duplicate insert with a unique constraint violation

#### Scenario: Missing MRN is allowed while preserving uniqueness
- **WHEN** two sandbox patient rows are inserted with distinct `fhir_patient_id` values and null `mrn_system`/`mrn_value`
- **THEN** both rows persist cleanly without colliding on the composite MRN unique constraint

#### Scenario: Display name refreshes on FHIR Patient fetch
- **WHEN** a FHIR `Patient` resource is fetched and its display name differs from the stored `patients.display_name`
- **THEN** `patients.display_name` is updated to the latest FHIR value while preserving the existing surrogate UUID

### Requirement: Append-Only Audit Events Schema
The initial Flyway migration SHALL create an append-only `audit_events` table storing `id` (UUID primary key), `occurred_at` (`TIMESTAMPTZ NOT NULL`), `event_type`, `actor_issuer`, `actor_subject` (non-null), `actor_fhir_user`, `actor_role`, nullable `patient_id` (foreign key to `patients.id`), `remote_ip`, and `details` (`JSONB`). Indexes SHALL support chronological lookup by `(patient_id, occurred_at DESC)` and `(event_type, occurred_at DESC)`.

#### Scenario: Audit records keep actor separate from patient subject
- **WHEN** a proxy user or clinician event targets a patient chart
- **THEN** `audit_events` stores the authenticated caller in `actor_subject`/`actor_fhir_user` separately from the chart owner referenced by `patient_id`

#### Scenario: Querying audit history by patient or event type
- **WHEN** the schema is inspected in PostgreSQL
- **THEN** indexes exist on `(patient_id, occurred_at DESC)` and `(event_type, occurred_at DESC)` and no raw PHI fields are required in `details`

### Requirement: Automatic Row-Level Metadata Auditing
Persistence entities SHALL automatically populate `created_at`, `updated_at`, `created_by`, and `updated_by` on insert and update using the authenticated actor subject from the security context, defaulting to `"system"` when no user is authenticated.

#### Scenario: Authenticated mutation stamps actor and timestamps
- **WHEN** a `patients` record is inserted or updated during an authenticated request
- **THEN** `created_at`/`updated_at` are set automatically and `created_by`/`updated_by` record the authenticated principal's `actorSubject`

#### Scenario: Unauthenticated system mutation defaults actor
- **WHEN** a `patients` record is persisted outside an authenticated security context
- **THEN** `created_by` and `updated_by` are populated with `"system"`

### Requirement: Transactional Event-Driven Security and Identity Auditing
The system SHALL record security lifecycle events (`LOGIN_SUCCESS`, `LOGIN_FAILURE`, `LOGOUT`, `ACCESS_DENIED`) and patient provisioning events (`PATIENT_PROVISIONED`) in `audit_events` using a separate `REQUIRES_NEW` transaction so entries persist even when the triggering request fails or rolls back. Audit `details` SHALL contain only identifiers, codes, and event metadata—never tokens, secrets, or raw clinical PHI.

#### Scenario: Failed login and access denial persist audit rows
- **WHEN** an authentication attempt fails or an authenticated user receives HTTP `403` on a forbidden route
- **THEN** a `LOGIN_FAILURE` or `ACCESS_DENIED` row is committed to `audit_events` even though the request itself fails

#### Scenario: Successful login and first-time provisioning are audited
- **WHEN** a patient signs in for the first time via Epic OAuth2 or mock persona login
- **THEN** `audit_events` records both `PATIENT_PROVISIONED` (when newly inserted) and `LOGIN_SUCCESS` referencing the patient's internal `patient_id` and excluding OAuth access or ID tokens from `details`

### Requirement: Spring Session JDBC Schema Migration
Flyway migration `V2__create_spring_session.sql` SHALL create the Spring Session PostgreSQL tables (`SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES`) with primary keys, `ON DELETE CASCADE` foreign key from `SPRING_SESSION_ATTRIBUTES.SESSION_PRIMARY_ID` to `SPRING_SESSION.PRIMARY_ID`, and indexes `SPRING_SESSION_IX1`, `SPRING_SESSION_IX2`, and `SPRING_SESSION_IX3`. `spring.session.jdbc.initialize-schema` SHALL be set to `never` so Flyway owns schema lifecycle exclusively. No clinical workflow tables SHALL be added in `V2`.

#### Scenario: V2 migration applies cleanly alongside V1
- **WHEN** Flyway runs `V1__create_identity_and_audit.sql` and `V2__create_spring_session.sql` against an empty PostgreSQL database
- **THEN** `patients`, `audit_events`, `spring_session`, `spring_session_attributes`, and `flyway_schema_history` exist with indexes `spring_session_ix1`, `spring_session_ix2`, and `spring_session_ix3`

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
