CREATE TABLE pt_manual_sessions (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    visit_date      DATE         NOT NULL,
    modality        VARCHAR(64)  NOT NULL,
    clinic_name     VARCHAR(255) NOT NULL,
    therapist_name  VARCHAR(255),
    relief_outcome  VARCHAR(16)  NOT NULL,
    relief_percent  SMALLINT     NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL,
    CONSTRAINT chk_pt_manual_relief
        CHECK (
            (relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0)
            OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0)
        )
);

CREATE INDEX idx_pt_manual_sessions_patient_date
    ON pt_manual_sessions (patient_id, visit_date DESC, created_at DESC);

CREATE TABLE pt_epic_session_ratings (
    id                   UUID PRIMARY KEY,
    patient_id           UUID         NOT NULL REFERENCES patients (id),
    fhir_appointment_id  VARCHAR(128) NOT NULL,
    relief_outcome       VARCHAR(16)  NOT NULL,
    relief_percent       SMALLINT     NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    created_by           VARCHAR(255) NOT NULL,
    updated_by           VARCHAR(255) NOT NULL,
    CONSTRAINT uq_pt_epic_session_ratings_patient_appt
        UNIQUE (patient_id, fhir_appointment_id),
    CONSTRAINT chk_pt_epic_relief
        CHECK (
            (relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0)
            OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0)
        )
);

CREATE INDEX idx_pt_epic_session_ratings_patient
    ON pt_epic_session_ratings (patient_id);
