CREATE TABLE pain_management_manual_procedures (
    id                    UUID PRIMARY KEY,
    patient_id            UUID         NOT NULL REFERENCES patients (id),
    procedure_type        VARCHAR(64)  NOT NULL,
    spinal_level          VARCHAR(64),
    laterality            VARCHAR(16),
    procedure_date        DATE         NOT NULL,
    relief_level          VARCHAR(32)  NOT NULL,
    relief_still_active   BOOLEAN      NOT NULL,
    relief_duration_value SMALLINT,
    relief_duration_unit  VARCHAR(16),
    clinic_name           VARCHAR(255),
    performer_name        VARCHAR(255),
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    created_by            VARCHAR(255) NOT NULL,
    updated_by            VARCHAR(255) NOT NULL,
    CONSTRAINT chk_pain_management_manual_procedure_duration CHECK (
        (relief_level = 'NO_RELIEF'
            AND relief_still_active = FALSE
            AND relief_duration_value IS NULL
            AND relief_duration_unit IS NULL)
        OR (relief_level <> 'NO_RELIEF'
            AND (
                (relief_still_active = TRUE
                    AND relief_duration_value IS NULL
                    AND relief_duration_unit IS NULL)
                OR (relief_still_active = FALSE
                    AND relief_duration_value IS NULL
                    AND relief_duration_unit IS NULL)
                OR (relief_still_active = FALSE
                    AND relief_duration_value IS NOT NULL
                    AND relief_duration_value > 0
                    AND relief_duration_unit IS NOT NULL)
            ))
    )
);

CREATE INDEX idx_pain_management_manual_procedures_patient_date
    ON pain_management_manual_procedures (patient_id, procedure_date DESC, created_at DESC);
