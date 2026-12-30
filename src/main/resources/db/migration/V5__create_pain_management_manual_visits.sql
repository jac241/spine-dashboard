CREATE TABLE pain_management_manual_visits (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    visit_date      DATE         NOT NULL,
    visit_time      TIME,
    clinic_name     VARCHAR(255) NOT NULL,
    specialist_name VARCHAR(255),
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL
);

CREATE INDEX idx_pain_management_manual_visits_patient_date
    ON pain_management_manual_visits (patient_id, visit_date DESC, created_at DESC);
