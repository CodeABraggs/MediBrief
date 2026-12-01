CREATE TABLE doctor_templates (id VARCHAR(50) PRIMARY KEY, doctor_id BIGINT NOT NULL, title VARCHAR(100) NOT NULL, headings TEXT NOT NULL);
CREATE TABLE doctor_patient_details (doctor_id BIGINT NOT NULL, patient_id BIGINT NOT NULL, name VARCHAR(150) NOT NULL, age INT, gender VARCHAR(40), PRIMARY KEY(doctor_id,patient_id));
ALTER TABLE visits ADD COLUMN doctor_archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE visits ADD COLUMN doctor_summary MEDIUMTEXT;
ALTER TABLE visits ADD COLUMN recorded_name VARCHAR(150);
ALTER TABLE visits ADD COLUMN recorded_age INT;
ALTER TABLE visits ADD COLUMN recorded_gender VARCHAR(20);
