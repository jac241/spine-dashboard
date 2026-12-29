ALTER TABLE pt_manual_sessions
    RENAME TO physical_therapy_manual_sessions;

ALTER TABLE physical_therapy_manual_sessions
    RENAME CONSTRAINT chk_pt_manual_relief TO chk_physical_therapy_manual_relief;

ALTER INDEX idx_pt_manual_sessions_patient_date
    RENAME TO idx_physical_therapy_manual_sessions_patient_date;

ALTER TABLE pt_epic_session_ratings
    RENAME TO physical_therapy_epic_session_ratings;

ALTER TABLE physical_therapy_epic_session_ratings
    RENAME CONSTRAINT uq_pt_epic_session_ratings_patient_appt TO uq_physical_therapy_epic_session_ratings_patient_appt;

ALTER TABLE physical_therapy_epic_session_ratings
    RENAME CONSTRAINT chk_pt_epic_relief TO chk_physical_therapy_epic_relief;

ALTER INDEX idx_pt_epic_session_ratings_patient
    RENAME TO idx_physical_therapy_epic_session_ratings_patient;
