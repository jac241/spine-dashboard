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
