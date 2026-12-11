CREATE TABLE visit_recordings (
    visit_id BIGINT NOT NULL,
    recording_order INT NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    PRIMARY KEY (visit_id, recording_order),
    CONSTRAINT fk_recording_visit FOREIGN KEY (visit_id) REFERENCES visits (id)
);

CREATE TABLE patient_health_versions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    patient_id BIGINT NOT NULL,
    label VARCHAR(100) NOT NULL,
    profile_json MEDIUMTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_health_version_patient FOREIGN KEY (patient_id) REFERENCES users (id)
);

CREATE INDEX idx_health_versions_patient ON patient_health_versions (patient_id, id);
ALTER TABLE reports ADD COLUMN intake_category VARCHAR(30);
ALTER TABLE visits ADD COLUMN intake_retry_blocked BOOLEAN NOT NULL DEFAULT FALSE;
