CREATE TABLE patients (
    id              UUID PRIMARY KEY,
    fhir_patient_id VARCHAR(128) UNIQUE,
    mrn_system      VARCHAR(255),
    mrn_value       VARCHAR(64),
    display_name    VARCHAR(255),
    last_login_at   TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL,
    CONSTRAINT uq_patients_mrn UNIQUE (mrn_system, mrn_value)
);

CREATE TABLE audit_events (
    id              UUID PRIMARY KEY,
    occurred_at     TIMESTAMPTZ  NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    actor_issuer    VARCHAR(255),
    actor_subject   VARCHAR(255) NOT NULL,
    actor_fhir_user VARCHAR(255),
    actor_role      VARCHAR(32),
    patient_id      UUID REFERENCES patients (id),
    remote_ip       VARCHAR(64),
    details         JSONB
);

CREATE INDEX idx_audit_events_patient_occurred
    ON audit_events (patient_id, occurred_at DESC);

CREATE INDEX idx_audit_events_type_occurred
    ON audit_events (event_type, occurred_at DESC);
