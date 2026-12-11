ALTER TABLE visits ADD COLUMN intake_recording_path VARCHAR(500);
ALTER TABLE visits ADD COLUMN intake_source_visit_id BIGINT;

CREATE TABLE consultation_notes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    visit_id BIGINT NOT NULL,
    insights TEXT,
    medicines TEXT,
    saved_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_consultation_note_visit FOREIGN KEY (visit_id) REFERENCES visits(id)
);

CREATE INDEX idx_consultation_notes_visit ON consultation_notes (visit_id, id);
