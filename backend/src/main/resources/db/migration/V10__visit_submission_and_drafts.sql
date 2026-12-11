ALTER TABLE visits ADD COLUMN submitted_at DATETIME(6);
ALTER TABLE visits ADD COLUMN discarded_at DATETIME(6);
ALTER TABLE visits ADD COLUMN client_draft_id VARCHAR(36);

UPDATE visits
SET submitted_at = (SELECT MIN(e.created_at) FROM case_entries e
                    WHERE e.visit_id = visits.id AND e.type = 'SUBMITTED');

CREATE INDEX idx_visits_doctor_submission ON visits (doctor_id, submitted_at);
CREATE UNIQUE INDEX uq_visits_patient_draft ON visits (patient_id, client_draft_id);
